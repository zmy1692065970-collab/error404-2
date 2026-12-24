"""向量库读写测试：用确定性假嵌入，PG 不可用时自动跳过。"""

import hashlib
import math

import psycopg
import pytest

from rag import db as rag_db
from rag import store
from rag.config import SETTINGS


def fake_vector(text: str) -> list[float]:
    seed = hashlib.sha256(text.encode("utf-8")).digest()
    raw = [(seed[i % 32] - 128) / 128.0 for i in range(SETTINGS.embed_dim)]
    norm = math.sqrt(sum(v * v for v in raw)) or 1.0
    return [v / norm for v in raw]


@pytest.fixture(scope="module", autouse=True)
def pg_ready():
    try:
        with psycopg.connect(SETTINGS.db_url, connect_timeout=2):
            pass
    except psycopg.Error:
        pytest.skip("PG 不可用，跳过向量库集成测试")
    rag_db.ensure_schema()


@pytest.fixture(autouse=True)
def fake_embedding(monkeypatch):
    monkeypatch.setattr(store, "embed_documents", lambda texts: [fake_vector(t) for t in texts])
    monkeypatch.setattr(store, "embed_query", fake_vector)


def _doc(version_id: str, category: str, body: str, title: str = "测试条目"):
    from rag.models import IngestRequest

    return IngestRequest(versionId=version_id, title=title, category=category, body=body)


def test_ingest_is_idempotent():
    doc = _doc("t-idem-1", "测试", "第一段。\n\n第二段。")
    first, skipped = store.ingest(doc)
    assert first == 2 and skipped is False
    again, skipped_again = store.ingest(doc)
    assert again == 2 and skipped_again is True
    store.delete("t-idem-1")


def test_ingest_rebuilds_when_body_changes():
    store.ingest(_doc("t-change-1", "测试", "旧内容。"))
    chunks, skipped = store.ingest(_doc("t-change-1", "测试", "新内容，多了几句。"))
    assert skipped is False
    assert chunks >= 1
    store.delete("t-change-1")


def test_search_filters_by_category():
    store.ingest(_doc("t-cat-card", "校园卡", "校园卡丢失先挂失。"))
    store.ingest(_doc("t-cat-dorm", "后勤", "宿舍报修先登记。"))
    hits = store.search(store.SearchRequest(query="校园卡丢失先挂失。", category="校园卡", minScore=0.0, topK=5))
    assert hits and all(h.versionId == "t-cat-card" for h in hits)
    store.delete("t-cat-card")
    store.delete("t-cat-dorm")


def test_metadata_update_skips_reembedding(monkeypatch):
    from rag.models import IngestRequest

    store.delete("t-meta-1")
    embedded: list[int] = []
    monkeypatch.setattr(
        store,
        "embed_documents",
        lambda texts: embedded.append(len(texts)) or [fake_vector(t) for t in texts],
    )
    store.ingest(
        IngestRequest(versionId="t-meta-1", title="测试条目", category="测试", body="元数据测试正文。", validFrom="2026-01-01")
    )
    chunks, skipped = store.ingest(
        IngestRequest(
            versionId="t-meta-1",
            title="测试条目",
            category="测试",
            body="元数据测试正文。",
            validFrom="2026-01-01",
            validTo="2026-12-31",
        )
    )
    assert chunks == 1 and skipped is True
    assert embedded == [1]
    hits = store.search(store.SearchRequest(query="元数据测试正文。", category="测试", minScore=0.0, topK=5))
    assert hits and hits[0].validTo.startswith("2026-12-31") and hits[0].validFrom.startswith("2026-01-01")
    store.delete("t-meta-1")


def test_search_filters_out_not_yet_valid_and_expired():
    from rag.models import IngestRequest

    store.delete("t-meta-future")
    store.delete("t-meta-expired")
    store.ingest(
        IngestRequest(
            versionId="t-meta-future",
            title="未来条目",
            category="测试",
            body="未来才生效的条目正文。",
            validFrom="2999-01-01",
        )
    )
    assert not store.search(store.SearchRequest(query="未来才生效的条目正文。", category="测试", minScore=0.0, topK=5))
    store.ingest(
        IngestRequest(
            versionId="t-meta-future",
            title="未来条目",
            category="测试",
            body="未来才生效的条目正文。",
            validFrom="2999-01-01",
            validTo="2999-12-31",
        )
    )
    store.ingest(
        IngestRequest(
            versionId="t-meta-expired",
            title="过期条目",
            category="测试",
            body="已经过期的条目正文。",
            validTo="2000-01-01",
        )
    )
    assert not store.search(store.SearchRequest(query="已经过期的条目正文。", category="测试", minScore=0.0, topK=5))
    store.delete("t-meta-future")
    store.delete("t-meta-expired")
