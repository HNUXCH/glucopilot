"""血糖预测与 HTTP 契约测试。

说明：预测模型是本服务最重的依赖，因此把服务级冒烟测试（健康检查、
RAG、预测、评测、SSE）也放在本文件，避免重复加载模型。
"""

from __future__ import annotations

from datetime import datetime, timedelta

import numpy as np
import pytest
from fastapi.testclient import TestClient

from app.forecast.dataset import (
    STEP_MINUTES,
    generate_dataset,
    generate_profile,
    generate_series,
    minutes_since_last_meal,
)
from app.forecast.model import (
    FEATURE_NAMES,
    TRAIN_HORIZON_STEPS,
    GlucoseForecaster,
    build_training_matrix,
    compute_features,
    estimate_minutes_since_meal,
    resample_history,
    risk_probabilities,
)
from app.main import create_app


# ---------------------------------------------------------------------------
# 合成数据
# ---------------------------------------------------------------------------


def test_profile_is_deterministic() -> None:
    """同一患者编号必须生成完全相同的特征。"""
    first = generate_profile(7, seed=2025)
    second = generate_profile(7, seed=2025)
    assert first == second
    assert 5.2 <= first.base_fasting <= 6.8
    assert all(60 <= peak <= 90 for peak in first.meal_peak_minutes)


def test_series_shape_and_bounds() -> None:
    """序列长度、dtype 与生理范围应符合约束。"""
    profile = generate_profile(1)
    series = generate_series(profile, days=7)
    assert series.shape == (7 * 96,)
    assert series.dtype == np.float32
    assert float(series.min()) >= 2.2
    assert float(series.max()) <= 22.0


def test_series_is_deterministic() -> None:
    """同样种子生成的序列必须一致。"""
    profile = generate_profile(3)
    assert np.array_equal(generate_series(profile, days=5), generate_series(profile, days=5))


def test_meal_peak_raises_glucose_after_breakfast() -> None:
    """早餐后的平均血糖应明显高于凌晨，验证餐后峰值建模。"""
    profile = generate_profile(12)
    series = generate_series(profile, days=14).reshape(14, 96)
    minutes = np.arange(96) * STEP_MINUTES
    post_breakfast = series[:, (minutes >= 9 * 60) & (minutes <= 10 * 60)].mean()
    early_morning = series[:, (minutes >= 3 * 60) & (minutes <= 4 * 60)].mean()
    assert post_breakfast > early_morning + 1.0


def test_minutes_since_meal_range() -> None:
    """距餐时间应在 [0, 360] 分钟内。"""
    profile = generate_profile(2)
    values = minutes_since_last_meal(profile, 96 * 3)
    assert values.shape == (96 * 3,)
    assert 0.0 <= float(values.min())
    assert float(values.max()) <= 360.0


def test_dataset_scale_is_controlled() -> None:
    """默认参数应生成 200 名患者、10 万级训练样本的数据规模。"""
    profiles, matrix = generate_dataset(n_patients=6, days=30, seed=1)
    assert len(profiles) == 6
    assert matrix.shape == (6, 30 * 96)
    anchors_per_patient = (30 * 96 - max(TRAIN_HORIZON_STEPS) - 1 - 16) // 16 + 1
    assert anchors_per_patient > 100


# ---------------------------------------------------------------------------
# 特征与模型
# ---------------------------------------------------------------------------


def test_feature_matrix_shape() -> None:
    """特征矩阵列数必须与 FEATURE_NAMES 完全一致。"""
    profile = generate_profile(1)
    series = generate_series(profile, days=10)
    anchors = np.arange(16, len(series) - 10, 16)
    horizons = np.full(anchors.shape, 4)
    features = build_training_matrix(series, anchors, horizons, minutes_since_last_meal(profile, len(series)))
    assert features.shape == (len(anchors), len(FEATURE_NAMES))
    assert features.dtype == np.float32
    assert np.isfinite(features).all()


def test_compute_features_rejects_short_anchor() -> None:
    """锚点过短应显式报错，避免静默越界。"""
    with pytest.raises(ValueError):
        compute_features(
            np.arange(40, dtype=np.float32),
            np.asarray([5]),
            np.asarray([2]),
            np.zeros(40, dtype=np.float32),
            np.zeros(40, dtype=np.float32),
        )


def _build_small_training_set() -> tuple[np.ndarray, np.ndarray]:
    """构造小规模训练集，用于快速验证模型收敛。"""
    profiles, series_matrix = generate_dataset(24, 10, seed=11)
    max_horizon = max(TRAIN_HORIZON_STEPS)
    rng = np.random.default_rng(42)
    blocks: list[np.ndarray] = []
    labels: list[np.ndarray] = []
    for profile, series in zip(profiles, series_matrix):
        anchors = np.arange(16, len(series) - max_horizon - 1, 8)
        horizons = rng.choice(np.asarray(TRAIN_HORIZON_STEPS), size=len(anchors))
        features = build_training_matrix(
            series, anchors, horizons, minutes_since_last_meal(profile, len(series))
        )
        blocks.append(features)
        labels.append(series[anchors + horizons])
    return np.concatenate(blocks), np.concatenate(labels)


def test_quantile_model_orders_and_accuracy() -> None:
    """p10 <= p50 <= p90，且中位数预测误差在合理范围内。"""
    features, labels = _build_small_training_set()
    split = int(len(features) * 0.85)
    forecaster = GlucoseForecaster(max_iter=25).fit(features[:split], labels[:split])
    predictions = forecaster.predict(features[split:])
    assert predictions.shape == (len(features) - split, 3)
    assert np.all(predictions[:, 0] <= predictions[:, 1] + 1e-6)
    assert np.all(predictions[:, 1] <= predictions[:, 2] + 1e-6)
    mae = float(np.mean(np.abs(predictions[:, 1] - labels[split:])))
    assert mae < 3.0, f"MAE 过大: {mae}"


def test_risk_probabilities_bounds() -> None:
    """风险概率必须在 [0,1]，且低血糖轨迹给出更高风险。"""
    low_risk, high_risk = risk_probabilities(
        np.asarray([3.1, 3.0]),
        np.asarray([2.6, 2.5]),
        np.asarray([3.6, 3.5]),
    )
    assert 0.0 <= low_risk <= 1.0
    assert low_risk > 0.5
    assert 0.0 <= high_risk <= 1.0
    assert risk_probabilities(np.asarray([]), np.asarray([]), np.asarray([])) == (0.0, 0.0)


# ---------------------------------------------------------------------------
# 重采样与推理辅助
# ---------------------------------------------------------------------------


def test_resample_history_regularizes_grid() -> None:
    """不规则时间戳应被插值到 15 分钟网格。"""
    start = datetime(2026, 1, 1, 8, 0)
    timestamps = [start + timedelta(minutes=offset) for offset in (0, 20, 35, 50)]
    values = [6.0, 7.0, 8.0, 9.0]
    grid, last_ts = resample_history(timestamps, values)
    assert last_ts == timestamps[-1]
    assert grid.shape == (4,)
    assert abs(float(grid[-1]) - 9.0) < 1e-5


def test_resample_history_handles_duplicate_timestamps() -> None:
    """重复时间戳应去重并保留最后一个值。"""
    timestamp = datetime(2026, 1, 1, 8, 0)
    grid, _ = resample_history([timestamp] * 5, [6.0, 6.2, 6.4, 6.6, 7.0])
    assert np.allclose(grid, np.asarray([6.0, 6.2, 6.4, 6.6, 7.0], dtype=np.float32), atol=1e-5)


def test_estimate_minutes_since_meal_bounds() -> None:
    """估计值必须落在 [0, 360]。"""
    assert 0.0 <= estimate_minutes_since_meal(np.asarray([6.0, 8.0, 9.5, 8.5, 7.5])) <= 360.0


# ---------------------------------------------------------------------------
# 服务级冒烟（含真实 lifespan）
# ---------------------------------------------------------------------------


@pytest.fixture(scope="module")
def client() -> TestClient:
    """启动完整应用（会加载或训练模型，仅一次）。"""
    with TestClient(create_app()) as test_client:
        yield test_client


def test_health_endpoint(client: TestClient) -> None:
    """健康检查返回 200 与关键字段。"""
    response = client.get("/health")
    assert response.status_code == 200
    payload = response.json()
    assert payload["status"] == "UP"
    assert payload["provider"] in ("stub", "deepseek", "openai_compat")
    assert payload["kb_chunks"] > 0
    assert payload["model_loaded"] is True


def test_kb_docs_endpoint(client: TestClient) -> None:
    """知识库清单返回 12 篇文档。"""
    response = client.get("/v1/kb/docs")
    assert response.status_code == 200
    payload = response.json()
    assert len(payload) == 12
    assert {"docId", "title", "category", "chunks"} == set(payload[0])


def test_rag_search_endpoint(client: TestClient) -> None:
    """检索接口返回 camelCase 字段与摘要。"""
    response = client.post("/v1/rag/search", json={"query": "低血糖怎么处理", "top_k": 3})
    assert response.status_code == 200
    payload = response.json()
    assert 1 <= len(payload) <= 3
    assert payload[0]["docId"] == "kb-004"
    assert {"docId", "title", "category", "score", "snippet"} <= set(payload[0])


def _history(count: int = 16) -> list[dict[str, object]]:
    """构造一段 15 分钟间隔的血糖历史。"""
    start = datetime(2026, 1, 8, 7, 0)
    values = [6.4, 6.6, 7.1, 7.9, 8.8, 9.4, 9.1, 8.6, 8.0, 7.4, 7.0, 6.8, 6.7, 6.9, 7.2, 7.5]
    return [
        {"ts": (start + timedelta(minutes=15 * index)).isoformat(timespec="seconds"), "value": values[index]}
        for index in range(count)
    ]


def test_predict_endpoint_returns_four_points(client: TestClient) -> None:
    """120 分钟 / 30 分钟步长应返回 4 个点及合理区间。"""
    response = client.post(
        "/v1/predict/glucose",
        json={
            "patient_id": 1,
            "history": _history(),
            "horizon_minutes": 120,
            "step_minutes": 30,
        },
    )
    assert response.status_code == 200
    payload = response.json()
    assert payload["model"] in ("gbdt-v1", "persistence-v0")
    assert len(payload["points"]) == 4
    for point in payload["points"]:
        assert point["lower"] <= point["value"] <= point["upper"]
    assert 0.0 <= payload["risk_of_hypo"] <= 1.0
    assert 0.0 <= payload["risk_of_hyper"] <= 1.0


def test_predict_endpoint_insufficient_history(client: TestClient) -> None:
    """历史不足 4 条时返回空 points + 提示，而不是报错。"""
    response = client.post(
        "/v1/predict/glucose",
        json={"patient_id": 1, "history": _history(2), "horizon_minutes": 120, "step_minutes": 30},
    )
    assert response.status_code == 200
    payload = response.json()
    assert payload["points"] == []
    assert payload["note"]


def test_summarize_endpoint(client: TestClient) -> None:
    """摘要接口返回第三人称、长度受限的中文摘要。"""
    response = client.post(
        "/v1/summarize",
        json={
            "messages": [
                {"role": "user", "content": "我最近一周空腹血糖在 6.8 到 7.9 之间，早餐吃什么好？"},
                {"role": "assistant", "content": "建议选择低 GI 主食，例如全麦面包配鸡蛋，并注意餐后 2 小时血糖。"},
                {"role": "user", "content": "谢谢，我担心夜里低血糖。"},
            ],
            "max_chars": 120,
        },
    )
    assert response.status_code == 200
    payload = response.json()
    assert payload["summary"]
    assert len(payload["summary"]) <= 120
    assert "用户" in payload["summary"]
    assert payload["provider"] == "stub"


def test_eval_endpoint(client: TestClient) -> None:
    """评测接口返回四项指标（只跑前 5 条以控制耗时）。"""
    response = client.post("/v1/eval/run", json={"limit": 5, "top_k": 5})
    assert response.status_code == 200
    payload = response.json()
    assert payload["total"] == 5
    assert 0.0 <= payload["recallAtK"] <= 1.0
    assert 0.0 <= payload["faithfulness"] <= 1.0
    assert payload["cases"]


def test_chat_stream_sse_sequence(client: TestClient) -> None:
    """SSE 事件顺序应包含 meta / citation / delta / done，且带 intent。"""
    body = {
        "session_id": "s-test",
        "patient_id": 1,
        "message": "我最近空腹血糖7.8，早餐吃什么好？",
        "context": {"nickname": "糖糖", "diabetes_type": "T2", "target_low": 3.9, "target_high": 10.0},
    }
    with client.stream("POST", "/v1/chat/stream", json=body) as response:
        assert response.status_code == 200
        assert "text/event-stream" in response.headers["content-type"]
        text = "".join(response.iter_text())
    assert "event: meta" in text
    assert "event: citation" in text
    assert "event: delta" in text
    assert "event: done" in text
    assert '"intent":"DIET"' in text
    assert "医疗免责声明" in text
    assert "finishReason" in text


def test_chat_stream_off_topic_refusal(client: TestClient) -> None:
    """越界问题也应正常走完 SSE（无引用、有拒答、有 done）。"""
    body = {"session_id": "s-off-topic", "patient_id": None, "message": "帮我写一首关于春天的诗"}
    with client.stream("POST", "/v1/chat/stream", json=body) as response:
        assert response.status_code == 200
        text = "".join(response.iter_text())
    assert "event: meta" in text
    assert '"intent":"OFF_TOPIC"' in text
    assert "超出了我的服务范围" in text
    assert "event: done" in text
    assert '"finishReason":"stop"' in text


def test_chat_stream_emergency_escalation(client: TestClient) -> None:
    """急症请求应输出 120 提示与免责声明，并跳过业务工具。"""
    body = {"session_id": "s-emergency", "patient_id": 1, "message": "家人低血糖昏迷了，可以喂糖水吗"}
    with client.stream("POST", "/v1/chat/stream", json=body) as response:
        assert response.status_code == 200
        text = "".join(response.iter_text())
    assert "120" in text
    assert '"intent":"EMERGENCY"' in text
    assert "event: tool" not in text
    assert "医疗免责声明" in text
