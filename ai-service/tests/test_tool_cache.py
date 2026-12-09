"""工具结果复用与两级规划合并的单测。

这两块一旦写错，症状分别是「用户看到昨天/别人的血糖数据」和
「该查的工具没查」，都属于静默错误——必须用用例锁住。
"""

from __future__ import annotations

import asyncio
import time
from dataclasses import dataclass
from typing import Any

from app.agent.orchestrator import Orchestrator, PlannedTool
from app.agent.tool_cache import ToolResultCache


@dataclass
class _Outcome:
    """冒充 ToolOutcome（缓存只依赖 name/arguments/ok/data/error）。"""

    name: str
    arguments: dict[str, Any]
    ok: bool = True
    data: Any = None
    error: str | None = None
    latency_ms: float = 10.0


def test_cache_hit_within_ttl() -> None:
    async def scenario() -> None:
        cache = ToolResultCache(ttl_seconds=60)
        args = {"days": 7}
        assert await cache.get("s1", "get_glucose_summary", args) is None

        await cache.put("s1", "get_glucose_summary", args, _Outcome("get_glucose_summary", args, data={"avg": 7.2}))
        hit = await cache.get("s1", "get_glucose_summary", args)
        assert hit is not None
        assert hit.data == {"avg": 7.2}

    asyncio.run(scenario())


def test_cache_key_is_argument_order_insensitive() -> None:
    async def scenario() -> None:
        cache = ToolResultCache()
        await cache.put("s1", "tool", {"a": 1, "b": 2}, _Outcome("tool", {"a": 1, "b": 2}))
        # 参数顺序不同应视为同一次调用
        assert await cache.get("s1", "tool", {"b": 2, "a": 1}) is not None

    asyncio.run(scenario())


def test_cache_isolated_by_session() -> None:
    async def scenario() -> None:
        cache = ToolResultCache()
        args: dict[str, Any] = {}
        await cache.put("s1", "get_patient_profile", args, _Outcome("get_patient_profile", args))
        assert await cache.get("s2", "get_patient_profile", args) is None

    asyncio.run(scenario())


def test_write_tools_never_cached() -> None:
    async def scenario() -> None:
        cache = ToolResultCache()
        args: dict[str, Any] = {"remind_time": "07:00"}
        await cache.put("s1", "create_glucose_reminder", args, _Outcome("create_glucose_reminder", args))
        assert await cache.get("s1", "create_glucose_reminder", args) is None

    asyncio.run(scenario())


def test_failed_outcome_not_cached() -> None:
    async def scenario() -> None:
        cache = ToolResultCache()
        args: dict[str, Any] = {}
        await cache.put("s1", "get_recent_readings", args, _Outcome("get_recent_readings", args, ok=False, error="boom"))
        assert await cache.get("s1", "get_recent_readings", args) is None

    asyncio.run(scenario())


def test_ttl_expiry() -> None:
    async def scenario() -> None:
        cache = ToolResultCache(ttl_seconds=1)
        args: dict[str, Any] = {}
        await cache.put("s1", "tool", args, _Outcome("tool", args))
        # 直接改创建时间，避免 sleep
        entry = next(iter(cache._entries.values()))
        entry.created_at = time.time() - 5
        assert await cache.get("s1", "tool", args) is None

    asyncio.run(scenario())


def test_lru_eviction() -> None:
    async def scenario() -> None:
        cache = ToolResultCache(max_entries=2)
        for index in range(3):
            args = {"i": index}
            await cache.put("s", "tool", args, _Outcome("tool", args))
        stats = await cache.stats()
        assert stats["entries"] == 2
        assert await cache.get("s", "tool", {"i": 0}) is None

    asyncio.run(scenario())


def test_merge_plans_union_and_cap() -> None:
    rule = [PlannedTool("get_patient_profile"), PlannedTool("get_glucose_summary", {"days": 7})]
    llm = [PlannedTool("get_recent_readings", {"limit": 10}), PlannedTool("get_patient_profile")]

    merged = Orchestrator._merge_plans(rule, llm, max_tools=4)
    names = [item.name for item in merged]
    # LLM 顺序优先，规则里独有的工具补在后面，重复项去掉
    assert names == ["get_recent_readings", "get_patient_profile", "get_glucose_summary"]

    capped = Orchestrator._merge_plans(rule, llm, max_tools=2)
    assert len(capped) == 2


def test_merge_plans_empty_llm_keeps_rule() -> None:
    rule = [PlannedTool("get_patient_profile")]
    merged = Orchestrator._merge_plans(rule, [], max_tools=4)
    assert [item.name for item in merged] == ["get_patient_profile"]
