"""Ollama 封装：嵌入 + 生成 + 健康检查。"""

from __future__ import annotations

import httpx
from langchain_ollama import ChatOllama, OllamaEmbeddings

from .config import SETTINGS


class RagUnavailable(RuntimeError):
    """Ollama 或模型不可用。"""


def embeddings() -> OllamaEmbeddings:
    return OllamaEmbeddings(model=SETTINGS.embed_model, base_url=SETTINGS.ollama_url)


EMBED_BATCH = 16


def embed_documents(texts: list[str]) -> list[list[float]]:
    """分批嵌入：整篇大文档一次塞给 Ollama 会撑爆 runner（/tokenize 连接被拒），按 16 条一批。"""
    if not texts:
        return []
    model = embeddings()
    vectors: list[list[float]] = []
    try:
        for start in range(0, len(texts), EMBED_BATCH):
            vectors.extend(model.embed_documents(texts[start : start + EMBED_BATCH]))
        return vectors
    except Exception as exc:  # noqa: BLE001 - 统一转成不可用
        raise RagUnavailable(f"嵌入失败: {exc}") from exc


def embed_query(text: str) -> list[float]:
    try:
        return embeddings().embed_query(text)
    except Exception as exc:  # noqa: BLE001
        raise RagUnavailable(f"嵌入失败: {exc}") from exc


def chat(model: str | None = None, *, temperature: float = 0.1, num_predict: int = 2048) -> ChatOllama:
    return ChatOllama(
        model=model or SETTINGS.model,
        base_url=SETTINGS.ollama_url,
        temperature=temperature,
        num_ctx=6144,
        num_predict=num_predict,
    )


def ollama_ready() -> tuple[bool, str]:
    try:
        resp = httpx.get(f"{SETTINGS.ollama_url}/api/tags", timeout=2.0)
        resp.raise_for_status()
        names = {m.get("name", "") for m in resp.json().get("models", [])}
        normalized = names | {n[:-7] for n in names if n.endswith(":latest")}
        missing = [m for m in (SETTINGS.model, SETTINGS.embed_model) if m not in normalized]
        if missing:
            return False, "缺少模型: " + ", ".join(missing)
        return True, "ok"
    except Exception as exc:  # noqa: BLE001
        return False, f"Ollama 不可达: {exc}"


def warmup() -> None:
    """启动时预热嵌入与生成模型并常驻内存（keep_alive=-1），避免首轮请求冷加载超时。"""
    embed = httpx.post(
        f"{SETTINGS.ollama_url}/api/embed",
        json={"model": SETTINGS.embed_model, "input": "预热", "keep_alive": -1},
        timeout=120.0,
    )
    embed.raise_for_status()
    chat_ = httpx.post(
        f"{SETTINGS.ollama_url}/api/generate",
        json={
            "model": SETTINGS.model,
            "prompt": "你好",
            "stream": False,
            "keep_alive": -1,
            "options": {"num_predict": 1},
        },
        timeout=120.0,
    )
    chat_.raise_for_status()
