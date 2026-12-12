# 工作归档：知识模块（C）审核发布流水线 + RAG 语义兜底

归档时间 2026-12-12 21:15 / 快照负责人 lead（DSH 会话）/ 项目 error404-2 · main / 复核状态：AI 未复核，事实以文件与命令为准

## ① 一句话现状

知识模块从“4 条硬编码示例”做到“可审核发布的知识库 + 本地 RAG 语义兜底 + 工作人员运营台”，服务已在本机全部跑通（前端 5174 / 后端 18081 / RAG 8011 / pgvector 5433），**只剩推送到 GitHub 与细节收尾**。

## ② 已完成 / 待办

| 事项 | 状态 | 证据 | 下一步 |
|---|---|---|---|
| Docker Desktop 修复（daemon.json BOM 导致引擎起不来） | 【已验证可用】 | `docker ps` 正常；`campus-pg` 运行中 | 无 |
| pgvector 容器 campus-pg（5433，库/账号 campus/campus/campus） | 【已验证可用】 | `docker inspect campus-pg`；`docker exec campus-pg psql -U campus -d campus -tAc "select count(*) from knowledge_chunk"` = 8 | 生产换 MySQL/PG 时重定点位 |
| Ollama 本地模型 | 【已验证可用】 | `curl http://127.0.0.1:11434/api/tags`：bge-m3:latest 1.08GB、qwen2.5:7b-instruct-q4_K_M 4.36GB | 无 |
| RAG 检索服务 rag/（FastAPI :8011） | 【已验证可用】 | `GET :8011/health` = `{"ok":true,"ollama":true,"db":true,"chunks":8,"model":"qwen2.5:7b-instruct-q4_K_M","embedder":"bge-m3"}` | 加 CI 或启动脚本 |
| 后端 RAG 接入（语义兜底 + 证据引用 + 降级） | 【已验证可用】 | `backend/src/main/java/com/campus/desk/knowledge/rag/*`；`mvn test` 全绿 | 无 |
| 知识条目审核发布流水线 K01~K07 | 【已验证可用】 | `backend/src/main/java/com/campus/desk/knowledge/admin/KnowledgeAdminService.java`；`KnowledgePipelineTest` 5 用例 | 与 A 的登录/审计接入后替换来源 |
| 知识运营台页面（运营台 UI） | 【已验证可用】 | `frontend/src/modules/knowledge/AdminKnowledge.vue`；浏览器实测截图见 01_todo.md | 移动端适配 |
| 运营台登录（staff01/staff02，兼容角色扩展） | 【已验证可用】 | `KnowledgeAdminController.ADMIN_ACCOUNTS`；`POST /api/v1/admin/knowledge/login` 返回 `{"role":"STAFF"}` | A 的登录上线后删演示账号 |
| 权限口径修正：工作人员兼任编写+审核，自审 403 | 【已验证可用】 | 自审接口实测 403，他人审核 200；`mvn test` 23 通过；commit 4c4f0b7 | 无 |
| 学生端登录与证据问答（队友 2bcaf23 基线） | 【已验证可用】 | `studemo1/pass1234` 登录；问答返回 `来源 知识库 · 标题 · 版本 v1.0` | 继续与 B/D 合并 |
| 依赖安装与前端构建 | 【已验证可用】 | `pnpm install --frozen-lockfile` 998ms 完成（esbuild 构建脚本被 pnpm 忽略，vite 仍可运行） | 无 |
| 推送到 GitHub | 【已验证可用】 | 加速器生效后推送成功：`d6beffe..c198b73 main -> main`，`git log origin/main -3` = c198b73 / 4c4f0b7 / a1924f0 | 无 |
| 生产部署/演示环境固化 | 【未开始】 | — | 写启动脚本，固定账号与种子数据 |

## ③ 硬性规则与项目约定

- 端口固定：前端 5174、后端 18081、RAG 8011、pgvector 5433（本机 5432 是另一套 PostgreSQL 14，禁止占用）。
- 演示账号：学生 `studemo1/pass1234`；工作人员 `staff01/staff123`（林编辑）、`staff02/staff123`（王审核）。密码仅演示，不得用于生产。
- 知识库 DDL 与种子：`backend/src/main/resources/schema.sql`（knowledge_item / knowledge_version / knowledge_review / student_account 等）；H2 为**文件库**（`spring.datasource.url=jdbc:h2:file:./data/campus-desk`），重启数据不丢，仅会话在内存、重启后需重新登录。
- 索引同步：发布先入 RAG 再改状态，入库失败整体回滚（ST-K09）；下架/到期清理索引失败只告警不阻断（检索侧有有效期兜底）。
- 权限：工作人员兼任编写与审核；**提交人/编写人不能审核自己的条目**（approve/reject 均校验）。
- RAG 边界：只答事实类指引；收费、时限、电话、余额、审批进度等细节一律 `NO_EVIDENCE`，不交给模型臆造。
- 文件编码：所有写入用 UTF-8 无 BOM（`[System.IO.File]::WriteAllText(..., New-Object System.Text.UTF8Encoding($false))`）。
- Git：`C:\Program Files\Git\cmd\git.exe`（不在 PATH），仓库本地已配 openssl + 自签 CA bundle；提交身份 `error404-2 <error404-2@example.com>`。

## ④ 决策记录

- **向量库**：选 Docker `pgvector/pgvector:pg16` 容器（5433），而不是给本机 PG 14 编译 pgvector → 不动用户现有数据库，回滚只需删容器。
- **RAG 服务形态**：独立 Python FastAPI（rag/），而不是纯 Java 实现 → 复用 langchain-postgres / langchain-ollama，开发快；后端通过 HTTP 调用，失败可降级。
- **语义兜底触发点**：只在 `ChatResolver` 规则未命中或主题下无已发布资料时触发 → 避免“已审核标准答案”被检索结果覆盖。
- **发布入库顺序**：先 `POST /ingest` 再做状态切换，同一事务内；失败整体回滚 → 保证“已发布必有索引”。
- **运营台入口**：在学生端同一 Vue 应用里用“进入知识运营台”按钮进入，而不是独立站点 → 演示成本低；后续可拆。
- **权限模型**：放弃“编辑员/审核员”角色二分，改为“工作人员兼任 + 自审拦截” → 符合用户明确要求，也贴近真实运营岗位。
- **试过并放弃**：
  - 直接改 `~/.docker/daemon.json` 加镜像源 → 被 BOM 破坏导致 Docker 起不来，已改成无 BOM 写入并加校园网镜像。
  - 沙箱里用 curl/node 直连 GitHub → TLS/SChannel 均失败，最终只有 `git.exe + openssl + 自签 CA` 能用。
  - 用本机 PG 14 装 pgvector → 版本与编译链风险高，放弃。

## ⑤ 风险与未验证猜想

以下内容不得当作既定结论：

- 首答延迟约 8 秒（本地 7B 模型 + 首次加载），并发能力未压测；上线前需评估。
- 相似度阈值 0.55 只在当前 8 条示例语料上标定过，换语料/换嵌入模型必须重新标定。
- H2 文件库的 `./data` 是相对**启动目录**的：从别处启动会“看起来数据丢了”（实际写到另一个 `data/`）；同一文件库只允许一个进程打开，后端没停就再起会报锁错误。
- 推送是否成功取决于当前加速器稳定性（今天多次 `Failed to connect to github.com:443`），以 `git log origin/main` 为准。
- 与 A/B/D 的接口契约尚未正式冻结：检索返回结构、审计事件、引用字段仍需对齐。
- `知识运营台` 页面在窄屏/移动端未适配。

## 目录索引

- `01_todo.md` —— 剩余待办、验收步骤、今天的实测截图与命令；接手先看这个。
- `02_pitfalls.md` —— 今天踩过的坑（Docker BOM、GitHub 连接、H2 文件库与会话、UTF-8 输出），复现与规避。
- `03_decisions.md` —— 架构与权限决策的展开版（含备选方案对比）。
- [`../本地复现教程.md`](../本地复现教程.md) —— 从零跑通的完整教程（环境版本、向量库/Ollama/RAG/前后端启动、账号、验收清单、常见问题）。
