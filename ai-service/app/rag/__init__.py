"""RAG 子系统：切块、向量化、混合索引与检索。"""

from app.rag.chunker import Chunk, Document, chunk_document, load_chunks, load_documents
from app.rag.embedder import Embedder, HashTfidfEmbedder, OpenAICompatEmbedder, build_embedder
from app.rag.index import BM25Index, HybridIndex, SearchHit, VectorIndex
from app.rag.retriever import RetrievedChunk, Retriever, make_snippet

__all__ = [
    "BM25Index",
    "Chunk",
    "Document",
    "Embedder",
    "HashTfidfEmbedder",
    "HybridIndex",
    "OpenAICompatEmbedder",
    "RetrievedChunk",
    "Retriever",
    "SearchHit",
    "VectorIndex",
    "build_embedder",
    "chunk_document",
    "load_chunks",
    "load_documents",
    "make_snippet",
]
