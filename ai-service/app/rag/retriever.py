"""对外检索接口：加载知识库、构建混合索引、返回带 score/snippet 的命中。"""

from __future__ import annotations

import logging
import math
import re
from collections import Counter
from dataclasses import dataclass
from typing import Any, Sequence

import numpy as np

from app.config import Settings
from app.rag.chunker import Chunk, Document, load_chunks
from app.rag.embedder import Embedder, HashTfidfEmbedder, build_embedder, tokenize
from app.rag.index import HybridIndex

logger = logging.getLogger("app.rag.retriever")

_SENTENCE_SPLIT_RE = re.compile(r"(?<=[。！？；!?])")
_CJK_RE = re.compile(r"[\u4e00-\u9fff]{2,}")

#: 标题先验中需要忽略的泛化问句词，避免"什么时候"把无关文档顶到第一
_HEADING_STOP_TERMS: frozenset[str] = frozenset(
    {
        "时候", "多久", "怎么办", "怎么", "什么", "哪些", "如何", "为什么",
        "可以", "需要", "是否", "最好", "效果", "主意", "建议", "注意", "最近",
    }
)
#: 单个标题命中项的加权（与 RRF 分数同量纲）
_HEADING_BOOST_PER_HIT = 0.06
#: 标题先验最多累计命中数
_HEADING_BOOST_MAX_HITS = 3
#: 意图 → 优先知识分类。用于"意图感知检索"，对专科文档给予小幅先验。
_INTENT_CATEGORY_HINTS: dict[str, tuple[str, ...]] = {
    "DIET": ("饮食营养",),
    "EXERCISE": ("运动康复",),
    "MEDICATION": ("药物治疗",),
    "MONITORING": ("监测技术",),
    "EMERGENCY": ("急症处理",),
    "GLUCOSE_QUERY": ("监测技术", "急症处理"),
    "FORECAST": ("监测技术",),
    "GESTATIONAL": ("特殊人群",),
}
#: 分类命中的加分（归一化前，与 RRF 分数同量纲）
_CATEGORY_BOOST = 0.25

#: 口语 → 知识库用词的同义词扩展。
#:
#: 知识库是按书面语写的，用户却常说"降糖针""磨了个泡"。BM25 是字面匹配，
#: 这种词面差异会直接导致召回失败（评测集里 q47/q61/q66 就是这么挂的）。
#: 这里只做加法：命中左词时把右词追加到检索查询上，不改变原始 query。
_COLLOQUIAL_SYNONYMS: tuple[tuple[str, str], ...] = (
    ("降糖针", "胰岛素 注射"),
    ("打针", "注射"),
    ("硬块", "硬结 轮换"),
    ("吃完饭", "餐后"),
    ("刚吃完", "餐后"),
    ("躺下", "餐后 活动"),
    ("磨了个泡", "水泡 伤口"),
    ("磨破", "伤口"),
    ("泡", "水泡 伤口"),
    ("脚底", "足部 脚"),
    ("脚", "足部"),
    ("甜食", "糖 水果"),
    ("眼睛", "眼底"),
    ("尿多", "多尿 口渴"),
    ("手抖", "低血糖 冷汗"),
    ("心慌", "低血糖 心悸"),
    ("没劲儿", "乏力"),
)


def expand_query(query: str) -> str:
    """把口语词扩展成知识库用词，用于检索召回（不改动展示给用户的原文）。"""
    extra: list[str] = []
    for colloquial, formal in _COLLOQUIAL_SYNONYMS:
        if colloquial in query and formal not in query:
            extra.append(formal)
    if not extra:
        return query
    return query + " " + " ".join(extra)

#: 查询词 IDF 覆盖率加分：让包含"冰箱""出冷汗"等罕见词的块排到前面
_COVERAGE_BOOST = 0.28


def category_hints(intent: str | None) -> tuple[str, ...]:
    """返回某个意图对应的优先知识分类。

    Args:
        intent: 意图名（如 ``DIET``），大小写不敏感。

    Returns:
        优先分类元组；无先验时返回空元组。
    """
    return _INTENT_CATEGORY_HINTS.get((intent or "").upper(), ())


@dataclass(frozen=True, slots=True)
class RetrievedChunk:
    """一条检索命中。"""

    doc_id: str
    title: str
    category: str
    score: float
    snippet: str
    heading_path: tuple[str, ...]
    body: str

    @property
    def heading_text(self) -> str:
        """标题路径的字符串形式。"""
        return " > ".join(self.heading_path)


class Retriever:
    """知识库检索器（进程内单例，随服务生命周期创建一次）。"""

    def __init__(
        self,
        documents: Sequence[Document],
        chunks: Sequence[Chunk],
        index: HybridIndex,
        embedder: Embedder,
    ) -> None:
        self._documents = list(documents)
        self._chunks = list(chunks)
        self._index = index
        self._embedder = embedder
        self._embedding_degraded = False
        # 查询词覆盖率所需的 chunk 词集合与语料 IDF
        self._chunk_terms: list[set[str]] = [set(tokenize(chunk.text)) for chunk in self._chunks]
        document_frequency: Counter[str] = Counter()
        for terms in self._chunk_terms:
            document_frequency.update(terms)
        corpus_size = max(len(self._chunks), 1)
        self._term_idf: dict[str, float] = {
            token: math.log((corpus_size + 1.0) / (frequency + 0.5)) + 1.0
            for token, frequency in document_frequency.items()
        }

    # ------------------------------------------------------------------
    # 构建
    # ------------------------------------------------------------------
    @classmethod
    def build(cls, settings: Settings) -> "Retriever":
        """从知识库目录构建检索器；任何单点失败都会退化为 BM25-only。"""
        settings.ensure_directories()
        documents, chunks = load_chunks(
            settings.knowledge_dir,
            min_chars=300,
            max_chars=500,
        )
        if not chunks:
            logger.error("知识库为空，RAG 检索将始终返回空结果: %s", settings.knowledge_dir)
            empty = HashTfidfEmbedder(dimension=settings.embedding_dim)
            empty.fit([])
            index = HybridIndex([], np.zeros((0, settings.embedding_dim), dtype=np.float32), rrf_k=settings.rag_rrf_k)
            return cls(documents, chunks, index, empty)

        corpus = [chunk.text for chunk in chunks]
        embedder = build_embedder(
            provider=settings.embedding_provider,
            dimension=settings.embedding_dim,
            base_url=settings.effective_embedding_base_url,
            api_key=settings.effective_embedding_api_key,
            model=settings.embedding_model,
            timeout_seconds=settings.embedding_timeout_seconds,
        )
        try:
            embedder.fit(corpus)
            matrix = embedder.embed_documents(corpus)
            if matrix.shape[0] != len(chunks):
                raise RuntimeError("向量数量与切块数量不一致")
        except Exception as exc:  # noqa: BLE001 - 需要兜底到离线向量
            logger.warning("真实 Embedding 不可用，回落到 HashTfidfEmbedder: %s", exc)
            embedder = HashTfidfEmbedder(dimension=settings.embedding_dim)
            embedder.fit(corpus)
            matrix = embedder.embed_documents(corpus)

        index = HybridIndex(chunks, matrix, rrf_k=settings.rag_rrf_k)
        logger.info(
            "RAG 索引构建完成",
            extra={
                "extra_fields": {
                    "event": "rag.index_built",
                    "documents": len(documents),
                    "chunks": len(chunks),
                    "embedder": embedder.name,
                    "dimension": int(matrix.shape[1]) if matrix.size else 0,
                }
            },
        )
        return cls(documents, chunks, index, embedder)

    @classmethod
    def empty(cls, settings: Settings) -> "Retriever":
        """构造空检索器（知识库加载失败时的兜底，保证服务仍可启动）。"""
        embedder = HashTfidfEmbedder(dimension=settings.embedding_dim)
        embedder.fit([])
        index = HybridIndex(
            [],
            np.zeros((0, settings.embedding_dim), dtype=np.float32),
            rrf_k=settings.rag_rrf_k,
        )
        logger.warning("使用空知识库启动，RAG 将返回空结果")
        return cls([], [], index, embedder)

    # ------------------------------------------------------------------
    # 只读属性
    # ------------------------------------------------------------------
    @property
    def chunk_count(self) -> int:
        """切块总数（/health 使用）。"""
        return len(self._chunks)

    @property
    def document_count(self) -> int:
        """文档总数。"""
        return len(self._documents)

    @property
    def embedder_name(self) -> str:
        """当前向量器名称。"""
        return self._embedder.name

    @property
    def documents(self) -> list[Document]:
        """文档列表（只读用途）。"""
        return list(self._documents)

    def document_stats(self) -> list[dict[str, object]]:
        """返回每篇文档的块数量，用于 ``GET /v1/kb/docs``。"""
        counter: dict[str, int] = {}
        for chunk in self._chunks:
            counter[chunk.doc_id] = counter.get(chunk.doc_id, 0) + 1
        return [
            {
                "doc_id": document.doc_id,
                "title": document.title,
                "category": document.category,
                "chunks": counter.get(document.doc_id, 0),
            }
            for document in self._documents
        ]

    # ------------------------------------------------------------------
    # 检索
    # ------------------------------------------------------------------
    def search(
        self,
        query: str,
        top_k: int = 5,
        *,
        candidate_k: int | None = None,
        dedupe_by_doc: bool = True,
        min_score: float = 0.0,
        intent: str | None = None,
    ) -> list[RetrievedChunk]:
        """执行混合检索。

        Args:
            query: 查询文本。
            top_k: 返回条数；``dedupe_by_doc=True`` 时表示返回的文档数。
            candidate_k: 每路召回的候选数量，默认取 ``top_k * 6``。
            dedupe_by_doc: 是否按文档去重（每篇文档只保留最相关的块）。
            min_score: 过滤阈值（归一化后的融合分数）。
            intent: 可选的意图名，用于给匹配分类加先验（意图感知检索）。

        Returns:
            检索命中列表，按相关度降序。
        """
        query = (query or "").strip()
        if not query or self._index.size == 0:
            return []

        # 口语扩展：只作用于检索，不改变对外展示的 query
        retrieval_query = expand_query(query)

        candidate = candidate_k or max(top_k * 6, 20)
        query_vector = self._embed_query(retrieval_query)
        hits = self._index.search(
            retrieval_query,
            query_vector=query_vector,
            top_k=len(self._chunks) if dedupe_by_doc else top_k,
            candidate_k=candidate,
        )

        # 标题先验 + 意图分类先验 + 查询词 IDF 覆盖率，修正纯词频检索的偏差
        heading_terms = self._heading_terms(query)
        preferred_categories = set(category_hints(intent))
        query_terms = set(tokenize(query))
        total_idf = sum(self._term_idf.get(token, 1.0) for token in query_terms) or 1.0
        if hits and (heading_terms or preferred_categories or query_terms):
            scored: list[tuple[float, Any]] = []
            for hit in hits:
                chunk = self._chunks[hit.chunk_index]
                boost = 0.0
                if heading_terms:
                    # 文档标题比小节标题更能代表主题，给予 2 倍权重
                    title_hits = sum(1 for term in heading_terms if term in chunk.doc_title)
                    section_hits = sum(
                        1 for term in heading_terms if term in " ".join(chunk.heading_path)
                    )
                    points = min(2 * title_hits + section_hits, _HEADING_BOOST_MAX_HITS + 1)
                    boost += _HEADING_BOOST_PER_HIT * points
                if chunk.category in preferred_categories:
                    boost += _CATEGORY_BOOST
                # 查询词 IDF 覆盖率：罕见词命中比高频词重复更有价值
                matched_idf = sum(
                    self._term_idf.get(token, 1.0)
                    for token in query_terms
                    if token in self._chunk_terms[hit.chunk_index]
                )
                boost += _COVERAGE_BOOST * (matched_idf / total_idf)
                scored.append((hit.score + boost, hit))
            scored.sort(key=lambda item: (-item[0], item[1].chunk_index))
            normalized_max = max(score for score, _ in scored) or 1.0
            ranked_hits = [(hit, min(score / normalized_max, 1.0)) for score, hit in scored]
        else:
            ranked_hits = [(hit, hit.score) for hit in hits]

        results: list[RetrievedChunk] = []
        seen_docs: set[str] = set()
        for hit, score in ranked_hits:
            if score < min_score:
                continue
            chunk = self._chunks[hit.chunk_index]
            if dedupe_by_doc:
                if chunk.doc_id in seen_docs:
                    continue
                seen_docs.add(chunk.doc_id)
            results.append(
                RetrievedChunk(
                    doc_id=chunk.doc_id,
                    title=chunk.doc_title,
                    category=chunk.category,
                    score=round(score, 6),
                    snippet=make_snippet(chunk.body, query),
                    heading_path=chunk.heading_path,
                    body=chunk.body,
                )
            )
            if len(results) >= top_k:
                break
        return results

    def _heading_terms(self, query: str) -> list[str]:
        """提取用于标题先验的查询词（去掉泛化问句词）。"""
        return [
            token
            for token in dict.fromkeys(tokenize(query))
            if len(token) >= 2 and token not in _HEADING_STOP_TERMS
        ]

    def search_as_dicts(self, query: str, top_k: int = 5) -> list[dict[str, object]]:
        """检索并转换为 ``/v1/rag/search`` 的响应结构。"""
        return [
            {
                "doc_id": item.doc_id,
                "title": item.title,
                "category": item.category,
                "score": item.score,
                "snippet": item.snippet,
            }
            for item in self.search(query, top_k=top_k)
        ]

    def embed(self, text: str) -> np.ndarray:
        """对外暴露查询向量化，语义缓存需要它做相似度比对。"""
        return self._embed_query(text)

    def _embed_query(self, query: str) -> np.ndarray:
        """向量化查询；远端 Embedding 故障时退化为零向量（仅 BM25 生效）。"""
        try:
            return self._embedder.embed_query(query)
        except Exception as exc:  # noqa: BLE001
            if not self._embedding_degraded:
                logger.warning("查询向量化失败，本次退化为 BM25-only: %s", exc)
                self._embedding_degraded = True
            return np.zeros(self._embedder.dimension, dtype=np.float32)


def _char_ngrams(text: str, size: int = 2) -> set[str]:
    """提取查询中的中文 n-gram，用于挑选最相关的摘要句。"""
    grams: set[str] = set()
    for run in _CJK_RE.findall(text):
        for index in range(len(run) - size + 1):
            grams.add(run[index : index + size])
    for token in tokenize(text):
        if len(token) >= 2:
            grams.add(token)
    return grams


def _truncate(text: str, max_chars: int) -> str:
    """截断到 ``max_chars``，尽量在句读处断开并补省略号。"""
    if len(text) <= max_chars:
        return text
    window = text[:max_chars]
    for delimiter in ("。", "；", "！", "？", "，"):
        index = window.rfind(delimiter)
        if index >= max_chars // 2:
            return window[: index + 1]
    return window.rstrip() + "…"


def make_snippet(body: str, query: str = "", max_chars: int = 150) -> str:
    """从块正文中抽取与查询最相关的摘要。

    策略：按句子切分，按查询 n-gram 命中数打分选出最佳句；不足长度时
    顺延后续句子，最终按 ``max_chars`` 截断。
    """
    text = re.sub(r"\s+", " ", body).strip()
    if not text:
        return ""
    if not query:
        return _truncate(text, max_chars)

    sentences = [item.strip() for item in _SENTENCE_SPLIT_RE.split(text) if item.strip()]
    # 参考文献行信息量低，不作为摘要候选
    sentences = [
        item for item in sentences if not item.startswith(("参考：", "参考:", ">"))
    ]
    if not sentences:
        return _truncate(text, max_chars)

    grams = _char_ngrams(query)
    best_index, best_score = 0, -1
    for index, sentence in enumerate(sentences):
        score = sum(1 for gram in grams if gram in sentence)
        if score > best_score:
            best_index, best_score = index, score

    # 小节标签优先：如"早餐示例：""常用部位："，比通用词频更能代表查询意图
    label_index = _label_match_index(sentences, query)
    if label_index is not None:
        snippet = _truncate("".join(sentences[label_index:]), max_chars)
        return f"…{snippet}" if label_index > 0 else snippet

    # 命中句前再带一句上下文，避免摘要从半句话开始、脱离小节主题
    start_index = best_index
    if best_index > 0:
        with_previous = len(sentences[best_index - 1]) + len(sentences[best_index])
        if with_previous <= max_chars * 0.9:
            start_index = best_index - 1

    snippet = "".join(sentences[start_index:])
    snippet = _truncate(snippet, max_chars)
    return f"…{snippet}" if start_index > 0 else snippet


def _label_match_index(sentences: Sequence[str], query: str) -> int | None:
    """找出以查询词开头的小节标签句（如"早餐示例：..."）。"""
    words = [
        token
        for token in dict.fromkeys(tokenize(query))
        if len(token) >= 2 and token not in _HEADING_STOP_TERMS
    ]
    if not words:
        return None
    for index, sentence in enumerate(sentences):
        head, separator, _ = sentence.partition("：")
        if separator and len(head) <= 14 and any(word in head for word in words):
            return index
    return None
