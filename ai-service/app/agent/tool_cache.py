"""工具结果复用：同一会话内短时间内重复查询不再打 Java。

为什么需要：用户围绕血糖连问三句（"最近怎么样" → "空腹呢" → "餐后呢"），
规则规划器每一轮都会调 `get_glucose_summary` + `get_recent_readings`，
三次请求打三次 Java、查三次库，而这些数据在几十秒内不会变。

边界：
- 只缓存**读**工具（`create_glucose_reminder` 这类写操作不缓存）；
- 按「会话 + 工具 + 参数」为键，不跨会话共享（不同患者不能串数据）；
- TTL 60 秒，过期即失效，避免用户看到陈旧结论。
"""

from __future__ import annotations

import asyncio
import json
import time
from collections import OrderedDict
from dataclasses import dataclass
from typing import Any

import logging

logger = logging.getLogger("app.agent.tool_cache")


@dataclass(slots=True)
class _Entry:
    outcome: Any  # ToolOutcome，避免循环 import 用 Any
    created_at: float


class ToolResultCache:
    """进程内的工具结果缓存（LRU + TTL）。"""

    #: 写操作用工具，永不缓存
    WRITE_TOOLS: frozenset[str] = frozenset({"create_glucose_reminder"})

    def __init__(self, *, ttl_seconds: float = 60.0, max_entries: int = 256) -> None:
        self._ttl = ttl_seconds
        self._max_entries = max_entries
        self._entries: OrderedDict[str, _Entry] = OrderedDict()
        self._lock = asyncio.Lock()
        self._hits = 0
        self._misses = 0

    @staticmethod
    def make_key(session_id: str, tool: str, arguments: dict[str, Any]) -> str:
        """参数用稳定序列化，避免字典顺序不同导致同一调用算两个键。"""
        payload = json.dumps(arguments, ensure_ascii=False, sort_keys=True)
        return f"{session_id}|{tool}|{payload}"

    async def get(self, session_id: str, tool: str, arguments: dict[str, Any]) -> Any | None:
        if tool in self.WRITE_TOOLS:
            return None
        key = self.make_key(session_id, tool, arguments)
        async with self._lock:
            entry = self._entries.get(key)
            if entry is None:
                self._misses += 1
                return None
            if time.time() - entry.created_at > self._ttl:
                self._entries.pop(key, None)
                self._misses += 1
                return None
            self._entries.move_to_end(key)
            self._hits += 1
            return entry.outcome

    async def put(self, session_id: str, tool: str, arguments: dict[str, Any], outcome: Any) -> None:
        if tool in self.WRITE_TOOLS or not getattr(outcome, "ok", False):
            return
        key = self.make_key(session_id, tool, arguments)
        async with self._lock:
            self._entries[key] = _Entry(outcome=outcome, created_at=time.time())
            self._entries.move_to_end(key)
            while len(self._entries) > self._max_entries:
                self._entries.popitem(last=False)

    async def stats(self) -> dict[str, Any]:
        async with self._lock:
            total = self._hits + self._misses
            return {
                "entries": len(self._entries),
                "hits": self._hits,
                "misses": self._misses,
                "hit_rate": round(self._hits / total, 4) if total else 0.0,
                "ttl_seconds": self._ttl,
                "max_entries": self._max_entries,
            }

    async def clear(self) -> int:
        async with self._lock:
            count = len(self._entries)
            self._entries.clear()
            return count
