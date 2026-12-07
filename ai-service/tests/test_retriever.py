"""RAG 子系统测试：切块、向量化、混合检索与知识库质量。"""

from __future__ import annotations

from pathlib import Path

import numpy as np
import pytest

from app.config import SERVICE_ROOT, Settings
from app.rag.chunker import chunk_document, load_documents, parse_document
from app.rag.embedder import HashTfidfEmbedder, build_embedder, tokenize
from app.rag.retriever import Retriever


@pytest.fixture(scope="module")
def retriever() -> Retriever:
    """构建一次检索器，模块内复用。"""
    settings = Settings()
    return Retriever.build(settings)


def test_knowledge_base_is_complete() -> None:
    """知识库应包含 8~12 篇文档，且每篇达到字数与结构要求。"""
    documents = load_documents(SERVICE_ROOT / "app" / "knowledge")
    assert 8 <= len(documents) <= 12
    for document in documents:
        assert document.doc_id.startswith("kb-")
        assert document.category
        assert len(document.markdown) >= 800, f"{document.doc_id} 篇幅过短"
        assert "## " in document.markdown, f"{document.doc_id} 缺少二级标题"
        assert "参考：" in document.markdown, f"{document.doc_id} 缺少参考出处"


def test_retriever_index_size(retriever: Retriever) -> None:
    """索引规模与文档清单应一致。"""
    assert retriever.document_count == 12
    assert retriever.chunk_count >= 30
    stats = retriever.document_stats()
    assert len(stats) == 12
    assert sum(int(item["chunks"]) for item in stats) == retriever.chunk_count


def test_chunk_size_and_heading_path() -> None:
    """切块正文应基本落在 300~500 字，并带完整 heading_path。"""
    document = parse_document(
        "# 测试文档\n\n> 文档编号：kb-999 ｜ 分类：测试\n\n"
        "## 第一节\n\n" + "血糖管理需要长期坚持。" * 40 + "\n\n"
        "### 小节\n\n" + "饮食和运动同样重要。" * 40,
        Path("kb-999-test.md"),
    )
    chunks = chunk_document(document, min_chars=300, max_chars=500)
    assert chunks
    for chunk in chunks:
        assert len(chunk.body) >= 100
        assert chunk.heading_path[0] == "测试文档"
        assert chunk.text.startswith("测试文档")
        assert chunk.chunk_id.startswith("kb-999-c")


def test_chunking_is_deterministic() -> None:
    """同一文档两次切块结果必须完全一致。"""
    path = SERVICE_ROOT / "app" / "knowledge" / "kb-004-hypoglycemia.md"
    document = parse_document(path.read_text(encoding="utf-8"), path)
    first = chunk_document(document)
    second = chunk_document(document)
    assert [chunk.chunk_id for chunk in first] == [chunk.chunk_id for chunk in second]
    assert [chunk.text for chunk in first] == [chunk.text for chunk in second]


def test_hash_embedder_is_deterministic_and_normalized() -> None:
    """哈希向量器必须确定性输出且 L2 归一化。"""
    embedder = HashTfidfEmbedder(dimension=512)
    corpus = ["低血糖的处理方法", "运动处方与餐后血糖", "胰岛素注射部位轮换"]
    embedder.fit(corpus)
    first = embedder.embed_query("低血糖头晕出冷汗")
    second = embedder.embed_query("低血糖头晕出冷汗")
    assert np.allclose(first, second)
    assert abs(float(np.linalg.norm(first)) - 1.0) < 1e-5
    assert first.shape == (512,)


def test_tokenizer_keeps_chinese_words_and_bigrams() -> None:
    """分词结果应同时包含 jieba 词与中文 bigram。"""
    tokens = tokenize("酮症酸中毒需要立即就医")
    assert "酮症酸中毒" in tokens or "酮症" in tokens
    assert "酮症" in tokens
    assert any(len(token) == 2 for token in tokens)


def test_embedder_falls_back_to_hash_without_key() -> None:
    """缺少 Key 时 openai_compat 必须回落到本地哈希向量器。"""
    embedder = build_embedder(
        provider="openai_compat",
        dimension=256,
        base_url="",
        api_key="",
        model="text-embedding-3-small",
    )
    assert embedder.name == "hash_tfidf"
    assert embedder.dimension == 256


def test_search_low_glucose_document(retriever: Retriever) -> None:
    """低血糖急救问题应命中 kb-004。"""
    hits = retriever.search("低血糖头晕出冷汗怎么办", top_k=5)
    assert hits
    assert hits[0].doc_id == "kb-004"
    assert hits[0].score > 0
    assert ("出冷汗" in hits[0].snippet) or ("心慌" in hits[0].snippet)


def test_search_insulin_injection_document(retriever: Retriever) -> None:
    """胰岛素针头问题应命中 kb-007。"""
    hits = retriever.search("胰岛素针头可以重复使用吗", top_k=5)
    assert hits
    assert hits[0].doc_id == "kb-007"


def test_search_results_are_sorted_and_deduplicated(retriever: Retriever) -> None:
    """检索结果按分数降序，且按文档去重。"""
    hits = retriever.search("血糖监测 运动 饮食 低血糖", top_k=5)
    assert len(hits) == len({hit.doc_id for hit in hits})
    scores = [hit.score for hit in hits]
    assert scores == sorted(scores, reverse=True)
    assert all(0.0 < score <= 1.0 for score in scores)


def test_search_empty_query_returns_empty(retriever: Retriever) -> None:
    """空查询不返回结果，也不抛异常。"""
    assert retriever.search("   ") == []
    assert retriever.search_as_dicts("", top_k=3) == []


def test_document_stats_shape(retriever: Retriever) -> None:
    """文档统计字段应满足 /v1/kb/docs 契约。"""
    stats = retriever.document_stats()
    assert {"doc_id", "title", "category", "chunks"} <= set(stats[0])
    assert stats[0]["doc_id"] == "kb-001"
