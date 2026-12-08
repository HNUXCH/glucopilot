"""语义缓存单测。

重点验证四件事：相似命中、不相似不命中、过期失效、容量淘汰。
这几条一旦写错，线上表现是"答案张冠李戴"或"缓存永不失效"，都很难靠肉眼发现。

注：项目没装 pytest-asyncio，这里用 asyncio.run 包一层，保持零新增依赖。
"""

from __future__ import annotations

import asyncio
import time

import numpy as np

from app.cache.semantic import SemanticCache, _cosine
from app.config import get_settings


def make_cache(**overrides) -> SemanticCache:
    settings = get_settings()
    updated = {
        "semantic_cache_enabled": True,
        "semantic_cache_threshold": 0.9,
        "semantic_cache_ttl_seconds": 3600,
        "semantic_cache_max_entries": 8,
        "semantic_cache_min_answer_chars": 10,
    }
    updated.update(overrides)
    return SemanticCache(settings.model_copy(update=updated))


def vec(seed: int) -> np.ndarray:
    rng = np.random.default_rng(seed)
    return rng.random(64).astype(np.float32)


def test_hit_on_similar_vector() -> None:
    async def scenario() -> None:
        cache = make_cache()
        base = vec(1)
        await cache.put("低血糖怎么办", base, "立即补充 15 克快速碳水，15 分钟后复测。", intent="EMERGENCY")

        lookup = await cache.lookup("低血糖了怎么办", base + 0.001)
        assert lookup is not None
        assert lookup.entry.intent == "EMERGENCY"
        assert lookup.similarity >= 0.9

    asyncio.run(scenario())


def test_miss_on_unrelated_vector() -> None:
    async def scenario() -> None:
        cache = make_cache()
        await cache.put("低血糖怎么办", vec(1), "立即补充 15 克快速碳水，15 分钟后复测。")
        assert await cache.lookup("完全无关的问题", vec(999)) is None

    asyncio.run(scenario())


def test_rejects_short_answer() -> None:
    """拒答文案、报错这类短回答没有复用价值，写入时就丢掉。"""

    async def scenario() -> None:
        cache = make_cache()
        await cache.put("你好", vec(2), "抱歉")
        assert (await cache.stats())["entries"] == 0

    asyncio.run(scenario())


def test_ttl_expiry() -> None:
    async def scenario() -> None:
        cache = make_cache(semantic_cache_ttl_seconds=1)
        base = vec(3)
        await cache.put("问题", base, "一段足够长的回答内容，用于验证过期逻辑。")

        entry = next(iter(cache._entries.values()))
        entry.created_at = time.time() - 5  # 直接改时间，避免 sleep

        assert await cache.lookup("问题", base) is None
        assert (await cache.stats())["entries"] == 0

    asyncio.run(scenario())


def test_lru_eviction() -> None:
    async def scenario() -> None:
        cache = make_cache(semantic_cache_max_entries=2)
        await cache.put("问题一", vec(10), "回答内容足够长，用于测试容量上限。", intent="DIET")
        await cache.put("问题二", vec(11), "回答内容足够长，用于测试容量上限。", intent="DIET")
        await cache.put("问题三", vec(12), "回答内容足够长，用于测试容量上限。", intent="DIET")

        assert (await cache.stats())["entries"] == 2
        assert await cache.lookup("问题一", vec(10)) is None  # 最早的被淘汰
        assert await cache.lookup("问题三", vec(12)) is not None

    asyncio.run(scenario())


def test_disabled_never_hits() -> None:
    async def scenario() -> None:
        cache = make_cache(semantic_cache_enabled=False)
        base = vec(4)
        await cache.put("问题", base, "回答内容足够长，用于验证开关。")
        assert await cache.lookup("问题", base) is None
        assert (await cache.stats())["entries"] == 0

    asyncio.run(scenario())


def test_stats_hit_rate() -> None:
    async def scenario() -> None:
        cache = make_cache()
        base = vec(5)
        await cache.put("问题", base, "回答内容足够长，用于验证统计口径。")
        await cache.lookup("问题", base)
        await cache.lookup("另一个问题", vec(777))

        stats = await cache.stats()
        assert stats["lookups"] == 2
        assert stats["hits"] == 1
        assert stats["hit_rate"] == 0.5

    asyncio.run(scenario())


def test_clear() -> None:
    async def scenario() -> None:
        cache = make_cache()
        await cache.put("问题", vec(6), "回答内容足够长，用于验证清空。")
        assert await cache.clear() == 1
        assert (await cache.stats())["entries"] == 0

    asyncio.run(scenario())


def test_cosine_handles_zero_vector() -> None:
    zero = np.zeros(8, dtype=np.float32)
    assert _cosine(zero, vec(7)) == 0.0
    assert _cosine(zero, zero) == 0.0
def test_scope_isolation() -> None:
    """不同患者的个性化答案不能互相复用。"""

    async def scenario() -> None:
        cache = make_cache()
        base = vec(8)
        await cache.put("我的血糖目标是多少", base, "你的目标范围是 3.9-10.0。", scope="p1")

        assert await cache.lookup("我的血糖目标是多少", base, scope="p1") is not None
        assert await cache.lookup("我的血糖目标是多少", base, scope="p2") is None

    asyncio.run(scenario())
def test_top_doc_must_match() -> None:
    """向量很近但命中的知识文档不同 -> 不复用（防同一话题不同考点串答案）。"""

    async def scenario() -> None:
        cache = make_cache()
        base = vec(9)
        await cache.put("血糖仪怎么校准", base, "血糖仪校准需要用标准液，具体步骤见说明书。", intent="MONITORING", top_doc="kb-008")

        assert await cache.lookup("血糖仪怎么校准", base, intent="MONITORING", top_doc="kb-008") is not None
        assert await cache.lookup("血糖仪怎么校准", base, intent="MONITORING", top_doc="kb-009") is None

    asyncio.run(scenario())