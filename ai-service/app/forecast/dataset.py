"""合成 CGM 血糖序列生成器。

生成模型（可解释、可控、可复现）
--------------------------------
``血糖(t) = 基础空腹 + 黎明现象(t) + Σ 餐后吸收曲线(t) + 日间漂移 + AR(1) 噪声``

* 基础空腹：5.2~6.8 mmol/L 的个体差异；
* 黎明现象：凌晨 3–5 点高斯形抬升 0.3~0.9 mmol/L；
* 三餐：进食时刻 7:00~8:30 / 11:30~13:00 / 17:30~19:30，餐后 60~90 分钟
  达到峰值，峰值增量 2.5~4.5 mmol/L，采用 Gamma 形吸收曲线（起效快、拖尾慢）；
* 噪声：AR(1) 有色噪声（比白噪声更接近真实 CGM 的连续抖动）；
* 规模：默认 200 名患者 × 90 天 × 每 15 分钟一个点，float32 存储约 7 MB。

生成结果仅用于训练/演示，不代表真实患者数据。
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Iterator

import numpy as np

#: 每 15 分钟一个点
POINTS_PER_DAY = 96
#: 采样间隔（分钟）
STEP_MINUTES = 15


@dataclass(frozen=True, slots=True)
class PatientProfile:
    """单个合成患者的代谢特征。"""

    patient_id: int
    seed: int
    base_fasting: float
    dawn_amplitude: float
    meal_gains: tuple[float, float, float]
    meal_peak_minutes: tuple[int, int, int]
    meal_times: tuple[int, int, int]
    noise_sigma: float
    ar_coefficient: float
    daily_drift: float


def generate_profile(patient_id: int, seed: int = 2025) -> PatientProfile:
    """根据患者编号确定性地生成个体特征。"""
    rng = np.random.default_rng(seed + patient_id * 7919)
    base_fasting = float(rng.uniform(5.2, 6.8))
    dawn = float(rng.uniform(0.3, 0.9))
    gains = tuple(float(value) for value in rng.uniform(2.5, 4.5, size=3))
    peaks = tuple(int(value) for value in rng.integers(60, 91, size=3))
    meal_times = (
        int(rng.integers(7 * 60, 8 * 60 + 31)),      # 早餐 07:00–08:30
        int(rng.integers(11 * 60 + 30, 13 * 60 + 1)),  # 午餐 11:30–13:00
        int(rng.integers(17 * 60 + 30, 19 * 60 + 31)),  # 晚餐 17:30–19:30
    )
    return PatientProfile(
        patient_id=patient_id,
        seed=seed + patient_id,
        base_fasting=round(base_fasting, 3),
        dawn_amplitude=round(dawn, 3),
        meal_gains=tuple(round(value, 3) for value in gains),
        meal_peak_minutes=peaks,
        meal_times=meal_times,
        noise_sigma=round(float(rng.uniform(0.12, 0.26)), 3),
        ar_coefficient=round(float(rng.uniform(0.86, 0.95)), 3),
        daily_drift=round(float(rng.uniform(0.10, 0.30)), 3),
    )


def generate_series(
    profile: PatientProfile,
    days: int = 90,
    *,
    seed: int | None = None,
) -> np.ndarray:
    """生成一名患者连续 ``days`` 天的血糖序列。

    Args:
        profile: 患者特征。
        days: 天数。
        seed: 可选的噪声种子（默认使用 profile.seed）。

    Returns:
        ``float32`` 一维数组，长度为 ``days * 96``。
    """
    if days <= 0:
        raise ValueError("days 必须为正整数")
    points_per_day = POINTS_PER_DAY
    total = days * points_per_day
    rng = np.random.default_rng(profile.seed if seed is None else seed)

    minutes_of_day = (np.arange(total, dtype=np.float32) * STEP_MINUTES) % (24 * 60)
    values = np.full(total, profile.base_fasting, dtype=np.float32)

    # 黎明现象：凌晨 3–5 点，以 04:00 为中心的高斯抬升
    dawn_delta = np.minimum(
        np.abs(minutes_of_day - 4 * 60),
        np.abs(minutes_of_day - 4 * 60 - 24 * 60),
    )
    values += profile.dawn_amplitude * np.exp(-0.5 * (dawn_delta / 75.0) ** 2).astype(np.float32)

    # 三餐吸收曲线：Gamma 形，餐后 peak 分钟达峰，6 小时基本回落
    for meal_time, gain, peak in zip(profile.meal_times, profile.meal_gains, profile.meal_peak_minutes):
        elapsed = (minutes_of_day - meal_time) % (24 * 60)
        within = elapsed <= 6 * 60
        normalized = np.clip(elapsed / float(peak), 1e-3, None)
        shape = (normalized * np.exp(1.0 - normalized)).astype(np.float32)
        values += np.where(within, gain * shape, 0.0).astype(np.float32)

    # AR(1) 有色噪声：按天并行生成，避免逐点 Python 循环
    white = rng.normal(0.0, profile.noise_sigma, size=(days, points_per_day)).astype(np.float32)
    noise = np.empty_like(white)
    previous = rng.normal(0.0, profile.noise_sigma, size=days).astype(np.float32)
    phi = profile.ar_coefficient
    for index in range(points_per_day):
        previous = phi * previous + white[:, index]
        noise[:, index] = previous
    values += noise.reshape(-1)

    # 轻微日间基线漂移（睡眠、作息、压力的综合影响）
    daily_offset = rng.normal(0.0, profile.daily_drift, size=(days, 1)).astype(np.float32)
    values += np.repeat(daily_offset, points_per_day, axis=0).reshape(-1)

    return np.clip(values, 2.2, 22.0).astype(np.float32)


def minutes_since_last_meal(profile: PatientProfile, total_points: int) -> np.ndarray:
    """为序列每个时间点计算"距上一餐的分钟数"（截断到 360 分钟）。"""
    minutes_of_day = (np.arange(total_points, dtype=np.float32) * STEP_MINUTES) % (24 * 60)
    deltas = np.stack([(minutes_of_day - meal_time) % (24 * 60) for meal_time in profile.meal_times])
    return np.clip(deltas.min(axis=0), 0.0, 360.0).astype(np.float32)


def generate_dataset(
    n_patients: int = 200,
    days: int = 90,
    seed: int = 2025,
    *,
    verbose: bool = False,
) -> tuple[list[PatientProfile], np.ndarray]:
    """生成多患者数据集。

    Returns:
        ``(profiles, series)``，其中 ``series`` 形状为 ``(n_patients, days*96)``。
    """
    if n_patients <= 0:
        raise ValueError("n_patients 必须为正整数")
    profiles: list[PatientProfile] = []
    matrix = np.empty((n_patients, days * POINTS_PER_DAY), dtype=np.float32)
    for index in range(n_patients):
        profile = generate_profile(index + 1, seed=seed)
        profiles.append(profile)
        matrix[index] = generate_series(profile, days)
        if verbose and (index + 1) % 50 == 0:
            print(f"[dataset] 已生成 {index + 1}/{n_patients} 名患者")
    return profiles, matrix


def iter_windows(series: np.ndarray, stride: int = 16) -> Iterator[np.ndarray]:
    """按固定步长遍历序列（调试 / 特征检查用）。"""
    for start in range(0, len(series) - 16, stride):
        yield series[start : start + 16]
