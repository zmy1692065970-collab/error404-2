"""向量库读写：入库幂等（整版内容指纹）、按相似度召回。"""

from __future__ import annotations

import hashlib
from datetime import datetime, timezone

from .chunking import decorate, split_body
from .config import SETTINGS
from .db import RagDbError, count_chunks, execute, query_dicts, vector_literal
from .embedding import embed_documents, embed_query
from .models import Hit, IngestRequest, SearchRequest


def _fingerprint(req: IngestRequest, chunks: list[str]) -> str:
    payload = "\x1f".join(
        [req.versionId, req.title, req.category, req.body, req.validFrom or "", req.validTo or "", str(SETTINGS.chunk_max), *chunks]
    )
    return hashlib.sha256(payload.encode("utf-8")).hexdigest()


def _ts(value: str | None) -> datetime | None:
    if not value:
        return None
    text = value.strip().replace("Z", "+00:00")
    parsed = datetime.fromisoformat(text)
    if parsed.tzinfo is None:
        parsed = parsed.replace(tzinfo=timezone.utc)
    return parsed


def ingest(req: IngestRequest) -> tuple[int, bool]:
    body = (req.body or "").strip()
    if len(body) > SETTINGS.max_body_chars:
        body = body[: SETTINGS.max_body_chars]
    req = req.model_copy(update={"body": body})
    raw_chunks = split_body(body)
    if not raw_chunks:
        raise ValueError("正文为空，无法切片")
    chunks = [decorate(c, req.category, req.title) for c in raw_chunks]

    existing = query_dicts(
        "SELECT content_hash, chunk_no FROM knowledge_chunk WHERE version_id=%s ORDER BY chunk_no",
        (req.versionId,),
    )
    fingerprint = _fingerprint(req, chunks)
    if existing and all(row["content_hash"] == fingerprint for row in existing) and len(existing) == len(chunks):
        return len(existing), True

    vectors = embed_documents(chunks)
    if len(vectors) != len(chunks):
        raise RagDbError("嵌入数量与切片数量不一致")

    from .db import connection

    with connection() as conn, conn.cursor() as cur:
        cur.execute("DELETE FROM knowledge_chunk WHERE version_id=%s", (req.versionId,))
        for index, (chunk, vector) in enumerate(zip(chunks, vectors, strict=True)):
            cur.execute(
                """
                INSERT INTO knowledge_chunk(version_id, chunk_no, content, content_hash, category, title,
                                            valid_from, valid_to, embedding)
                VALUES (%s,%s,%s,%s,%s,%s,%s,%s,%s::vector)
                """,
                (
                    req.versionId,
                    index,
                    chunk,
                    fingerprint,
                    req.category or None,
                    req.title or None,
                    _ts(req.validFrom),
                    _ts(req.validTo),
                    vector_literal(vector),
                ),
            )
    return len(chunks), False


def delete(version_id: str) -> int:
    return execute("DELETE FROM knowledge_chunk WHERE version_id=%s", (version_id,))


def search(req: SearchRequest) -> list[Hit]:
    vector = vector_literal(embed_query(req.query))
    top_k = req.topK or SETTINGS.top_k
    min_score = SETTINGS.min_score if req.minScore is None else req.minScore

    sql = (
        "SELECT version_id, chunk_no, content, category, title, valid_from, valid_to, "
        "1 - (embedding <=> %s::vector) AS score FROM knowledge_chunk"
    )
    # 有效期兜底：即使后台的到期下架任务还没跑，过期条目也不出现在检索结果里
    filters = ["(valid_to IS NULL OR valid_to >= CURRENT_DATE)"]
    params: list = [vector]
    if req.category:
        filters.append("category = %s")
        params.append(req.category)
    sql += " WHERE " + " AND ".join(filters)
    sql += " ORDER BY embedding <=> %s::vector LIMIT %s"
    params.extend([vector, top_k])

    rows = query_dicts(sql, tuple(params))
    hits: list[Hit] = []
    for row in rows:
        score = float(row["score"])
        if score < min_score:
            continue
        hits.append(
            Hit(
                versionId=row["version_id"],
                chunkNo=int(row["chunk_no"]),
                text=row["content"],
                score=round(score, 4),
                category=row["category"],
                title=row["title"],
                validFrom=row["valid_from"].isoformat() if row["valid_from"] else None,
                validTo=row["valid_to"].isoformat() if row["valid_to"] else None,
            )
        )
    return hits


def stats() -> dict:
    return {"chunks": count_chunks()}
