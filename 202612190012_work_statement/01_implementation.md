# 01 本轮改动明细（B 工单回复闭环 / D 流式问答 / A 工程脚本与 CI）

记录本轮（commit `232b1fe`）实际落了哪些代码、接口与行为，供接手人定位与扩展。

## B 人工咨询回复闭环

后端：
- `backend/src/main/java/com/campus/desk/tickets/TicketService.java`（新增）：受理、回复、学生补充、关闭、重新开启、部门权限校验与状态迁移。
- `backend/src/main/java/com/campus/desk/tickets/TicketController.java`：路由
  - `POST /api/v1/tickets`（提交，需 `department` 与 `consent=true`）
  - `GET /api/v1/tickets`（本人列表）、`GET /api/v1/tickets/{id}`（返回 `{ticket, messages[]}`）
  - `GET /api/v1/tickets/staff`（客服，只返回授权部门）
  - `POST /api/v1/tickets/{id}/messages`（学生补充 / 客服回复）
  - `POST /api/v1/tickets/{id}/accept`（待受理 → 处理中）
  - `POST /api/v1/tickets/{id}/close`、`POST /api/v1/tickets/{id}/reopen`（学生）
- `backend/src/main/resources/schema.sql`：`student_ticket` 增加 `updated_at`，新增 `ticket_message`（索引 `idx_ticket_message_ticket(ticket_id, id)`），并迁移旧部门值（校园卡→校园卡服务中心、教务→教务处、后勤→后勤保障处、学生事务→学生事务中心）。
- `backend/src/test/java/com/campus/desk/tickets/TicketFlowTest.java`（新增）：`fullReplyLifecycle`（提交→受理→回复→补充→关闭→重新开启）与 `permissionsAndValidation`（跨部门 403、学生访问客服列表 403、consent 缺失 400 等）。

前端：
- `frontend/src/modules/platform/StaffHome.vue`：客服工作台查看咨询单、受理、在对话区回复。
- `frontend/src/StudentDesk.vue`、`frontend/src/modules/tickets/module.js`：学生查看进展弹窗、补充说明、关闭与重新开启。

## D 流式问答

后端：
- `backend/src/main/java/com/campus/desk/chat/QuestionController.java`：新增 `POST /api/v1/questions/stream`，请求体同 `POST /api/v1/questions`（`{text, replyTo?}`），响应 `text/event-stream`，每帧 `data: {json}`：
  - `{"type":"token","text":"..."}`（确定性规则答复整段一次；语义兜底由 rag `/answer/stream` 分段）
  - `{"type":"done","answer":{...}}`（与同步接口 Answer 同结构，且已落库）
  - `{"type":"error","message":"回答生成失败，请稍后重试"}`（不落库半截答案）
- `ChatResolver.java`、`SemanticFallback.java`、`knowledge/rag/RagGateway.java`、`HttpRagGateway.java`、`RagSemanticFallback.java`：增加流式路径，生成中途失败回退检索原文/报错的逻辑与测试（`RagSemanticFallbackTest.java`、`ChatResolverTest.java`、`ChatFlowTest.java`）。
- RAG：`rag/src/rag/main.py` 新增 `POST /answer/stream`；`rag/src/rag/answer.py` 流式生成；`rag/tests/test_api.py` 覆盖。

前端：
- `frontend/src/modules/chat/ChatPanel.vue`、`AnswerCard.vue`、`chat/module.js`：在线问答优先走流式；收到任何 token 之前失败则自动回退同步接口；已有部分 token 后失败则报错并移除临时回答。
- `frontend/vite.config.js`：调整开发服务器 watch 忽略项。

## A 一键回归脚本与 CI

- `scripts/e2e_smoke.py`：仅标准库；35 项检查（健康、未登录 401、学生注册、规则问答与历史/反馈、SSE 一致性、知识审核闭环含自审 403、工单全流程与越权校验）；环境变量 `API_BASE/RAG_BASE/WEB_BASE`，`SKIP_RAG=1` 跳过 RAG。
- `scripts/verify.ps1`：`-Only all|backend|frontend|rag`，跑 `mvn test`、`pnpm install --frozen-lockfile` + `pnpm build`、`uv sync` + `uv run pytest -q`。
- `scripts/e2e.ps1`：`-SkipRag`、`-KeepServices`；检测 18081/5174/8011 端口，缺失则自动 `Start-Process` 启动并等健康检查（后端 180s / 前端 90s / RAG 120s），执行冒烟后清理本次启动的进程，日志写入 `.local/e2e/`。
- `dev.ps1`：`ValidateSet` 增加 `verify`、`e2e` 并转发到上述脚本。
- `.github/workflows/ci.yml`：4 个 job——backend（`mvn -B test`，temurin 17）、frontend（pnpm 9 + Node 20，`pnpm install --frozen-lockfile` + `pnpm build`）、rag（`astral-sh/setup-uv@v5`，`uv sync --frozen` + `uv run pytest -q`）、e2e（needs 三者；打包 jar 与 `pnpm dev` 启动，curl 等待，`SKIP_RAG=1` 跑 `python scripts/e2e_smoke.py`）。
- `.gitignore`：追加 `.local/`。
- 文档：`README.md` 增补流式 SSE 契约、工单闭环接口与状态流转、一键回归与 CI 章节；`rag/README.md` 增补 `/answer/stream`；`docs/测试报告-20261218.md` 入库。
