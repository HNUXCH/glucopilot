"""可插拔文本向量化。

默认实现 :class:`HashTfidfEmbedder` 的设计：
    jieba 分词 + 中文 char-bigram
        → TF-IDF 加权（IDF 由知识库语料统计）
        → 特征哈希（blake2b，固定 512 维、带符号）
        → L2 归一化

该实现零第三方模型依赖、完全确定性（同样输入必然得到同样向量），
因此可以在离线环境、CI 与单测中稳定复现。配置了真实 Embedding 服务时
使用 :class:`OpenAICompatEmbedder`。
"""

from __future__ import annotations

import hashlib
import logging
import math
import re
from abc import ABC, abstractmethod
from collections import Counter
from typing import Sequence

import jieba
import numpy as np

logger = logging.getLogger("app.rag.embedder")

#: 中文停用词（高频、区分度低）
_STOPWORDS: frozenset[str] = frozenset(
    """
    的 了 和 与 及 或 是 在 有 对 也 都 而 还 就 被 把 让 给 从 到 为 以 于 之 其 此 该
    你 我 他 她 它 我们 你们 他们 自己 这 那 这个 那个 这些 那些 什么 怎么 如何 为什么
    可以 可能 能够 需要 应该 必须 已经 正在 将要 一个 一些 一种 以及 进行 如果 因为
    所以 但是 不过 并且 同时 对于 通过 相关 比较 非常 很多 没有 不是 就是 还是 只是
    最近 目前 现在 今天 昨天 明天 平时 一般 感觉 觉得 想问 请问 告诉 一下 一直 总是
    有点 情况 时候 多久 哪些 严重 问题 帮我 麻烦 谢谢 你好 您好 能不能 可不可以 是不是
    有没有 我们 你们 他们 自己 这个 那个 这些 那些
    吗 呢 啊 吧 呀 哦 嗯 着 过 得 地 嘛
    """.split()
)

#: 需要过滤的纯符号 token
_PUNCT_RE = re.compile(r"^[\W_]+$", re.UNICODE)
_CJK_RE = re.compile(r"^[\u4e00-\u9fff]+$")
#: 单字虚词：不参与 OOV 连字 bigram，避免"前要""时要"这类跨词噪声
_FUNCTION_CHARS: frozenset[str] = frozenset("的了和与及或是在有为对把被让给从到而还就也都更最很着过吗呢吧啊呀哦嗯")

#: 医学实体词典：保证药物名、并发症名等专业术语被完整保留为一个 token
_MEDICAL_TERMS: tuple[str, ...] = (
    "二甲双胍",
    "阿卡波糖",
    "达格列净",
    "恩格列净",
    "司美格鲁肽",
    "格列美脲",
    "格列齐特",
    "格列奈",
    "胰岛素",
    "低血糖",
    "高血糖",
    "酮症酸中毒",
    "酮症",
    "糖尿病足",
    "妊娠糖尿病",
    "糖化血红蛋白",
    "空腹血糖",
    "餐后血糖",
    "动态血糖",
    "黎明现象",
    "血糖仪",
    "碳水化合物",
    "升糖指数",
    "膳食纤维",
    "抗阻训练",
    "视网膜病变",
    "周围神经病变",
    "糖尿病肾病",
    "高渗状态",
    "15-15 法则",
)


def tokenize(text: str) -> list[str]:
    """把文本切分为检索 token：jieba 词 + 医学实体 + 词内中文 bigram。

    实现细节（直接影响检索质量）：
    * 关闭 HMM 新词发现，避免把"前要""后要"等跨词组合误当成词；
    * 用医学实体词典兜底，保证"二甲双胍""酮症酸中毒"等术语不被切碎；
    * bigram 只在词内部生成，用于增强长医学词的召回；
    * 连续单字（未登录词）合并后再生成 bigram，兼顾覆盖率与抗噪。
    """
    if not text:
        return []
    normalized = text.lower().strip()
    tokens: list[str] = []
    pending_single: list[str] = []

    def flush_single_run() -> None:
        """把连续单字作为未登录词生成 bigram。"""
        if len(pending_single) >= 2:
            for index in range(len(pending_single) - 1):
                tokens.append(pending_single[index] + pending_single[index + 1])
        pending_single.clear()

    for word in jieba.lcut(normalized, cut_all=False, HMM=False):
        word = word.strip()
        if not word or _PUNCT_RE.match(word):
            continue
        if _CJK_RE.match(word) and len(word) == 1:
            if word in _FUNCTION_CHARS or word in _STOPWORDS:
                flush_single_run()
            else:
                pending_single.append(word)
            continue

        flush_single_run()
        if word in _STOPWORDS or len(word) < 2:
            continue
        tokens.append(word)
        # 词内 bigram：既保留长词的区分度，又不产生跨词噪声
        if _CJK_RE.match(word):
            for index in range(len(word) - 1):
                tokens.append(word[index : index + 2])
    flush_single_run()

    # 专业术语整体补入（去重，避免与 jieba 结果重复）
    existing = set(tokens)
    for term in _MEDICAL_TERMS:
        if term in normalized and term not in existing:
            tokens.append(term)
    return tokens


def _hash_token(token: str, dimension: int) -> tuple[int, float]:
    """把 token 稳定映射到 ``[0, dimension)`` 的桶，并给出 ±1 符号。

    使用 blake2b 而非内置 ``hash()``，因为后者受 ``PYTHONHASHSEED`` 影响，
    无法保证跨进程确定性。
    """
    digest = hashlib.blake2b(token.encode("utf-8"), digest_size=8).digest()
    value = int.from_bytes(digest, "big", signed=False)
    bucket = value % dimension
    sign = 1.0 if (value >> 63) & 1 else -1.0
    return bucket, sign


class Embedder(ABC):
    """向量化接口。"""

    name: str
    dimension: int

    @abstractmethod
    def fit(self, corpus: Sequence[str]) -> None:
        """在语料上拟合（统计 IDF 等），可重复调用。"""

    @abstractmethod
    def embed_documents(self, texts: Sequence[str]) -> np.ndarray:
        """批量向量化文档，返回 ``(n, dimension)`` 的 float32 矩阵。"""

    def embed_query(self, text: str) -> np.ndarray:
        """向量化单条查询，返回 ``(dimension,)``。"""
        return self.embed_documents([text])[0]


class HashTfidfEmbedder(Embedder):
    """确定性 TF-IDF + 特征哈希向量器。"""

    name = "hash_tfidf"

    def __init__(self, dimension: int = 512, *, max_features_per_doc: int = 160) -> None:
        if dimension < 8:
            raise ValueError("dimension 至少为 8")
        self.dimension = dimension
        #: 每篇文档参与哈希的最高权重 token 数。控制哈希碰撞噪声：
        #: 512 维下若把整篇 500 字的全部 token 都映射进去，碰撞会淹没真实信号。
        self.max_features_per_doc = max(16, max_features_per_doc)
        self._idf: np.ndarray = np.ones(dimension, dtype=np.float32)

    def fit(self, corpus: Sequence[str]) -> None:
        """统计每个哈希桶的文档频率并计算平滑 IDF。"""
        document_frequency = np.zeros(self.dimension, dtype=np.float32)
        for text in corpus:
            buckets = {_hash_token(token, self.dimension)[0] for token in tokenize(text)}
            if buckets:
                document_frequency[list(buckets)] += 1.0
        total = max(len(corpus), 1)
        # 平滑 IDF，避免未见 token 权重为 0
        self._idf = (np.log((1.0 + total) / (1.0 + document_frequency)) + 1.0).astype(np.float32)

    def embed_documents(self, texts: Sequence[str]) -> np.ndarray:
        """批量向量化；输出已按行做 L2 归一化。"""
        matrix = np.zeros((len(texts), self.dimension), dtype=np.float32)
        for row, text in enumerate(texts):
            counts = Counter(tokenize(text))
            if not counts:
                continue
            # 只保留权重最高的若干 token，降低 512 维哈希碰撞带来的噪声
            weighted = [
                ((1.0 + math.log(count)) * float(self._idf[_hash_token(token, self.dimension)[0]]), token)
                for token, count in counts.items()
            ]
            if len(weighted) > self.max_features_per_doc:
                weighted.sort(key=lambda item: (-item[0], item[1]))
                weighted = weighted[: self.max_features_per_doc]
            for weight, token in weighted:
                bucket, sign = _hash_token(token, self.dimension)
                matrix[row, bucket] += sign * weight
        return _l2_normalize(matrix)

    def embed_query(self, text: str) -> np.ndarray:
        """向量化查询，与文档共享同一套 IDF 与哈希映射。"""
        return self.embed_documents([text])[0]


class OpenAICompatEmbedder(Embedder):
    """通过 OpenAI 兼容的 ``/embeddings`` 接口获取真实向量。"""

    name = "openai_compat"

    def __init__(
        self,
        *,
        base_url: str,
        api_key: str,
        model: str,
        timeout_seconds: float = 15.0,
        batch_size: int = 32,
    ) -> None:
        if not base_url or not api_key or not model:
            raise ValueError("OpenAICompatEmbedder 需要 base_url / api_key / model")
        self.base_url = base_url.rstrip("/")
        self.api_key = api_key
        self.model = model
        self.timeout_seconds = timeout_seconds
        self.batch_size = batch_size
        self.dimension = 0
        self._client: object | None = None

    def _get_client(self) -> object:
        """惰性创建同步 httpx 客户端（构建索引发生在工作线程中）。"""
        if self._client is None:
            import httpx

            self._client = httpx.Client(
                base_url=self.base_url,
                timeout=self.timeout_seconds,
                headers={
                    "Authorization": f"Bearer {self.api_key}",
                    "Content-Type": "application/json",
                },
            )
        return self._client

    def fit(self, corpus: Sequence[str]) -> None:
        """远程向量模型无需拟合，保留接口一致性。"""
        return None

    def embed_documents(self, texts: Sequence[str]) -> np.ndarray:
        """分批请求 Embedding 接口，返回归一化矩阵。"""
        if not texts:
            return np.zeros((0, self.dimension or 1), dtype=np.float32)

        vectors: list[list[float]] = []
        client = self._get_client()
        for start in range(0, len(texts), self.batch_size):
            batch = list(texts[start : start + self.batch_size])
            response = client.post(  # type: ignore[attr-defined]
                "/embeddings",
                json={"model": self.model, "input": batch, "encoding_format": "float"},
            )
            response.raise_for_status()
            payload = response.json()
            data = sorted(payload.get("data", []), key=lambda item: item.get("index", 0))
            if len(data) != len(batch):
                raise RuntimeError(
                    f"Embedding 返回数量不匹配: 期望 {len(batch)}，实际 {len(data)}"
                )
            vectors.extend(item["embedding"] for item in data)

        matrix = np.asarray(vectors, dtype=np.float32)
        self.dimension = int(matrix.shape[1])
        return _l2_normalize(matrix)

    def close(self) -> None:
        """关闭底层连接池。"""
        client = self._client
        if client is not None and hasattr(client, "close"):
            client.close()  # type: ignore[attr-defined]
            self._client = None


def _l2_normalize(matrix: np.ndarray) -> np.ndarray:
    """按行做 L2 归一化，零向量保持为零。"""
    if matrix.size == 0:
        return matrix.astype(np.float32)
    norms = np.linalg.norm(matrix, axis=1, keepdims=True)
    norms = np.where(norms < 1e-12, 1.0, norms)
    return (matrix / norms).astype(np.float32)


def build_embedder(
    *,
    provider: str,
    dimension: int,
    base_url: str,
    api_key: str,
    model: str,
    timeout_seconds: float = 15.0,
) -> Embedder:
    """按配置构造向量器（构造本身不发起网络请求）。"""
    if provider == "openai_compat":
        if not (base_url and api_key and model):
            logger.warning("EMBEDDING_PROVIDER=openai_compat 但配置不完整，回落到 HashTfidfEmbedder")
            return HashTfidfEmbedder(dimension=dimension)
        return OpenAICompatEmbedder(
            base_url=base_url,
            api_key=api_key,
            model=model,
            timeout_seconds=timeout_seconds,
        )
    return HashTfidfEmbedder(dimension=dimension)
