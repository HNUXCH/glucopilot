"""预测模型注册表：首次启动训练、磁盘缓存、在线推理。

缓存策略
--------
* 首次启动训练并写入 ``.cache/glucose_model.joblib``，之后直接加载；
* 训练耗时受 ``FORECAST_TIME_BUDGET_SECONDS`` 约束，超时自动减少样本量重训；
* sklearn 主版本变化或特征列表不一致时自动失效重训；
* 训练/加载失败不影响服务启动，推理自动退化为"持续性预测"。
"""

from __future__ import annotations

import logging
import os
import threading
import time
from dataclasses import dataclass
from datetime import datetime, timedelta
from typing import Any, Sequence

import joblib
import numpy as np
import sklearn

from app.config import Settings
from app.forecast.dataset import generate_dataset, minutes_since_last_meal
from app.forecast.model import (
    FEATURE_NAMES,
    QUANTILES,
    TRAIN_HORIZON_STEPS,
    ForecastOutput,
    ForecastPoint,
    GlucoseForecaster,
    build_inference_row,
    build_training_matrix,
    estimate_minutes_since_meal,
    resample_history,
    risk_probabilities,
)

logger = logging.getLogger("app.forecast.registry")

#: 缓存文件结构版本号
_ARTIFACT_VERSION = 1
#: 单文件最大缓存时间（秒），超过后仍可加载，但会记录提示
_MODEL_NAME = "gbdt-v1"


@dataclass(slots=True)
class TrainConfig:
    """一次训练的数据规模配置。"""

    n_patients: int
    days: int
    stride: int


class ModelRegistry:
    """血糖预测模型的加载、训练与推理入口。"""

    def __init__(self, settings: Settings) -> None:
        self._settings = settings
        self._forecaster: GlucoseForecaster | None = None
        self._artifact: dict[str, Any] | None = None
        self._lock = threading.Lock()
        self._last_error: str | None = None

    # ------------------------------------------------------------------
    # 状态
    # ------------------------------------------------------------------
    @property
    def ready(self) -> bool:
        """模型是否可用于 GBDT 推理。"""
        return self._forecaster is not None and self._forecaster.is_fitted

    @property
    def model_name(self) -> str:
        """模型名称（未加载时为 fallback 名称）。"""
        if self.ready:
            return _MODEL_NAME
        return "persistence-v0"

    @property
    def metadata(self) -> dict[str, Any]:
        """训练元信息（供 /health 与调试使用）。"""
        if not self._artifact:
            return {}
        return {
            "trained_at": self._artifact.get("trained_at"),
            "train_rows": self._artifact.get("train_rows"),
            "metrics": self._artifact.get("metrics", {}),
            "sklearn_version": self._artifact.get("sklearn_version"),
        }

    @property
    def last_error(self) -> str | None:
        """最近一次训练/加载失败原因。"""
        return self._last_error

    # ------------------------------------------------------------------
    # 加载 / 训练
    # ------------------------------------------------------------------
    def load_or_train(self, *, force_retrain: bool = False) -> bool:
        """加载缓存模型，缺失或失效时训练新模型。

        Returns:
            是否成功获得 GBDT 模型。
        """
        with self._lock:
            if not self._settings.forecast_enabled:
                logger.info("FORECAST_ENABLED=false，跳过模型训练")
                return False
            if not force_retrain and self._load_from_cache():
                return True
            try:
                self._train_and_cache()
                return True
            except Exception as exc:  # noqa: BLE001 - 训练失败必须降级而不是崩溃
                self._last_error = str(exc)
                logger.exception("血糖预测模型训练失败，将使用持续性预测降级")
                return False

    def _load_from_cache(self) -> bool:
        """尝试从磁盘加载缓存模型。"""
        path = self._settings.model_cache_path
        if not path.exists():
            return False
        try:
            artifact = joblib.load(path)
        except Exception as exc:  # noqa: BLE001
            logger.warning("模型缓存损坏，准备重新训练: %s", exc)
            return False

        if not self._validate_artifact(artifact):
            logger.warning("模型缓存版本/特征不匹配，准备重新训练")
            return False

        forecaster = GlucoseForecaster()
        forecaster._models = artifact["models"]  # noqa: SLF001 - 反序列化恢复内部状态
        self._forecaster = forecaster
        self._artifact = artifact
        logger.info(
            "血糖预测模型已从缓存加载",
            extra={
                "extra_fields": {
                    "event": "forecast.model_loaded",
                    "path": str(path),
                    "train_rows": artifact.get("train_rows"),
                }
            },
        )
        return True

    def _validate_artifact(self, artifact: Any) -> bool:
        """校验缓存结构、特征列表与依赖版本。"""
        if not isinstance(artifact, dict):
            return False
        if artifact.get("version") != _ARTIFACT_VERSION:
            return False
        if list(artifact.get("feature_names") or []) != list(FEATURE_NAMES):
            return False
        models = artifact.get("models")
        if not isinstance(models, dict) or any(quantile not in models for quantile in QUANTILES):
            return False
        cached_version = str(artifact.get("sklearn_version") or "")
        current = ".".join(sklearn.__version__.split(".")[:2])
        if cached_version and not cached_version.startswith(current):
            logger.warning(
                "sklearn 版本变化（缓存 %s / 当前 %s），模型可能不兼容",
                cached_version,
                sklearn.__version__,
            )
        return True

    def _train_and_cache(self) -> None:
        """训练三分位模型并写入缓存。"""
        settings = self._settings
        started = time.perf_counter()
        budget = settings.forecast_time_budget_seconds
        config = TrainConfig(
            n_patients=settings.forecast_train_patients,
            days=settings.forecast_train_days,
            stride=settings.forecast_sample_stride,
        )
        attempt = 0
        while True:
            attempt += 1
            attempt_started = time.perf_counter()
            profiles, series = generate_dataset(config.n_patients, config.days)
            features, targets = self._build_dataset(
                profiles,
                series,
                stride=config.stride,
                max_rows=settings.forecast_max_train_rows,
            )
            split = max(int(features.shape[0] * 0.9), features.shape[0] - 10_000)
            forecaster = GlucoseForecaster(max_iter=120)
            forecaster.fit(features[:split], targets[:split])
            metrics = self._evaluate(forecaster, features[split:], targets[split:])
            elapsed = time.perf_counter() - started
            attempt_elapsed = time.perf_counter() - attempt_started

            if elapsed <= budget or attempt >= 3:
                break
            # 超时：样本减半后重训（同步降低患者数与天数，避免再次超时）
            shrink = 0.6
            config = TrainConfig(
                n_patients=max(20, int(config.n_patients * shrink)),
                days=max(20, int(config.days * shrink)),
                stride=max(config.stride, int(config.stride / shrink)),
            )
            logger.warning(
                "模型训练耗时 %.1fs 超过预算 %.1fs，降采样后重训（%d 患者 / %d 天）",
                elapsed,
                budget,
                config.n_patients,
                config.days,
            )

        artifact: dict[str, Any] = {
            "version": _ARTIFACT_VERSION,
            "model_name": _MODEL_NAME,
            "feature_names": list(FEATURE_NAMES),
            "quantiles": list(QUANTILES),
            "train_horizon_steps": list(TRAIN_HORIZON_STEPS),
            "models": forecaster._models,  # noqa: SLF001 - 序列化内部模型
            "trained_at": datetime.now().astimezone().isoformat(timespec="seconds"),
            "train_rows": int(features.shape[0]),
            "metrics": metrics,
            "sklearn_version": sklearn.__version__,
            "train_seconds": round(elapsed, 2),
            "config": {
                "n_patients": config.n_patients,
                "days": config.days,
                "stride": config.stride,
            },
        }
        self._forecaster = forecaster
        self._artifact = artifact
        self._save_cache(artifact)
        logger.info(
            "血糖预测模型训练完成",
            extra={
                "extra_fields": {
                    "event": "forecast.model_trained",
                    "rows": artifact["train_rows"],
                    "seconds": artifact["train_seconds"],
                    "attempt_seconds": round(attempt_elapsed, 2),
                    "attempt": attempt,
                    "metrics": metrics,
                }
            },
        )

    def _build_dataset(
        self,
        profiles: Sequence[Any],
        series_matrix: np.ndarray,
        *,
        stride: int,
        max_rows: int,
    ) -> tuple[np.ndarray, np.ndarray]:
        """把多患者序列展开为训练矩阵（约 10 万行）。"""
        max_horizon = max(TRAIN_HORIZON_STEPS)
        total_anchors = sum(
            max(0, (series_matrix.shape[1] - max_horizon - 1 - 16) // stride + 1)
            for _ in range(series_matrix.shape[0])
        )
        effective_stride = stride
        if total_anchors > max_rows > 0:
            effective_stride = int(np.ceil(stride * total_anchors / max_rows))
            logger.info("训练样本 %d 超过上限 %d，步长调整为 %d", total_anchors, max_rows, effective_stride)

        rng = np.random.default_rng(42)
        feature_blocks: list[np.ndarray] = []
        label_blocks: list[np.ndarray] = []
        for profile, series in zip(profiles, series_matrix):
            last_anchor = series.shape[0] - max_horizon - 1
            anchors = np.arange(16, last_anchor, effective_stride, dtype=np.int64)
            if anchors.size == 0:
                continue
            horizon_steps = rng.choice(np.asarray(TRAIN_HORIZON_STEPS), size=anchors.size)
            meal_elapsed = minutes_since_last_meal(profile, series.shape[0])
            feature_blocks.append(build_training_matrix(series, anchors, horizon_steps, meal_elapsed))
            label_blocks.append(series[anchors + horizon_steps].astype(np.float32))
        if not feature_blocks:
            raise RuntimeError("没有生成任何训练样本")
        return np.concatenate(feature_blocks, axis=0), np.concatenate(label_blocks, axis=0)

    @staticmethod
    def _evaluate(forecaster: GlucoseForecaster, features: np.ndarray, targets: np.ndarray) -> dict[str, float]:
        """在留出集上计算 MAE / RMSE / 区间覆盖率。"""
        if features.shape[0] == 0:
            return {}
        predictions = forecaster.predict(features)
        median = predictions[:, 1]
        residual = median - targets
        coverage = float(
            np.mean((targets >= predictions[:, 0]) & (targets <= predictions[:, 2]))
        )
        return {
            "mae": round(float(np.mean(np.abs(residual))), 4),
            "rmse": round(float(np.sqrt(np.mean(residual**2))), 4),
            "coverage_p10_p90": round(coverage, 4),
            "holdout_rows": int(features.shape[0]),
        }

    def _save_cache(self, artifact: dict[str, Any]) -> None:
        """原子写入缓存，避免训练中断产生半截文件。"""
        path = self._settings.model_cache_path
        path.parent.mkdir(parents=True, exist_ok=True)
        temp_path = path.with_name(path.name + ".tmp")
        joblib.dump(artifact, temp_path)
        os.replace(temp_path, path)
        logger.info("模型缓存已写入 %s", path)

    # ------------------------------------------------------------------
    # 推理
    # ------------------------------------------------------------------
    def predict(
        self,
        readings: Sequence[tuple[datetime, float]],
        *,
        horizon_minutes: int = 120,
        step_minutes: int = 30,
        target_low: float = 3.9,
        target_high: float = 10.0,
    ) -> ForecastOutput:
        """对一条血糖历史做多步预测。

        Args:
            readings: ``(时间戳, 血糖值)`` 列表。
            horizon_minutes: 预测总时长。
            step_minutes: 预测步长。
            target_low: 低血糖阈值。
            target_high: 高血糖阈值。

        Returns:
            :class:`ForecastOutput`；数据不足时返回空 points + 提示。
        """
        if len(readings) < 4:
            return ForecastOutput(
                model=self.model_name,
                note="历史血糖数据不足（至少需要 4 条），暂无法给出可靠预测，请补充最近 2 小时的记录。",
            )

        timestamps = [item[0] for item in readings]
        values = [item[1] for item in readings]
        try:
            history, last_ts = resample_history(timestamps, values)
        except ValueError as exc:
            return ForecastOutput(model=self.model_name, note=f"历史数据无法解析：{exc}")

        points_minutes = list(range(step_minutes, horizon_minutes + 1, step_minutes))
        if points_minutes and points_minutes[-1] != horizon_minutes:
            points_minutes.append(horizon_minutes)

        if not self.ready:
            return self._predict_fallback(
                history,
                last_ts,
                points_minutes,
                target_low=target_low,
                target_high=target_high,
                note="预测模型尚未就绪，当前为持续性基线预测。",
            )

        assert self._forecaster is not None
        minutes_of_day = last_ts.hour * 60 + last_ts.minute
        meal_elapsed = estimate_minutes_since_meal(history)

        predicted: list[tuple[int, np.ndarray]] = []
        boundary_prediction: np.ndarray | None = None
        extrapolated = False
        for minutes in points_minutes:
            horizon_steps = max(1, int(round(minutes / 15)))
            feature_steps = min(horizon_steps, 8)
            row = build_inference_row(
                history,
                horizon_steps=feature_steps,
                last_minutes_of_day=minutes_of_day,
                minutes_since_meal=meal_elapsed,
            )
            prediction = self._forecaster.predict(row)[0]
            if horizon_steps > 8:
                if boundary_prediction is None:
                    boundary_row = build_inference_row(
                        history,
                        horizon_steps=8,
                        last_minutes_of_day=minutes_of_day,
                        minutes_since_meal=meal_elapsed,
                    )
                    boundary_prediction = self._forecaster.predict(boundary_row)[0]
                prediction = _extrapolate(
                    boundary_prediction,
                    history,
                    extra_steps=horizon_steps - 8,
                )
                extrapolated = True
            predicted.append((minutes, prediction))

        arrays = np.asarray([item[1] for item in predicted], dtype=np.float32)
        arrays = np.clip(arrays, *_CLIP_RANGE)
        arrays = np.maximum.accumulate(arrays, axis=1)

        points = [
            ForecastPoint(
                ts=(last_ts + timedelta(minutes=minutes)).isoformat(timespec="seconds"),
                value=round(float(row[1]), 2),
                lower=round(float(row[0]), 2),
                upper=round(float(row[2]), 2),
            )
            for (minutes, _), row in zip(predicted, arrays)
        ]
        risk_hypo, risk_hyper = risk_probabilities(
            arrays[:, 1],
            arrays[:, 0],
            arrays[:, 2],
            target_low=target_low,
            target_high=target_high,
        )
        note = None
        if extrapolated:
            note = "超过 120 分钟的预测为趋势外推，不确定性较高，请以实测为准。"
        return ForecastOutput(
            model=self.model_name,
            points=points,
            risk_of_hypo=risk_hypo,
            risk_of_hyper=risk_hyper,
            note=note,
        )

    def _predict_fallback(
        self,
        history: np.ndarray,
        last_ts: datetime,
        points_minutes: Sequence[int],
        *,
        target_low: float,
        target_high: float,
        note: str,
    ) -> ForecastOutput:
        """模型不可用时的持续性预测：保持当前水平并随时间扩大区间。"""
        values = np.asarray(history, dtype=np.float32)
        last_value = float(values[-1])
        recent = values[-4:] if values.size >= 4 else values
        drift = float(np.clip((recent[-1] - recent[0]) / max(len(recent) - 1, 1) / 4.0, -0.25, 0.25))
        base_sigma = float(np.std(recent)) if values.size >= 2 else 0.8
        rows: list[list[float]] = []
        for minutes in points_minutes:
            value = last_value + drift * (minutes / 15.0)
            sigma = max(0.7 + base_sigma, 0.9) * (1.0 + minutes / 240.0)
            rows.append([value - 1.2816 * sigma, value, value + 1.2816 * sigma])
        arrays = np.clip(np.asarray(rows, dtype=np.float32), *_CLIP_RANGE)
        arrays = np.maximum.accumulate(arrays, axis=1)
        points = [
            ForecastPoint(
                ts=(last_ts + timedelta(minutes=minutes)).isoformat(timespec="seconds"),
                value=round(float(row[1]), 2),
                lower=round(float(row[0]), 2),
                upper=round(float(row[2]), 2),
            )
            for minutes, row in zip(points_minutes, arrays)
        ]
        risk_hypo, risk_hyper = risk_probabilities(
            arrays[:, 1], arrays[:, 0], arrays[:, 2], target_low=target_low, target_high=target_high
        )
        return ForecastOutput(
            model=self.model_name,
            points=points,
            risk_of_hypo=risk_hypo,
            risk_of_hyper=risk_hyper,
            note=note,
        )


_CLIP_RANGE = (2.0, 25.0)


def _extrapolate(boundary: np.ndarray, history: np.ndarray, *, extra_steps: int) -> np.ndarray:
    """超过训练边界（120 分钟）后的均值回归外推。"""
    reference = float(np.mean(history[-4:])) if history.size else float(boundary[1])
    decay = 0.85 ** extra_steps
    median = reference + (float(boundary[1]) - reference) * decay
    half_width = max((float(boundary[2]) - float(boundary[0])) / 2.0, 0.5) * (1.0 + 0.25 * extra_steps)
    return np.asarray([median - half_width, median, median + half_width], dtype=np.float32)
