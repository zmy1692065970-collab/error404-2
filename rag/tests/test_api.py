"""HTTP 层测试：用 monkeypatch 隔离 Ollama / PG。"""

import pytest
from fastapi.testclient import TestClient

from rag import main
from rag.models import Hit


@pytest.fixture()
def client(monkeypatch):
    monkeypatch.setattr(main.store, "ingest", lambda req: (3, False))
    monkeypatch.setattr(main.store, "delete", lambda vid: 3)
    monkeypatch.setattr(
        main.store,
        "search",
        lambda req: [
            Hit(versionId="v-card-1", chunkNo=0, text="【校园卡｜挂失】\n先挂失再补卡", score=0.82)
        ],
    )
    monkeypatch.setattr(main, "count_chunks", lambda: 4)
    monkeypatch.setattr(main, "ollama_ready", lambda: (True, "ok"))
    return TestClient(main.app)


def test_health(client):
    body = client.get("/health").json()
    assert body["ok"] is True
    assert body["chunks"] == 4


def test_ingest_and_search_roundtrip(client):
    resp = client.post(
        "/ingest",
        json={"versionId": "v-card-1", "title": "校园卡挂失", "category": "校园卡", "body": "先挂失再补卡"},
    )
    assert resp.status_code == 200
    assert resp.json() == {"versionId": "v-card-1", "chunks": 3, "skipped": False}

    hits = client.post("/search", json={"query": "校园卡丢了"}).json()["hits"]
    assert hits[0]["versionId"] == "v-card-1"
    assert hits[0]["score"] == 0.82


def test_empty_body_rejected(client, monkeypatch):
    def boom(req):
        raise ValueError("正文为空，无法切片")

    monkeypatch.setattr(main.store, "ingest", boom)
    resp = client.post("/ingest", json={"versionId": "v-empty", "body": ""})
    assert resp.status_code == 400


def test_answer_falls_back_to_template_when_model_down(client, monkeypatch):
    def unavailable(question, contexts):
        from rag.embedding import RagUnavailable

        raise RagUnavailable("ollama down")

    monkeypatch.setattr(main, "generate", unavailable)
    body = client.post(
        "/answer",
        json={"question": "校园卡丢了怎么办", "contexts": [{"versionId": "v1", "title": "校园卡", "text": "【校园卡】\n先挂失"}]},
    ).json()
    assert body["mode"] == "template"
    assert body["cited"] == [1]
    assert "先挂失" in body["answer"]


def _stream_events(client):
    with client.stream(
        "POST",
        "/answer/stream",
        json={"question": "校园卡丢了怎么办", "contexts": [{"versionId": "v1", "title": "校园卡", "text": "【校园卡】\n先挂失"}]},
    ) as resp:
        assert resp.status_code == 200
        assert resp.headers["content-type"].startswith("text/event-stream")
        payloads = [line[6:] for line in resp.iter_lines() if line.startswith("data: ")]
    import json

    return [json.loads(p) for p in payloads]


def test_answer_stream_emits_tokens_then_done(client, monkeypatch):
    async def fake_stream(question, contexts):
        yield {"type": "token", "text": "先挂失"}
        yield {"type": "token", "text": "再补卡[1]"}
        yield {"type": "done", "answer": "先挂失再补卡[1]", "cited": [1], "mode": "rag", "model": "m", "latencyMs": 10}

    monkeypatch.setattr(main, "stream_generate", fake_stream)
    events = _stream_events(client)
    assert [e["type"] for e in events] == ["token", "token", "done"]
    assert "".join(e["text"] for e in events if e["type"] == "token") == "先挂失再补卡[1]"
    assert events[-1]["answer"] == "先挂失再补卡[1]"
    assert events[-1]["cited"] == [1]


def test_answer_stream_falls_back_to_template_when_model_down(client, monkeypatch):
    async def boom(question, contexts):
        from rag.embedding import RagUnavailable

        raise RagUnavailable("ollama down")
        yield  # pragma: no cover

    monkeypatch.setattr(main, "stream_generate", boom)
    events = _stream_events(client)
    assert [e["type"] for e in events] == ["token", "done"]
    assert events[-1]["mode"] == "template"
    assert "[1]" in events[-1]["answer"]
