"""请求/响应模型。"""

from __future__ import annotations

from typing import Any, Literal

from pydantic import BaseModel, Field


class IngestRequest(BaseModel):
    versionId: str = Field(min_length=1, max_length=64)
    itemId: str | None = None
    title: str = ""
    category: str = ""
    body: str = ""
    applicability: str | None = None
    source: str | None = None
    validFrom: str | None = None
    validTo: str | None = None


class IngestResponse(BaseModel):
    versionId: str
    chunks: int
    skipped: bool = False


class DeleteRequest(BaseModel):
    versionId: str = Field(min_length=1, max_length=64)


class DeleteResponse(BaseModel):
    deleted: int


class SearchRequest(BaseModel):
    query: str = Field(min_length=1, max_length=1000)
    category: str | None = None
    topK: int | None = Field(default=None, ge=1, le=50)
    minScore: float | None = Field(default=None, ge=0.0, le=1.0)


class Hit(BaseModel):
    versionId: str
    chunkNo: int
    text: str
    score: float
    category: str | None = None
    title: str | None = None
    validFrom: str | None = None
    validTo: str | None = None


class SearchResponse(BaseModel):
    hits: list[Hit]


class Context(BaseModel):
    versionId: str
    title: str | None = None
    text: str = Field(min_length=1)


class AnswerRequest(BaseModel):
    question: str = Field(min_length=1, max_length=1000)
    contexts: list[Context] = Field(min_length=1, max_length=16)
    profile: str | None = Field(default=None, max_length=600)


class JudgeResponse(BaseModel):
    sufficient: bool


class AnswerResponse(BaseModel):
    answer: str
    cited: list[int]
    mode: Literal["rag", "template"] = "rag"
    model: str
    latencyMs: int


class HealthResponse(BaseModel):
    ok: bool
    ollama: bool
    db: bool
    chunks: int
    model: str
    embedder: str
    detail: dict[str, Any] | None = None
