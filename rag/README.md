# RAG 侧车（本地模型知识库问答）

把知识条目向量化进 PostgreSQL + pgvector，用**本机 Ollama** 做嵌入和生成，给 `backend` 提供
`/search`、`/answer` 两个能力。Java 端只通过 HTTP 调用，知识权威时效仍在 Java 侧判定（NFR-07 / ADR-10）。

## 依赖

| 组件 | 本机要求 | 说明 |
| --- | --- | --- |
| Python 3.12 + uv | `uv --version` 可用 | `.venv` 由 `uv sync` 创建 |
| Ollama | 已安装并运行在 `127.0.0.1:11434` | 模型 `qwen2.5:7b-instruct-q4_K_M`、`bge-m3` |
| PostgreSQL 16 + pgvector | 容器 `campus-pg`，端口 **5433** | 见下方启动命令 |
| backend | 端口 18081 | 由它调用本服务，前端不直连 |

```powershell
# 向量库（宿主机 5432 被本机 PostgreSQL 14 占用，所以映射到 5433）
docker run -d --name campus-pg -e POSTGRES_PASSWORD=campus -e POSTGRES_USER=campus -e POSTGRES_DB=campus -p 5433:5432 pgvector/pgvector:pg16
```

国内网络拉镜像可用前缀：`docker pull docker.m.daocloud.io/pgvector/pgvector:pg16` 再 `docker tag`。

## 启动

```powershell
cd rag
uv sync                 # 首次
uv run rag              # 等价于 uvicorn rag.main:app --host 127.0.0.1 --port 8011
# 或在仓库根目录：.\dev.ps1 rag
```

自检：`curl http://127.0.0.1:8011/health`，应返回 `{"ok":true,"ollama":true,"db":true,"chunks":N,...}`。

## 接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/health` | `ok` 要求向量库与 Ollama 同时可用；`detail` 给出原因 |
| POST | `/ingest` | 以 `(versionId, chunkNo)` 幂等切片+嵌入；正文未变则整条 `skipped` |
| POST | `/delete` | 按 `versionId` 删切片 |
| POST | `/search` | 语义检索，按余弦相似度过滤 `RAG_MIN_SCORE` |
| POST | `/answer` | 基于给定 contexts 生成带 `[n]` 引用的回答，失败时转模板 |

检索结果字段：`versionId / chunkNo / text / score / category / title / validFrom / validTo`。

## 配置（环境变量，缺省值见 `src/rag/config.py`）

| 变量 | 缺省 | 说明 |
| --- | --- | --- |
| `RAG_DB_URL` | `postgresql://campus:campus@127.0.0.1:5433/campus` | 向量库 |
| `OLLAMA_URL` | `http://127.0.0.1:11434` | 本机 Ollama |
| `RAG_MODEL` | `qwen2.5:7b-instruct-q4_K_M` | 生成模型；8GB 显存吃紧时可换 `qwen2.5:3b-instruct` |
| `RAG_EMBED_MODEL` | `bge-m3` | 嵌入模型（1024 维） |
| `RAG_TOP_K` | `8` | 检索条数上限 |
| `RAG_MIN_SCORE` | `0.55` | 相似度下限，**换语料后要重新标定** |
| `RAG_CHUNK_MAX` / `RAG_CHUNK_OVERLAP` | `500` / `50` | 切片长度与重叠 |

`RAG_MIN_SCORE` 的 0.55 来自本机 4 条示例指南的实测：命中问题 0.59~0.79，无关问题 0.40~0.52。
低于阈值不返回结果，后端会转「换问法 / 人工咨询」的口径，避免引到不相干的条目。

## 数据流

1. backend 启动时 `RagBootstrap` 把知识版本（`knowledge_version`）逐条推给 `/ingest`；
   审核发布后的增量同步是后续阶段（K01~K07）的工作。
2. 学生提问先走 `ChatResolver` 的确定性规则（挂失、在读证明、报修等主题直接命中演示指南）；
   **只有规则没命中主题、或主题下没有已发布资料时**才进入语义兜底 `RagSemanticFallback`：
   调 `/search` 拿候选切片 → 按 `RAG_MIN_SCORE` 过滤 → 调 `/answer` 生成 → 包装成
   `Evidence("知识库 · <条目标题>", "v1.0", "各校区学生", 正文带 [n])`，返回
   `kind=ANSWERED` + `source` + `evidence`（前端展示"查看依据"）。
3. 收费、时限、电话、余额、审批进度这类事实示例知识库不具备，`ChatResolver.asksForDetails`
   直接判 `NO_EVIDENCE`，不交给模型，避免编造。
4. 全链路降级：向量库或 Ollama 不可用 → `/search` 503 / 连接失败 → 语义兜底返回空 →
   `kind=NO_EVIDENCE`（不崩、不编造）；确定性规则的主题不受影响。HTTP 始终 200。

## 表结构

`knowledge_chunk`：`(version_id, chunk_no)` 唯一，`embedding vector(1024)`，HNSW 余弦索引；
另存 `content_hash / content / category / title / valid_from / valid_to` 供检索结果回传。

## 常见问题

- **`/ingest` 返回 422 `body Field required`**：Java 侧 `HttpClient` 默认 HTTP/2 明文升级，uvicorn 不收，
  请求体被丢弃。`HttpRagGateway` 已固定 `Version.HTTP_1_1`。
- **控制台中文乱码**：Windows PowerShell 5.1 对无 charset 的 JSON 按 ISO-8859-1 解码，是显示问题；
  用 `curl.exe -o file` 落盘再查看即可。
- **端口冲突**：本机 5432 是既有 PostgreSQL，向量库固定用 5433。

## 测试

```powershell
cd rag
uv run pytest -q
```

测试不依赖 Docker / Ollama / PG：用假嵌入器和模板回答。
