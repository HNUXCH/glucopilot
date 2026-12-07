"""Markdown 知识文档切块器。

切块策略
--------
1. 以 ``##`` / ``###`` 标题为语义边界，逐段累积；
2. 单块正文控制在 ``[min_chars, max_chars]``（默认 300~500 字），
   过短的小节与相邻小节合并，过长的节按句子边界二次切分；
3. 每块保留完整 ``heading_path``（文档标题 → 一级节 → 二级节），
   并作为前缀写入 ``text``，保证向量化时带有上下文语义；
4. ``body`` 保留纯正文，用于前端展示与摘要抽取。
"""

from __future__ import annotations

import hashlib
import logging
import re
from dataclasses import dataclass, field
from pathlib import Path

logger = logging.getLogger("app.rag.chunker")

#: 一级文档标题
_H1_RE = re.compile(r"^#\s+(.+?)\s*$")
#: 二级 / 三级标题
_H2_RE = re.compile(r"^##\s+(.+?)\s*$")
_H3_RE = re.compile(r"^###\s+(.+?)\s*$")
#: 元信息行（``> 文档编号：kb-001 ｜ 分类：饮食营养 ｜ 更新日期：...``）
_META_CATEGORY_RE = re.compile(r"分类\s*[:：]\s*([^\s|｜，,]+)")
_META_LINE_RE = re.compile(r"^>\s*(文档编号|分类|更新日期|文档ID)")
#: 句子边界（中英文句号、问号、叹号、分号、换行）
_SENTENCE_RE = re.compile(r"(?<=[。！？；;!?\n])")
#: 文档 ID 形如 ``kb-001``
_DOC_ID_RE = re.compile(r"^(kb-\d{3})")


@dataclass(frozen=True, slots=True)
class Document:
    """一篇知识库文档的解析结果。"""

    doc_id: str
    title: str
    category: str
    source_path: str
    markdown: str
    sections: tuple["_Section", ...] = field(default_factory=tuple)


@dataclass(frozen=True, slots=True)
class _Section:
    """文档内的一个标题小节。"""

    heading_path: tuple[str, ...]
    body: str


@dataclass(frozen=True, slots=True)
class Chunk:
    """切块结果，是检索的最小单元。"""

    chunk_id: str
    doc_id: str
    doc_title: str
    category: str
    heading_path: tuple[str, ...]
    text: str
    body: str

    @property
    def heading_text(self) -> str:
        """把 heading_path 渲染为 ``A > B > C``。"""
        return " > ".join(self.heading_path)


def load_documents(knowledge_dir: Path) -> list[Document]:
    """读取目录下全部 ``*.md`` 文档并解析为 :class:`Document`。

    Args:
        knowledge_dir: 知识库目录。

    Returns:
        按文件名排序的文档列表；目录不存在时返回空列表。
    """
    if not knowledge_dir.exists():
        logger.warning("知识库目录不存在: %s", knowledge_dir)
        return []

    documents: list[Document] = []
    for path in sorted(knowledge_dir.glob("*.md")):
        try:
            raw = path.read_text(encoding="utf-8-sig")
        except OSError as exc:  # pragma: no cover - 文件系统异常
            logger.warning("读取知识文档失败 %s: %s", path.name, exc)
            continue
        document = parse_document(raw, path)
        if document.sections:
            documents.append(document)
        else:
            logger.warning("知识文档没有可用正文，已跳过: %s", path.name)
    return documents


def parse_document(markdown: str, source_path: Path | str) -> Document:
    """解析单篇 Markdown，提取标题、分类与标题层级小节。"""
    path = Path(source_path)
    lines = markdown.replace("\r\n", "\n").split("\n")

    title = path.stem
    category = "综合"
    sections: list[_Section] = []
    current_h2: str | None = None
    current_h3: str | None = None
    buffer: list[str] = []

    def flush() -> None:
        """把当前缓冲区固化为一个小节。"""
        nonlocal buffer
        body = "\n".join(buffer).strip()
        buffer = []
        if not body:
            return
        heading_path: list[str] = [title]
        if current_h2:
            heading_path.append(current_h2)
        if current_h3:
            heading_path.append(current_h3)
        sections.append(_Section(heading_path=tuple(heading_path), body=body))

    for line in lines:
        stripped = line.strip()

        h1_match = _H1_RE.match(stripped)
        if h1_match and title == path.stem:
            title = h1_match.group(1).strip()
            continue

        meta_match = _META_CATEGORY_RE.search(stripped)
        if meta_match and stripped.startswith(">"):
            category = meta_match.group(1).strip()
            continue
        if _META_LINE_RE.match(stripped):
            continue

        h2_match = _H2_RE.match(stripped)
        if h2_match:
            flush()
            current_h2 = h2_match.group(1).strip()
            current_h3 = None
            continue

        h3_match = _H3_RE.match(stripped)
        if h3_match:
            flush()
            current_h3 = h3_match.group(1).strip()
            continue

        buffer.append(line.rstrip())
    flush()

    # 过滤空小节并重建 heading_path 中的标题
    cleaned: list[_Section] = []
    for section in sections:
        path_parts = list(section.heading_path)
        path_parts[0] = title
        cleaned.append(_Section(heading_path=tuple(path_parts), body=section.body))

    doc_id_match = _DOC_ID_RE.match(path.stem)
    doc_id = doc_id_match.group(1) if doc_id_match else f"doc-{path.stem[:8]}"
    return Document(
        doc_id=doc_id,
        title=title,
        category=category,
        source_path=str(path),
        markdown=markdown,
        sections=tuple(cleaned),
    )


def chunk_document(
    document: Document,
    *,
    min_chars: int = 300,
    max_chars: int = 500,
) -> list[Chunk]:
    """把一篇文档切分为 300~500 字的块。

    实现方式：
    1. 把每个小节转成"标题标签 + 正文"的文本块，保证 ``###`` 小标题
       （如"早餐示例""注射部位"）不会在去标题后丢失；
    2. 顺序累积文本块，达到 ``max_chars`` 或下一块放不下时才切分，
       因此大多数块能落在 300~500 字；
    3. 允许多个小节共享一个块，块头保留首个 ``##`` 的 heading_path，
       其余小节以"小节名：正文"的形式出现在正文中，语义不丢失；
    4. 文档末尾的碎片块在不超过上限时并入上一块。

    Args:
        document: 已解析的文档。
        min_chars: 单块正文最小字数，用于尾部碎片合并。
        max_chars: 单块正文最大字数。

    Returns:
        切块列表，顺序与文档顺序一致。
    """
    if max_chars <= min_chars:
        raise ValueError("max_chars 必须大于 min_chars")

    blocks: list[tuple[tuple[str, ...], str]] = []
    for section in document.sections:
        heading_path = section.heading_path[:2]
        if len(section.heading_path) >= 3:
            label = section.heading_path[2]
            body = f"{label}：{section.body}"
        elif len(section.heading_path) >= 2:
            body = section.body
        else:
            body = section.body
        blocks.append((heading_path, body))

    packed: list[tuple[tuple[str, ...], str]] = []
    buffer: list[str] = []
    buffer_path: tuple[str, ...] | None = None
    buffer_len = 0

    def flush() -> None:
        """把当前缓冲区固化为一个块。"""
        nonlocal buffer, buffer_path, buffer_len
        body = "\n".join(buffer).strip()
        if body and buffer_path is not None:
            packed.append((buffer_path, body))
        buffer, buffer_path, buffer_len = [], None, 0

    for heading_path, body in blocks:
        # 跨 ## 时若当前块已达最小长度则切分，避免不同大节内容互相污染标题
        if buffer and heading_path != buffer_path and buffer_len >= min_chars:
            flush()
        for piece in split_text(body, max_chars):
            if buffer and buffer_len + len(piece) > max_chars:
                flush()
            if not buffer:
                buffer_path = heading_path
            buffer.append(piece)
            buffer_len += len(piece)
            if buffer_len >= max_chars:
                flush()
    flush()

    # 尾部碎片并入上一块（保留上一块的 heading_path，正文标签不受影响）
    if len(packed) >= 2:
        last_path, last_body = packed[-1]
        previous_path, previous_body = packed[-2]
        if len(last_body) < min_chars and len(previous_body) + len(last_body) <= max_chars:
            packed[-2] = (previous_path, f"{previous_body}\n{last_body}")
            packed.pop()

    chunks: list[Chunk] = []
    for sequence, (heading_path, body) in enumerate(packed, start=1):
        digest = hashlib.blake2b(
            f"{document.doc_id}:{sequence}:{body[:64]}".encode("utf-8"), digest_size=4
        ).hexdigest()
        chunks.append(
            Chunk(
                chunk_id=f"{document.doc_id}-c{sequence:03d}-{digest}",
                doc_id=document.doc_id,
                doc_title=document.title,
                category=document.category,
                heading_path=heading_path,
                text=f"{' > '.join(heading_path)}\n{body}",
                body=body,
            )
        )
    return chunks


def split_text(text: str, max_chars: int) -> list[str]:
    """按段落 → 句子边界把长文本切成不超过 ``max_chars`` 的片段。"""
    text = text.strip()
    if not text:
        return []
    if len(text) <= max_chars:
        return [text]

    pieces: list[str] = []
    current: list[str] = []
    current_len = 0

    def push(segment: str) -> None:
        """向当前片段追加句子，超长则先行落盘。"""
        nonlocal current, current_len
        segment = segment.strip()
        if not segment:
            return
        if current_len + len(segment) > max_chars and current:
            pieces.append("\n".join(current).strip())
            current, current_len = [], 0
        # 单句仍然超长：按标点/硬边界兜底切分
        while len(segment) > max_chars:
            cut = _find_cut(segment, max_chars)
            pieces.append(segment[:cut].strip())
            segment = segment[cut:].strip()
        if segment:
            current.append(segment)
            current_len += len(segment)

    for paragraph in text.split("\n"):
        if not paragraph.strip():
            continue
        for sentence in _SENTENCE_RE.split(paragraph):
            push(sentence)
    if current:
        pieces.append("\n".join(current).strip())
    return [piece for piece in pieces if piece]


def _find_cut(text: str, max_chars: int) -> int:
    """在 ``max_chars`` 附近寻找一个人类可读的切分点。"""
    window = text[:max_chars]
    for delimiter in ("。", "；", "！", "？", "，", "、", " "):
        index = window.rfind(delimiter)
        if index >= max_chars // 2:
            return index + 1
    return max_chars


def load_chunks(
    knowledge_dir: Path,
    *,
    min_chars: int = 300,
    max_chars: int = 500,
) -> tuple[list[Document], list[Chunk]]:
    """一站式加载文档并切块。"""
    documents = load_documents(knowledge_dir)
    chunks: list[Chunk] = []
    for document in documents:
        chunks.extend(chunk_document(document, min_chars=min_chars, max_chars=max_chars))
    return documents, chunks
