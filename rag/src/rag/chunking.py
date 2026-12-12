"""中文切片：段落优先，过长按句切开，片间保留重叠。"""

from __future__ import annotations

import re

from .config import SETTINGS

_PARAGRAPH = re.compile(r"\r?\n\s*\r?\n")
_SENTENCE = re.compile(r"(?<=[。！？；!?;])")


def _paragraphs(body: str) -> list[str]:
    parts = [p.strip() for p in _PARAGRAPH.split(body)]
    return [p for p in parts if p]


def _pack(sentences: list[str], max_chars: int, overlap: int) -> list[str]:
    chunks: list[str] = []
    current = ""
    for sentence in sentences:
        if not sentence:
            continue
        if current and len(current) + len(sentence) > max_chars:
            chunks.append(current)
            tail = current[-overlap:] if overlap > 0 else ""
            current = tail + sentence
        else:
            current += sentence
        while len(current) > max_chars * 2:
            chunks.append(current[:max_chars])
            current = current[max_chars - overlap:] if overlap > 0 else current[max_chars:]
    if current.strip():
        chunks.append(current)
    return [c.strip() for c in chunks if c.strip()]


def split_body(body: str, max_chars: int | None = None, overlap: int | None = None) -> list[str]:
    """把正文切成不超过 max_chars 的片段（不含前缀）。"""
    max_chars = max_chars or SETTINGS.chunk_max
    overlap = SETTINGS.chunk_overlap if overlap is None else overlap
    body = (body or "").strip()
    if not body:
        return []
    chunks: list[str] = []
    for paragraph in _paragraphs(body):
        if len(paragraph) <= max_chars:
            chunks.append(paragraph)
            continue
        sentences = [s for s in _SENTENCE.split(paragraph) if s.strip()]
        chunks.extend(_pack(sentences, max_chars, overlap))
    return chunks


def decorate(chunk: str, category: str, title: str) -> str:
    """给切片注入检索前缀，让嵌入和裸读都带上下文。"""
    head = "｜".join(x for x in (category.strip(), title.strip()) if x)
    return f"【{head}】\n{chunk}" if head else chunk
