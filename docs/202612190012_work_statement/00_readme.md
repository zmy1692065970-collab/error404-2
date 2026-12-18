# 工作归档 2026-12-19 00:12

归档时间：2026-12-19 00:12 ｜ 快照负责人：Agent（lead） ｜ 项目与分支：error404-2 / main @ 232b1fe ｜ 复核状态：部分待复核

## ① 一句话现状

B 人工咨询回复闭环、D 流式问答、A 一键回归脚本与 CI 已实现、测试通过并推送到 `main`（`232b1fe`），工作区干净；当前停在这里是因为本轮约定范围内的三件事已全部闭环，等待人工在网页端复测体验细节。

## ② 已完成 / 待办

| 事项 | 状态 | 证据（实体文件路径或命令） | 下一步 |
|---|---|---|---|
| B 工单回复闭环（学生提交/查看/补充/关闭/重新开启，客服受理/回复，部门权限隔离） | 【已验证可用】 | `backend/src/main/java/com/campus/desk/tickets/TicketService.java`、`TicketController.java`；`backend/src/test/java/com/campus/desk/tickets/TicketFlowTest.java`；`frontend/src/modules/platform/StaffHome.vue`、`frontend/src/modules/tickets/module.js` | 人工在网页端用 `agent02 / agent123` 走一遍受理-回复-关闭-重开体验 |
| D 流式问答（SSE 推送 token/done/error；rag `/answer/stream`；前端流式优先、失败回退同步） | 【已验证可用】 | `backend/src/main/java/com/campus/desk/chat/QuestionController.java`；`rag/src/rag/main.py`、`rag/src/rag/answer.py`；`frontend/src/modules/chat/ChatPanel.vue`、`AnswerCard.vue` | 人工在网页端观察逐字输出与中途失败处理 |
| A 一键回归脚本（`verify` / `e2e` / `dev.ps1`） | 【已验证可用】 | `scripts/verify.ps1`、`scripts/e2e.ps1`、`scripts/e2e_smoke.py`、`dev.ps1`；实测 `python scripts/e2e_smoke.py` 输出 35/35 通过 | 无 |
| A CI 工作流（后端/前端/RAG 测试 + 无 RAG 依赖的端到端冒烟） | 【AI 生成·待人工复核】 | `.github/workflows/ci.yml`、`.gitignore`（追加 `.local/`）、`README.md` 与 `rag/README.md` 文档更新 | 在 GitHub Actions 页面观察首次运行结果（本机无权限触发/验证远端 CI） |
| 文档同步（SSE 契约、工单接口、验证命令） | 【已验证可用】 | `README.md`、`rag/README.md`、`docs/测试报告-20261218.md` | 无 |

## ③ 硬性规则与项目约定

- 后端 Java 17 / Spring Boot 3.3.5（`backend/pom.xml`），不要升级工具链；Maven 命令为 `mvn test`（本机 `JAVA_HOME=C:\Program Files\Java\jdk-17`、`JAVA_TOOL_OPTIONS=-Dfile.encoding=UTF-8`）。
- 前端 Vue 3 + Vite，锁文件为 pnpm lockfile 9.0；命令 `pnpm install --frozen-lockfile` + `pnpm build`；CI 固定 pnpm 9 / Node 20。
- RAG 侧车 Python 3.12 / uv；测试 `uv run pytest -q`，不依赖真实模型；本地运行需要 Ollama（`qwen2.5:7b-instruct-q4_K_M` + `bge-m3`）和 Docker 容器 `campus-pg`（5433，勿与 5432 的本机 PostgreSQL 14 冲突）。
- 知识审核：编辑与审批分离，自己提交的条目由自己审核必须返回 403（`staff01` 林编辑 / `staff02` 王审核，密码 `staff123`）；人工客服 `agent01`（教务处，不可看后勤单）/ `agent02`（后勤保障处），密码 `agent123`，跨部门返回 403。
- 流式事件契约固定为 `data: {json}`：`{"type":"token","text":...}`、`{"type":"done","answer":{...}}`、`{"type":"error","message":...}`；中途失败不落库半截答案；前端在收到任何 token 之前失败才回退到同步接口。
- 工单状态流转固定：待受理 → 处理中 → 已回复 →（学生）已关闭 →（学生）重新开启回到待受理；详情返回 `{ticket, messages[]}`，`authorKind` 区分学生/客服。
- 一键验证入口：`.\dev.ps1 verify`（或 `.\scripts\verify.ps1 [-Only backend|frontend|rag]`）、`.\dev.ps1 e2e`（或 `.\scripts\e2e.ps1 [-SkipRag] [-KeepServices]`）。

## ④ 决策记录

- **流式优先用 SSE 而非 WebSocket**：实现简单、无状态依赖、与现有同步接口共享同一 `QuestionController`；代价是只能服务端单向推送，不够用再升 WebSocket。
- **前端「先流式、失败回退同步」**：兼顾体验与稳定性；若已收到部分 token 后失败，则报错并移除临时回答而不是拼接两套结果。
- **CI 的端到端冒烟不启动 RAG（`SKIP_RAG=1`）**：避免在 Actions 里装 Docker/Ollama/模型；RAG 逻辑由 pytest 覆盖。RAG 未启用时后端知识发布仍成功（日志「RAG 未启用，跳过发布入库」）。
- **工单回复闭环在现有 `student_ticket` 上扩展**：新增 `ticket_message` 表与 `updated_at` 列、历史部门名迁移，而不是另建工单体系。
- **一键 e2e 脚本自动检测并拉起缺失服务、结束时清理本次启动进程**（`-KeepServices` 可保留），避免污染本机已运行的服务。
- **试过并放弃的路**：最初冒烟脚本按 `text` 字段比较流式拼接与同步答复，结果失败——`Answer` JSON 里 `text` 是学生问题、`answer` 才是答复，已改为比较 `answer`；最初选用「图书馆今天几点开门」当规则题，但它含「几点」被细节守卫判成 `NO_EVIDENCE`，改用「校园卡丢了怎么办？」。

## ⑤ 风险与未验证猜想

以下内容不得被当作既定结论：

- `.github/workflows/ci.yml` 只在本地按配置编写，未在 GitHub Actions 实跑验证（e2e job 的 `mvn package` + `java -jar` 启动方式、`nohup` 后台进程在 runner 上的稳定性待确认）。
- 前端流式问答与工单进展弹窗只通过端到端接口冒烟与前端构建验证，未做浏览器逐项截图复核，交互细节以人工网页测试为准。
- `e2e_smoke.py` 依赖本机演示账户密码（`staff123` / `agent123`）与 H2 种子数据；若后续修改种子账号需同步脚本。
- RAG 语义问答质量与阈值 `RAG_MIN_SCORE=0.55` 依赖 4 条示例语料，换语料需重标定（历史约定，本轮未变）。

## 目录索引

- `01_implementation.md`：本轮 B/D/A 改动明细、接口与前端行为要点（要改代码或排查回归时先看）
- `02_verification.md`：验证命令、结果记录与复跑方式（要复现测试或重跑冒烟时看）
- `03_pitfalls.md`：本轮踩坑与本地环境注意事项（接手前看）
