"""语义缓存：把「问过的相似问题」直接复用历史回答。

只缓存**不依赖患者实时数据**的知识类回答（编排器判定为"无需调用工具"）。
带患者数据的回答（"我最近血糖怎么样"）会随时间变化，缓存它等于给出过期建议，
这是本模块最重要的边界。
"""

from __future__ import annotations

import asyncio
import time
from collections import OrderedDict
from dataclasses import dataclass, field
from typing import Any

import numpy as np

from app.config import Settings
from app.observability import log_event

import logging

logger = logging.getLogger("app.cache.semantic")


@dataclass(slots=True)
class CacheEntry:
    """一条缓存记录。"""

    question: str
    scope: str
    top_doc: str
    embedding: np.ndarray
    answer: str
    citations: list[dict[str, Any]] = field(default_factory=list)
    intent: str = ""
    provider: str = ""
    created_at: float = 0.0
    hits: int = 0


@dataclass(slots=True)
class CacheLookup:
    """一次查询结果。"""

    entry: CacheEntry
    similarity: float


class SemanticCache:
    """基于向量相似度的进程内缓存。

    设计取舍：
    - **进程内 + LRU**：命中率只在单 worker 内累计，多 worker 各自一份。
      换来的是零依赖、零网络往返（一次查找 < 0.1ms）。真要多实例共享再换 Redis。
    - **TTL**：知识库和话术会变，过期比"永远正确"更重要。
    - **阈值**：低于阈值宁可不命中，也不要给出"似是而非"的回答。
    """

    def __init__(self, settings: Settings) -> None:
        self._enabled = settings.semantic_cache_enabled
        self._threshold = settings.semantic_cache_threshold
        self._ttl = settings.semantic_cache_ttl_seconds
        self._max_entries = settings.semantic_cache_max_entries
        self._min_answer_chars = settings.semantic_cache_min_answer_chars
        self._entries: OrderedDict[str, CacheEntry] = OrderedDict()
        self._lock = asyncio.Lock()
        self._lookups = 0
        self._hits = 0

    # ------------------------------------------------------------------ 查询

    async def lookup(
        self,
        query: str,
        embedding: np.ndarray,
        scope: str = "anon",
        intent: str | None = None,
        top_doc: str | None = None,
    ) -> CacheLookup | None:
        """按相似度查找缓存；作用域不同、过期、低于阈值都返回 None。"""
        if not self._enabled or not self._entries:
            return None

        now = time.time()
        best: CacheEntry | None = None
        best_score = -1.0

        async with self._lock:
            self._lookups += 1
            for key, entry in list(self._entries.items()):
                if now - entry.created_at > self._ttl:
                    self._entries.pop(key, None)
                    continue
                if entry.scope != scope:
                    # 个性化答案不跨患者复用
                    continue
                if intent is not None and entry.intent and entry.intent != intent:
                    # 意图不同说明问的不是一类问题，向量再近也不复用
                    continue
                if top_doc and entry.top_doc and entry.top_doc != top_doc:
                    # 命中的知识文档不同，说明考点不同
                    continue
                score = _cosine(embedding, entry.embedding)
                if score > best_score:
                    best_score = score
                    best = entry

            if best is None or best_score < self._threshold:
                log_event(
                    logger,
                    "cache.miss",
                    query_chars=len(query),
                    best_score=round(best_score, 4) if best else 0.0,
                    entries=len(self._entries),
                )
                return None

            best.hits += 1
            self._hits += 1
            # LRU：命中即移到队尾
            for key, entry in list(self._entries.items()):
                if entry is best:
                    self._entries.move_to_end(key)
                    break

            log_event(
                logger,
                "cache.hit",
                query_chars=len(query),
                similarity=round(best_score, 4),
                cached_question=best.question[:40],
                entry_hits=best.hits,
            )
            return CacheLookup(entry=best, similarity=round(best_score, 4))

    # ------------------------------------------------------------------ 写入

    async def put(
        self,
        question: str,
        embedding: np.ndarray,
        answer: str,
        *,
        citations: list[dict[str, Any]] | None = None,
        intent: str = "",
        provider: str = "",
        scope: str = "anon",
        top_doc: str = "",
    ) -> None:
        """写入一条缓存。回答过短（如拒答、报错）不缓存。"""
        if not self._enabled:
            return
        if len(answer.strip()) < self._min_answer_chars:
            return

        key = question.strip()
        async with self._lock:
            self._entries[key] = CacheEntry(
                question=key,
                scope=scope,
                top_doc=top_doc,
                embedding=embedding,
                answer=answer,
                citations=citations or [],
                intent=intent,
                provider=provider,
                created_at=time.time(),
            )
            self._entries.move_to_end(key)
            while len(self._entries) > self._max_entries:
                self._entries.popitem(last=False)

    # ------------------------------------------------------------------ 运维

    async def clear(self) -> int:
        async with self._lock:
            count = len(self._entries)
            self._entries.clear()
            return count

    async def stats(self) -> dict[str, Any]:
        async with self._lock:
            now = time.time()
            alive = [e for e in self._entries.values() if now - e.created_at <= self._ttl]
            total_hits = sum(e.hits for e in alive)
            return {
                "enabled": self._enabled,
                "entries": len(alive),
                "max_entries": self._max_entries,
                "threshold": self._threshold,
                "ttl_seconds": self._ttl,
                "lookups": self._lookups,
                "hits": self._hits,
                "hit_rate": round(self._hits / self._lookups, 4) if self._lookups else 0.0,
                "entry_hits": total_hits,
                "scopes": len({e.scope for e in alive}),
            }


def _cosine(a: np.ndarray, b: np.ndarray) -> float:
    """余弦相似度；任一为零向量时返回 0（HashTfIdf 对未知词会给出零向量）。"""
    na = float(np.linalg.norm(a))
    nb = float(np.linalg.norm(b))
    if na == 0.0 or nb == 0.0:
        return 0.0
    return float(np.dot(a, b) / (na * nb))
