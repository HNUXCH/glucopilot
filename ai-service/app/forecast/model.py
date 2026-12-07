"""血糖预测模型：特征工程 + 分位数 GBDT + 风险概率。

模型设计
--------
* **任务**：直接多步预测（direct multi-horizon），把"预测步长"作为一个特征，
  用一套模型覆盖 30/60/90/120 分钟；
* **区间**：``HistGradientBoostingRegressor(loss="quantile")`` 分别训练
  p10 / p50 / p90 三个模型，推理时按行做单调修正；
* **风险**：把区间宽度换算成局部标准差，用逻辑函数得到单点越界概率，
  再沿轨迹聚合为"至少一次低血糖/高血糖"的软概率。
"""

from __future__ import annotations

import logging
import math
from dataclasses import dataclass, field
from datetime import datetime, timedelta
from typing import Sequence

import numpy as np
from sklearn.ensemble import HistGradientBoostingRegressor

logger = logging.getLogger("app.forecast.model")

#: 训练时使用的分位数
QUANTILES: tuple[float, float, float] = (0.1, 0.5, 0.9)
#: 采样间隔（分钟），与数据集保持一致
STEP_MINUTES = 15
#: 训练时覆盖的预测步长（15 分钟一格）：30/60/90/120 分钟
TRAIN_HORIZON_STEPS: tuple[int, ...] = (2, 4, 6, 8)
#: 特征名（顺序即矩阵列顺序，缓存加载时会校验）
FEATURE_NAMES: tuple[str, ...] = (
    "lag_1",
    "lag_2",
    "lag_3",
    "lag_4",
    "lag_5",
    "lag_6",
    "lag_7",
    "lag_8",
    "current",
    "diff_1",
    "diff_4",
    "roll_mean_4",
    "roll_mean_8",
    "roll_mean_16",
    "roll_std_4",
    "roll_std_8",
    "roll_std_16",
    "hour_sin",
    "hour_cos",
    "minutes_since_meal",
    "slope_4",
    "horizon_steps",
)
#: 单点风险计算时使用的最小标准差，避免区间过窄导致概率饱和
_MIN_SIGMA = 0.35
#: 预测值物理下限/上限（mmol/L）
_CLIP_RANGE = (2.0, 25.0)


@dataclass(slots=True)
class ForecastPoint:
    """一个预测点。"""

    ts: str
    value: float
    lower: float
    upper: float


@dataclass(slots=True)
class ForecastOutput:
    """一次血糖预测的完整结果。"""

    model: str
    points: list[ForecastPoint] = field(default_factory=list)
    risk_of_hypo: float = 0.0
    risk_of_hyper: float = 0.0
    note: str | None = None


# ---------------------------------------------------------------------------
# 特征工程
# ---------------------------------------------------------------------------


def compute_features(
    values: np.ndarray,
    anchors: np.ndarray,
    horizon_steps: np.ndarray,
    minutes_since_meal: np.ndarray,
    minutes_of_day: np.ndarray,
) -> np.ndarray:
    """计算特征矩阵。

    Args:
        values: 完整血糖序列（float32/float64）。
        anchors: 采样锚点下标（需 >= 16）。
        horizon_steps: 每个锚点对应的预测步长（15 分钟一格）。
        minutes_since_meal: 与 ``values`` 等长的"距上一餐分钟数"。
        minutes_of_day: 与 ``values`` 等长的"当天分钟数"。

    Returns:
        形状 ``(len(anchors), len(FEATURE_NAMES))`` 的 float32 矩阵。
    """
    values = np.asarray(values, dtype=np.float32)
    anchors = np.asarray(anchors, dtype=np.int64)
    horizon_steps = np.asarray(horizon_steps, dtype=np.float32)
    minutes_since_meal = np.asarray(minutes_since_meal, dtype=np.float32)
    minutes_of_day = np.asarray(minutes_of_day, dtype=np.float32)

    if anchors.size == 0:
        return np.zeros((0, len(FEATURE_NAMES)), dtype=np.float32)
    if int(anchors.min()) < 16:
        raise ValueError("锚点下标必须 >= 16，以保证 8 阶滞后与 16 点滚动窗口可用")

    columns: list[np.ndarray] = []
    for lag in range(1, 9):
        columns.append(values[anchors - lag])
    current = values[anchors]
    columns.append(current)
    columns.append(current - values[anchors - 1])
    columns.append(current - values[anchors - 4])

    for window in (4, 8, 16):
        mean, std = _rolling_stats(values, anchors, window)
        columns.append(mean)
        columns.append(std)

    hours = (minutes_of_day[anchors] / 60.0).astype(np.float32)
    columns.append(np.sin(2.0 * np.pi * hours / 24.0).astype(np.float32))
    columns.append(np.cos(2.0 * np.pi * hours / 24.0).astype(np.float32))
    columns.append(minutes_since_meal[anchors])
    columns.append((current - values[anchors - 4]) / 4.0)
    columns.append(horizon_steps)

    matrix = np.column_stack([np.asarray(column, dtype=np.float32) for column in columns])
    if matrix.shape[1] != len(FEATURE_NAMES):
        raise RuntimeError(f"特征维度不一致: {matrix.shape[1]} != {len(FEATURE_NAMES)}")
    return np.nan_to_num(matrix, nan=0.0, posinf=0.0, neginf=0.0).astype(np.float32)


def _rolling_stats(values: np.ndarray, anchors: np.ndarray, window: int) -> tuple[np.ndarray, np.ndarray]:
    """用前缀和 O(1) 计算以锚点为结尾的滚动均值与标准差。"""
    prefix = np.concatenate(([0.0], np.cumsum(values, dtype=np.float64)))
    prefix_square = np.concatenate(([0.0], np.cumsum(values.astype(np.float64) ** 2)))
    right = anchors + 1
    left = right - window
    mean = (prefix[right] - prefix[left]) / window
    variance = (prefix_square[right] - prefix_square[left]) / window - mean**2
    std = np.sqrt(np.maximum(variance, 1e-8))
    return mean.astype(np.float32), std.astype(np.float32)


def build_training_matrix(
    series: np.ndarray,
    anchors: np.ndarray,
    horizon_steps: np.ndarray,
    minutes_since_meal: np.ndarray,
) -> np.ndarray:
    """构造训练特征矩阵。"""
    total_points = series.shape[0]
    minutes_of_day = ((np.arange(total_points, dtype=np.float32) * STEP_MINUTES) % (24 * 60)).astype(np.float32)
    return compute_features(series, anchors, horizon_steps, minutes_since_meal, minutes_of_day)


def build_inference_row(
    history_values: np.ndarray,
    *,
    horizon_steps: int,
    last_minutes_of_day: float,
    minutes_since_meal: float,
) -> np.ndarray:
    """构造单条推理特征。

    历史不足 17 个点时，用最早的值向左填充，保证滞后与滚动窗口可用。
    """
    values = np.asarray(history_values, dtype=np.float32).reshape(-1)
    if values.size == 0:
        raise ValueError("history_values 不能为空")
    if values.size < 17:
        values = np.pad(values, (17 - values.size, 0), mode="edge")
    minutes_of_day = np.full(values.size, float(last_minutes_of_day), dtype=np.float32)
    meal_elapsed = np.full(values.size, float(minutes_since_meal), dtype=np.float32)
    anchor = np.asarray([values.size - 1], dtype=np.int64)
    return compute_features(
        values,
        anchor,
        np.asarray([horizon_steps], dtype=np.float32),
        meal_elapsed,
        minutes_of_day,
    )


# ---------------------------------------------------------------------------
# 模型
# ---------------------------------------------------------------------------


class GlucoseForecaster:
    """三分位数 GBDT 预测器。"""

    model_name = "gbdt-v1"

    def __init__(self, *, max_iter: int = 120, random_state: int = 42) -> None:
        self.max_iter = max_iter
        self.random_state = random_state
        self._models: dict[float, HistGradientBoostingRegressor] = {}

    @property
    def is_fitted(self) -> bool:
        """是否已训练。"""
        return all(quantile in self._models for quantile in QUANTILES)

    def fit(self, features: np.ndarray, targets: np.ndarray) -> "GlucoseForecaster":
        """分别训练 p10 / p50 / p90 三个分位数模型。"""
        if features.shape[0] < 100:
            raise ValueError("训练样本过少（<100），无法拟合模型")
        self._models = {}
        for quantile in QUANTILES:
            model = HistGradientBoostingRegressor(
                loss="quantile",
                quantile=quantile,
                max_iter=self.max_iter,
                learning_rate=0.1,
                max_depth=None,
                max_leaf_nodes=31,
                min_samples_leaf=40,
                l2_regularization=1.0,
                early_stopping=False,
                random_state=self.random_state,
            )
            model.fit(features, targets)
            self._models[quantile] = model
            logger.info("分位数模型训练完成 q=%.2f, trees=%d", quantile, model.n_iter_)
        return self

    def predict(self, features: np.ndarray) -> np.ndarray:
        """返回 ``(n, 3)`` 的 [p10, p50, p90]，并按行保证单调。"""
        if not self.is_fitted:
            raise RuntimeError("模型尚未训练")
        predictions = np.column_stack(
            [self._models[quantile].predict(features) for quantile in QUANTILES]
        ).astype(np.float32)
        # 分位数交叉修正：p10 <= p50 <= p90
        predictions = np.maximum.accumulate(predictions, axis=1)
        return predictions


# ---------------------------------------------------------------------------
# 推理辅助
# ---------------------------------------------------------------------------


def resample_history(
    timestamps: Sequence[datetime],
    values: Sequence[float],
    *,
    grid_minutes: int = 15,
    max_points: int = 64,
) -> tuple[np.ndarray, datetime]:
    """把不规则血糖记录重采样到固定 15 分钟网格。

    Args:
        timestamps: 与 values 等长的时间戳（需升序）。
        values: 血糖值。
        grid_minutes: 目标网格间隔。
        max_points: 最多保留的历史点数。

    Returns:
        ``(values_grid, last_timestamp)``。

    Raises:
        ValueError: 无有效数据。
    """
    if not timestamps or not values or len(timestamps) != len(values):
        raise ValueError("时间戳与血糖值不能为空且长度一致")

    raw_times = list(timestamps)
    raw_values = [float(value) for value in values if math.isfinite(float(value))]
    if len(raw_values) != len(raw_times):
        # 丢弃非法数值时保持时间对齐
        paired = [
            (timestamp, float(value))
            for timestamp, value in zip(raw_times, values)
            if math.isfinite(float(value))
        ]
        raw_times = [item[0] for item in paired]
        raw_values = [item[1] for item in paired]
    if not raw_times:
        raise ValueError("没有有效的血糖值")

    # 前端只传数值、时间戳全部相同的兼容路径：按 15 分钟等间隔还原顺序
    if len(set(raw_times)) == 1 and len(raw_times) >= 2:
        last_ts = raw_times[0]
        times = [
            last_ts - timedelta(minutes=grid_minutes * (len(raw_times) - 1 - index))
            for index in range(len(raw_times))
        ]
        glucose = np.asarray(raw_values, dtype=np.float32)
    else:
        pairs: dict[datetime, float] = {}
        for timestamp, value in zip(raw_times, raw_values):
            pairs[timestamp] = value
        ordered = sorted(pairs.items())
        times = [item[0] for item in ordered]
        glucose = np.asarray([item[1] for item in ordered], dtype=np.float32)
        last_ts = times[-1]

    span_minutes = (last_ts - times[0]).total_seconds() / 60.0
    if span_minutes < grid_minutes or len(times) < 2:
        # 时间戳缺失/重复：按"等间隔采样"处理，这是前端只传数值时的兼容路径
        return glucose[-max_points:], last_ts

    n_points = min(max_points, int(span_minutes // grid_minutes) + 1)
    grid_times = [last_ts - timedelta(minutes=grid_minutes * step) for step in range(n_points - 1, -1, -1)]
    source_seconds = np.asarray([(item - times[0]).total_seconds() for item in times], dtype=np.float64)
    target_seconds = np.asarray([(item - times[0]).total_seconds() for item in grid_times], dtype=np.float64)
    resampled = np.interp(target_seconds, source_seconds, glucose).astype(np.float32)
    return resampled, last_ts


def estimate_minutes_since_meal(values: np.ndarray) -> float:
    """从最近 4 小时的血糖曲线估计"距上一餐的分钟数"。

    训练时该特征由合成数据精确给出；推理时没有餐食标注，因此用"最近的
    显著峰值"反推：峰值通常出现在餐后 60~90 分钟，此处按 75 分钟近似。
    """
    values = np.asarray(values, dtype=np.float32).reshape(-1)
    window = values[-16:] if values.size > 16 else values
    if window.size < 4:
        return 180.0
    peak_index = int(np.argmax(window))
    if peak_index < window.size - 1 and float(window[peak_index] - window[0]) > 0.5:
        minutes = (window.size - 1 - peak_index) * STEP_MINUTES + 75.0
    else:
        minutes = 180.0
    return float(np.clip(minutes, 0.0, 360.0))


def risk_probabilities(
    values: np.ndarray,
    lower: np.ndarray,
    upper: np.ndarray,
    *,
    target_low: float = 3.9,
    target_high: float = 10.0,
) -> tuple[float, float]:
    """根据预测轨迹与区间估计低血糖/高血糖风险。

    单点概率用逻辑函数 ``sigmoid((阈值 - p50) / sigma)``，其中
    ``sigma ≈ (p90 - p10) / 2.563``（正态分布 80% 区间半宽）；轨迹级概率
    取 ``1 - Π(1 - p_i)``，含义是"未来至少一次越界"的软概率。
    """
    values = np.asarray(values, dtype=np.float64)
    lower = np.asarray(lower, dtype=np.float64)
    upper = np.asarray(upper, dtype=np.float64)
    if values.size == 0:
        return 0.0, 0.0

    sigma = np.maximum((upper - lower) / 2.5631, _MIN_SIGMA)
    hypo = _sigmoid((target_low - values) / sigma)
    hyper = _sigmoid((values - target_high) / sigma)
    risk_hypo = 1.0 - float(np.prod(1.0 - hypo))
    risk_hyper = 1.0 - float(np.prod(1.0 - hyper))
    return round(min(max(risk_hypo, 0.0), 1.0), 4), round(min(max(risk_hyper, 0.0), 1.0), 4)


def _sigmoid(x: np.ndarray) -> np.ndarray:
    """数值稳定的 sigmoid。"""
    return 1.0 / (1.0 + np.exp(-np.clip(x, -60.0, 60.0)))
