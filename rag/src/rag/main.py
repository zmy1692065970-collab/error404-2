"""RAG 侧车 HTTP 接口：/health /ingest /delete /search /answer /answer/stream /judge。"""

from __future__ import annotations

import asyncio
import json
import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI, HTTPException
from fastapi.responses import StreamingResponse

from . import store
from .answer import (
    generate,
    judge_sufficiency,
    parse_citations,
    stream_generate,
    strip_invalid_citations,
    template_answer,
)
from .config import SETTINGS
from .db import RagDbError, count_chunks, ensure_schema
from .embedding import RagUnavailable, ollama_ready, warmup
from .models import (
    AnswerRequest,
    AnswerResponse,
    DeleteRequest,
    DeleteResponse,
    HealthResponse,
    IngestRequest,
    IngestResponse,
    JudgeResponse,
    SearchRequest,
    SearchResponse,
)

log = logging.getLogger("rag")


@asynccontextmanager
async def lifespan(_: FastAPI):
    warmup_task = None
    try:
        ensure_schema()
        log.info("向量库就绪，当前切片数=%s", count_chunks())
    except Exception as exc:  # noqa: BLE001 - 启动不阻断，接口会如实报错
        log.warning("向量库初始化失败（服务仍启动）：%s", exc)
    warmup_task = asyncio.create_task(asyncio.to_thread(_warmup))
    try:
        yield
    finally:
        if warmup_task is not None:
            warmup_task.cancel()


def _warmup() -> None:
    try:
        warmup()
        log.info("模型预热完成：嵌入与生成模型已常驻")
    except Exception as exc:  # noqa: BLE001 - 预热失败不阻断服务，只记录告警
        log.warning("模型预热失败（首轮请求可能较慢）：%s", exc)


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
        result = generate(request.question, contexts, profile=request.profile)
    except RagUnavailable as exc:
        log.warning("生成失败，转模板降级：%s", exc)
        result = template_answer(request.question, contexts)
    return AnswerResponse(**result)


@app.post("/judge", response_model=JudgeResponse)
def judge(request: AnswerRequest) -> JudgeResponse:
    """生成前的资料审核：资料不足以直接回答时返回 sufficient=false。"""
    contexts = [(ctx.title or "", ctx.text) for ctx in request.contexts]
    try:
        sufficient = judge_sufficiency(request.question, contexts, request.profile)
    except RagUnavailable as exc:
        raise HTTPException(status_code=503, detail=str(exc)) from exc
    return JudgeResponse(sufficient=sufficient)


def _sse(event: dict) -> str:
    return f"data: {json.dumps(event, ensure_ascii=False)}\n\n"


@app.post("/answer/stream")
async def answer_stream(request: AnswerRequest) -> StreamingResponse:
    """SSE 流式回答：data 行为 {"type":"token","text":...} … {"type":"done",...}。"""
    contexts = [(ctx.title or "", ctx.text) for ctx in request.contexts]

    async def events():
        emitted: list[str] = []
        try:
            async for event in stream_generate(request.question, contexts, profile=request.profile):
                if event.get("type") == "token":
                    emitted.append(event.get("text", ""))
                yield _sse(event)
        except Exception as exc:  # noqa: BLE001 - 流中异常统一降级，不能泄漏堆栈
            log.warning("流式生成失败：%s", exc)
            if not emitted:
                fallback = template_answer(request.question, contexts)
                yield _sse({"type": "token", "text": fallback["answer"]})
                yield _sse({"type": "done", **fallback})
            else:
                partial = "".join(emitted).strip()
                cited, dropped = parse_citations(partial, len(contexts))
                if dropped:
                    partial = strip_invalid_citations(partial, len(contexts))
                yield _sse({
                    "type": "done",
                    "answer": partial,
                    "cited": cited,
                    "mode": "rag-partial",
                    "model": SETTINGS.model,
                    "latencyMs": 0,
                })

    return StreamingResponse(
        events(),
        media_type="text/event-stream",
        headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no"},
    )
