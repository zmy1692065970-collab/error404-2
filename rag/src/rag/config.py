"""运行配置：全部来自环境变量，缺省值对齐本机开发环境。"""

import os


def _int(name: str, default: int) -> int:
    return int(os.getenv(name, str(default)))


def _float(name: str, default: float) -> float:
    return float(os.getenv(name, str(default)))


class Settings:
    db_url: str = os.getenv("RAG_DB_URL", "postgresql://campus:campus@127.0.0.1:5433/campus")
    ollama_url: str = os.getenv("OLLAMA_URL", "http://127.0.0.1:11434")
    model: str = os.getenv("RAG_MODEL", "qwen2.5:7b-instruct-q4_K_M")
    embed_model: str = os.getenv("RAG_EMBED_MODEL", "bge-m3")
    top_k: int = _int("RAG_TOP_K", 8)
    # 0.55 是实测取值：本机 4 条示例指南里，命中问题的余弦相似度为 0.59~0.79，
    # 无关问题落在 0.40~0.52；低于阈值就不返回检索结果，由 answer 侧转模板/示例、
    # 再交后端降级，避免"资料不足却引用一条不相干知识"。语料变大后需要重新标定。
    min_score: float = _float("RAG_MIN_SCORE", 0.55)
    chunk_max: int = _int("RAG_CHUNK_MAX", 500)
    chunk_overlap: int = _int("RAG_CHUNK_OVERLAP", 50)
    embed_dim: int = _int("RAG_EMBED_DIM", 1024)
    # 单篇资料入库的正文截断上限：学校规章整篇入库时远超 2 万字，缺省放宽到 200 万字。
    max_body_chars: int = _int("RAG_MAX_BODY", 2000000)


SETTINGS = Settings()
