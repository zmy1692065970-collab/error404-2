"""RAG 侧车 HTTP 接口：/health /ingest /delete /search /answer。"""

from __future__ import annotations

import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI, HTTPException

from . import store
from .answer import generate, template_answer
from .config import SETTINGS
from .db import RagDbError, count_chunks, ensure_schema
from .embedding import RagUnavailable, ollama_ready
from .models import (
    AnswerRequest,
    AnswerResponse,
    DeleteRequest,
    DeleteResponse,
    HealthResponse,
    IngestRequest,
    IngestResponse,
    SearchRequest,
    SearchResponse,
)

log = logging.getLogger("rag")


@asynccontextmanager
async def lifespan(_: FastAPI):
    try:
        ensure_schema()
        log.info("向量库就绪，当前切片数=%s", count_chunks())
    except Exception as exc:  # noqa: BLE001 - 启动不阻断，接口会如实报错
        log.warning("向量库初始化失败（服务仍启动）：%s", exc)
    yield


app = FastAPI(title="campus-rag", version="0.1.0", lifespan=lifespan)


def run() -> None:
    """`uv run rag` 入口。"""
    import uvicorn

    uvicorn.run("rag.main:app", host="127.0.0.1", port=8011, log_level="info")


@app.get("/health", response_model=HealthResponse)
def health() -> HealthResponse:
    db_ok = True
    chunks = 0
    detail: dict[str, str] = {}
    try:
        chunks = count_chunks()
    except Exception as exc:  # noqa: BLE001
        db_ok = False
        detail["db"] = str(exc)
    ready, reason = ollama_ready()
    if not ready:
        detail["ollama"] = reason
    return HealthResponse(
        ok=db_ok and ready,
        ollama=ready,
        db=db_ok,
        chunks=chunks,
        model=SETTINGS.model,
        embedder=SETTINGS.embed_model,
        detail=detail or None,
    )


@app.post("/ingest", response_model=IngestResponse)
def ingest(request: IngestRequest) -> IngestResponse:
    try:
        chunks, skipped = store.ingest(request)
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    except (RagUnavailable, RagDbError) as exc:
        raise HTTPException(status_code=503, detail=str(exc)) from exc
    return IngestResponse(versionId=request.versionId, chunks=chunks, skipped=skipped)


@app.post("/delete", response_model=DeleteResponse)
def delete(request: DeleteRequest) -> DeleteResponse:
    try:
        deleted = store.delete(request.versionId)
    except (RagUnavailable, RagDbError) as exc:
        raise HTTPException(status_code=503, detail=str(exc)) from exc
    return DeleteResponse(deleted=deleted)


@app.post("/search", response_model=SearchResponse)
def search(request: SearchRequest) -> SearchResponse:
    try:
        hits = store.search(request)
    except (RagUnavailable, RagDbError) as exc:
        raise HTTPException(status_code=503, detail=str(exc)) from exc
    return SearchResponse(hits=hits)


@app.post("/answer", response_model=AnswerResponse)
def answer(request: AnswerRequest) -> AnswerResponse:
    contexts = [(ctx.title or "", ctx.text) for ctx in request.contexts]
    try:
        result = generate(request.question, contexts)
    except RagUnavailable as exc:
        log.warning("生成失败，转模板降级：%s", exc)
        result = template_answer(request.question, contexts)
    return AnswerResponse(**result)
