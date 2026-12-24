#!/usr/bin/env python3
"""把 docs/reference 提取出的学校文件文本批量写入 RAG 向量库。

输入：.local/reference-text.jsonl（由 scripts/extract_reference.ps1 生成，每行 {"path","title","text"}）
目标：RAG 服务 /ingest（默认 http://127.0.0.1:8011），向量库 version_id 形如 ref-<sha1(path)[:16]>。

用法（在仓库根目录，用 rag 虚拟环境的 Python 运行，便于复用 psycopg 清库）：
  rag\\.venv\\Scripts\\python.exe scripts\\ingest_reference.py            # 只导入（已有同指纹的自动跳过）
  rag\\.venv\\Scripts\\python.exe scripts\\ingest_reference.py --purge    # 先清空向量库（含旧测试条目）再导入
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import sys
import threading
import time
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor, as_completed
from pathlib import Path

CATEGORY = "学校规章"
PREFIX = "ref-"


def version_id(path: str) -> str:
    return PREFIX + hashlib.sha1(path.encode("utf-8")).hexdigest()[:16]


def post_json(base: str, path: str, payload: dict, timeout: float) -> tuple[int, dict]:
    request = urllib.request.Request(
        base + path,
        data=json.dumps(payload, ensure_ascii=False).encode("utf-8"),
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            raw = response.read().decode("utf-8")
            return response.status, (json.loads(raw) if raw else {})
    except urllib.error.HTTPError as exc:
        raw = exc.read().decode("utf-8", errors="replace")
        try:
            return exc.code, json.loads(raw)
        except Exception:
            return exc.code, {"error": raw[:300]}
    except Exception as exc:  # noqa: BLE001 - 网络/超时统一回报
        return 0, {"error": str(exc)}


def purge(db_url: str) -> None:
    try:
        import psycopg
    except ImportError as exc:
        raise SystemExit("--purge 需要 psycopg：请用 rag 虚拟环境的 Python 运行本脚本") from exc
    with psycopg.connect(db_url) as conn, conn.cursor() as cur:
        cur.execute("DELETE FROM knowledge_chunk")
        conn.commit()
    print("已清空向量库 knowledge_chunk", flush=True)


def load_rows(path: Path) -> list[dict]:
    rows: list[dict] = []
    with path.open(encoding="utf-8") as handle:
        for line in handle:
            line = line.strip()
            if not line:
                continue
            row = json.loads(line)
            if row.get("text") and row["text"].strip():
                rows.append(row)
    return rows


def main() -> int:
    root = Path(__file__).resolve().parent.parent
    parser = argparse.ArgumentParser(description="批量入库 docs/reference 提取文本")
    parser.add_argument("--rag-url", default=os.getenv("RAG_URL", "http://127.0.0.1:8011"))
    parser.add_argument("--source", default=str(root / ".local" / "reference-text.jsonl"))
    parser.add_argument("--db-url", default=os.getenv("RAG_DB_URL", "postgresql://campus:campus@127.0.0.1:5433/campus"))
    parser.add_argument("--purge", action="store_true", help="先清空向量库（含旧测试条目）再导入")
    parser.add_argument("--workers", type=int, default=2)
    parser.add_argument("--timeout", type=float, default=900)
    parser.add_argument("--limit", type=int, default=0)
    args = parser.parse_args()

    source = Path(args.source)
    if not source.exists():
        raise SystemExit(f"找不到提取结果: {source}（先运行 scripts/extract_reference.ps1）")
    rows = load_rows(source)
    if args.limit:
        rows = rows[: args.limit]
    base = args.rag_url.rstrip("/")

    try:
        with urllib.request.urlopen(base + "/health", timeout=10) as response:
            health = json.loads(response.read().decode("utf-8"))
    except Exception as exc:  # noqa: BLE001
        raise SystemExit(f"RAG 服务不可用: {base} ({exc})")
    if not health.get("ok"):
        raise SystemExit(f"RAG 服务未就绪: {health.get('detail')}")

    if args.purge:
        purge(args.db_url)

    total = len(rows)
    done = 0
    failed: list[tuple[str, int, dict]] = []
    lock = threading.Lock()
    started = time.time()
    log_path = source.parent / "reference-ingest.log"
    print(f"开始导入 {total} 篇 -> {base}（workers={args.workers}，日志 {log_path}）", flush=True)

    def work(row: dict) -> tuple[dict, int, dict]:
        vid = version_id(row["path"])
        payload = {
            "versionId": vid,
            "itemId": vid,
            "title": (row.get("title") or Path(row["path"]).stem)[:200],
            "category": CATEGORY,
            "body": row["text"],
            "source": "docs/reference",
        }
        status, body = post_json(base, "/ingest", payload, args.timeout)
        return row, status, body

    with log_path.open("a", encoding="utf-8") as log, ThreadPoolExecutor(max_workers=max(1, args.workers)) as pool:
        futures = {pool.submit(work, row): row for row in rows}
        for future in as_completed(futures):
            row, status, body = future.result()
            done += 1
            ok = status == 200
            line = (
                f"{time.strftime('%H:%M:%S')} [{done}/{total}] {'OK' if ok else 'FAIL'} {row['path']} "
                f"status={status} chunks={body.get('chunks')} skipped={body.get('skipped')}"
                + ("" if ok else f" error={body.get('error') or body.get('detail')}")
            )
            with lock:
                log.write(line + "\n")
                log.flush()
                if not ok:
                    failed.append((row["path"], status, body))
                if done % 10 == 0 or done == total or not ok:
                    print(f"{line} elapsed={time.time() - started:.0f}s", flush=True)

    print(f"完成 {done}/{total}，失败 {len(failed)}，用时 {time.time() - started:.0f}s", flush=True)
    for path, status, body in failed[:20]:
        print(f"  FAIL {path} status={status} {str(body)[:200]}", flush=True)
    return 0 if not failed else 2


if __name__ == "__main__":
    sys.exit(main())
