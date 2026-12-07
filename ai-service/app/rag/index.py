"""混合检索索引：向量余弦 + BM25 倒排 + RRF 融合。

* **向量检索**：使用归一化后的 float32 矩阵做余弦相似度（矩阵乘法，一次算完）；
* **BM25**：jieba 分词后构建倒排表，按 Robertson-Sparck-Jones 变体打分；
* **RRF（Reciprocal Rank Fusion）**：只看两路召回的名次而不看原始分数，
  避免余弦与 BM25 量纲不可比的问题，``score = Σ 1/(k + rank)``。
"""

from __future__ import annotations

import logging
import math
from collections import Counter, defaultdict
from dataclasses import dataclass
from typing import Sequence

import numpy as np

from app.rag.chunker import Chunk
from app.rag.embedder import Embedder, tokenize

logger = logging.getLogger("app.rag.index")


@dataclass(frozen=True, slots=True)
class SearchHit:
    """一次混合检索的命中结果。"""

    chunk_index: int
    doc_id: str
    score: float
    vector_score: float
    bm25_score: float
    vector_rank: int | None = None
    bm25_rank: int | None = None


class VectorIndex:
    """基于 numpy 的稠密向量索引（余弦相似度）。"""

    def __init__(self, vectors: np.ndarray) -> None:
        if vectors.ndim != 2:
            raise ValueError("vectors 必须是二维矩阵")
        self._matrix = np.ascontiguousarray(vectors, dtype=np.float32)
        norms = np.linalg.norm(self._matrix, axis=1, keepdims=True)
        norms = np.where(norms < 1e-12, 1.0, norms)
        self._matrix = self._matrix / norms

    def __len__(self) -> int:
        return int(self._matrix.shape[0])

    @property
    def dimension(self) -> int:
        """向量维度。"""
        return int(self._matrix.shape[1]) if self._matrix.size else 0

    def search(self, query_vector: np.ndarray, top_k: int) -> list[tuple[int, float]]:
        """返回 ``[(chunk_index, cosine_score), ...]``，按分数降序。"""
        if len(self) == 0 or query_vector.size == 0:
            return []
        query = np.asarray(query_vector, dtype=np.float32).reshape(-1)
        if query.shape[0] != self.dimension:
            raise ValueError(f"查询维度 {query.shape[0]} 与索引维度 {self.dimension} 不一致")
        norm = float(np.linalg.norm(query))
        if norm < 1e-12:
            return []
        scores = self._matrix @ (query / norm)
        top_k = max(1, min(top_k, len(self)))
        # 稳定排序：分数相同时按索引升序，保证结果确定性
        order = np.argsort(-scores, kind="stable")[:top_k]
        return [(int(index), float(scores[index])) for index in order]


class BM25Index:
    """轻量 BM25 倒排索引（支持增量文档集合构建）。"""

    def __init__(self, corpus_tokens: Sequence[Sequence[str]], *, k1: float = 1.5, b: float = 0.75) -> None:
        self.k1 = k1
        self.b = b
        self._doc_count = len(corpus_tokens)
        self._doc_lengths = np.asarray([len(tokens) for tokens in corpus_tokens], dtype=np.float32)
        self._avg_length = float(self._doc_lengths.mean()) if self._doc_count else 0.0
        self._postings: dict[str, list[tuple[int, int]]] = defaultdict(list)
        self._document_frequency: Counter[str] = Counter()

        for doc_index, tokens in enumerate(corpus_tokens):
            counts = Counter(tokens)
            for token, tf in counts.items():
                self._postings[token].append((doc_index, tf))
                self._document_frequency[token] += 1

        self._idf: dict[str, float] = {
            token: math.log(1.0 + (self._doc_count - df + 0.5) / (df + 0.5))
            for token, df in self._document_frequency.items()
        }
        self._scores = np.zeros(self._doc_count, dtype=np.float32)

    def __len__(self) -> int:
        return self._doc_count

    def search(self, query: str, top_k: int) -> list[tuple[int, float]]:
        """对查询做 BM25 打分，返回 ``[(chunk_index, score), ...]``。"""
        if self._doc_count == 0:
            return []
        query_tokens = tokenize(query)
        if not query_tokens:
            return []

        scores = self._scores
        scores.fill(0.0)
        for token in set(query_tokens):
            postings = self._postings.get(token)
            if not postings:
                continue
            idf = self._idf.get(token, 0.0)
            for doc_index, tf in postings:
                length_norm = 1.0 - self.b + self.b * (
                    float(self._doc_lengths[doc_index]) / (self._avg_length or 1.0)
                )
                scores[doc_index] += idf * (tf * (self.k1 + 1.0)) / (tf + self.k1 * length_norm)

        top_k = max(1, min(top_k, self._doc_count))
        order = np.argsort(-scores, kind="stable")[:top_k]
        return [(int(index), float(scores[index])) for index in order if scores[index] > 0.0]


class HybridIndex:
    """向量 + BM25 混合索引，使用 RRF 融合两路召回。"""

    def __init__(
        self,
        chunks: Sequence[Chunk],
        matrix: np.ndarray,
        *,
        rrf_k: int = 60,
    ) -> None:
        if len(chunks) != matrix.shape[0]:
            raise ValueError("chunks 数量与向量矩阵行数不一致")
        self._chunks = list(chunks)
        self._vector_index = VectorIndex(matrix)
        self._bm25_index = BM25Index([tokenize(chunk.text) for chunk in self._chunks])
        self._rrf_k = max(1, rrf_k)

    @property
    def size(self) -> int:
        """索引中的块数量。"""
        return len(self._chunks)

    def search(
        self,
        query: str,
        *,
        query_vector: np.ndarray,
        top_k: int = 5,
        candidate_k: int = 30,
    ) -> list[SearchHit]:
        """混合检索并做 RRF 融合。

        Args:
            query: 原始查询文本（供 BM25 使用）。
            query_vector: 查询向量（供向量检索使用）。
            top_k: 最终返回条数。
            candidate_k: 每路召回的候选数量。

        Returns:
            按 RRF 分数降序的命中列表。
        """
        if not self._chunks:
            return []
        candidate_k = max(top_k, min(candidate_k, len(self._chunks)))

        vector_hits = self._vector_index.search(query_vector, candidate_k)
        bm25_hits = self._bm25_index.search(query, candidate_k)

        fused: dict[int, float] = defaultdict(float)
        vector_scores: dict[int, float] = {}
        bm25_scores: dict[int, float] = {}
        vector_ranks: dict[int, int] = {}
        bm25_ranks: dict[int, int] = {}

        for rank, (index, score) in enumerate(vector_hits, start=1):
            fused[index] += 1.0 / (self._rrf_k + rank)
            vector_scores[index] = score
            vector_ranks[index] = rank
        for rank, (index, score) in enumerate(bm25_hits, start=1):
            fused[index] += 1.0 / (self._rrf_k + rank)
            bm25_scores[index] = score
            bm25_ranks[index] = rank

        # 归一化到 (0, 1]：两路都排第一时为 1.0，便于前端展示
        max_possible = 2.0 / (self._rrf_k + 1)
        ordered = sorted(fused.items(), key=lambda item: (-item[1], item[0]))[:top_k]

        results: list[SearchHit] = []
        for index, raw_score in ordered:
            chunk = self._chunks[index]
            results.append(
                SearchHit(
                    chunk_index=index,
                    doc_id=chunk.doc_id,
                    score=round(min(raw_score / max_possible, 1.0), 6),
                    vector_score=round(vector_scores.get(index, 0.0), 6),
                    bm25_score=round(bm25_scores.get(index, 0.0), 4),
                    vector_rank=vector_ranks.get(index),
                    bm25_rank=bm25_ranks.get(index),
                )
            )
        return results
