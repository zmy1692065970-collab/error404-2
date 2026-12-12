"""PostgreSQL / pgvector 访问层：短连接足够支撑本项目并发。"""

from __future__ import annotations

from collections.abc import Iterator
from contextlib import contextmanager

import psycopg
from psycopg.rows import dict_row

from .config import SETTINGS

SCHEMA = """
CREATE TABLE IF NOT EXISTS knowledge_chunk (
    id BIGSERIAL PRIMARY KEY,
    version_id TEXT NOT NULL,
    chunk_no INT NOT NULL,
    content TEXT NOT NULL,
    content_hash TEXT NOT NULL,
    category TEXT,
    title TEXT,
    valid_from TIMESTAMPTZ,
    valid_to TIMESTAMPTZ,
    embedding vector(1024) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (version_id, chunk_no)
);
CREATE INDEX IF NOT EXISTS knowledge_chunk_embedding_idx
    ON knowledge_chunk USING hnsw (embedding vector_cosine_ops);
CREATE INDEX IF NOT EXISTS knowledge_chunk_category_idx ON knowledge_chunk (category);
"""


class RagDbError(RuntimeError):
    """数据库不可用或查询失败。"""


@contextmanager
def connection() -> Iterator[psycopg.Connection]:
    try:
        conn = psycopg.connect(SETTINGS.db_url, connect_timeout=3, autocommit=False)
    except psycopg.Error as exc:  # pragma: no cover - 环境相关
        raise RagDbError(f"无法连接向量库: {exc}") from exc
    try:
        yield conn
        conn.commit()
    except Exception:
        conn.rollback()
        raise
    finally:
        conn.close()


def ensure_schema() -> None:
    with connection() as conn, conn.cursor() as cur:
        for statement in filter(None, (s.strip() for s in SCHEMA.split(";"))):
            if statement.startswith("--"):
                continue
            cur.execute(statement)


def vector_literal(values: list[float]) -> str:
    return "[" + ",".join(f"{v:.8f}" for v in values) + "]"


def query_dicts(sql: str, params: tuple = ()) -> list[dict]:
    with connection() as conn, conn.cursor(row_factory=dict_row) as cur:
        cur.execute(sql, params)
        return list(cur.fetchall())


def execute(sql: str, params: tuple = ()) -> int:
    with connection() as conn, conn.cursor() as cur:
        cur.execute(sql, params)
        return cur.rowcount


def count_chunks() -> int:
    rows = query_dicts("SELECT count(*) AS n FROM knowledge_chunk")
    return int(rows[0]["n"]) if rows else 0
