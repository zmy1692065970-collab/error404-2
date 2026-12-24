# 校园事务问答智能客服系统

学生端提供“服务首页、在线问答、问答记录、人工咨询”一站式工作台：首页汇总常用服务、最近动态与快捷提问，问答页支持来源可追溯的答复、复制和反馈说明，记录页支持关键词搜索与状态筛选，咨询页支持按状态筛选、查看处理进度、补充消息与确认关闭。Vue 3 通过 Vite 访问 Spring Boot，问答与咨询记录写入 H2；学生使用独立的本地账号注册、登录和退出，问答、反馈及咨询单按账号隔离。

## 功能说明文档

- [`docs/功能说明-知识运营与智能问答.md`](docs/功能说明-知识运营与智能问答.md)：知识运营台（列表、查看详情、导入、审核发布、有效期、参考文档）、学生端在线问答（回答类型、资料不足判断、来源全文查看、卡片内多轮追问、会话级记忆、个人资料）、人工客服把咨询单 AI 整理为知识初稿并提交审核入库的完整说明、接口与数据表速查。

近期新增能力概览：

- **知识运营台「查看详情」**：每个条目（含草稿、待审核、已发布、已下架及 REF 导入文档）可打开详情弹窗，查看完整元数据与可滚动正文。
- **卡片内多轮追问**：追问留在同一张回答卡片，30 分钟无新消息自动结束，可手动「对话结束」；历史按根卡片 + turns 展示。
- **会话级记忆与学生个人资料**：记忆只作用于当前对话，不跨对话继承；学生可在「个人资料」编辑姓名、学号、性别、年级、专业、学院、学历等，AI 可直接访问用于理解提问，但不作为回答事实来源。
- **回答不截断与来源可点击**：来源卡片/来源条可打开参考资料全文弹窗。
- **人工客服沉淀知识**：客服在已回复的咨询单上点击「AI 整理」生成初稿，修改后「申请入知识库」进入待审核，由知识维护工作人员审核通过后发布生效。

## 本地运行

准备 JDK 17、Maven 3.9+、Node.js 20+ 和 pnpm 9。在仓库根目录打开两个 PowerShell 终端，分别执行以下命令。

> 知识运营台与 RAG 语义检索还需要 Docker（pgvector，端口 5433）和 Ollama 两个本地模型，完整步骤、账号与验收清单见 [`docs/本地复现教程.md`](docs/本地复现教程.md)。


```powershell
.\dev.ps1 backend
```

```powershell
.\dev.ps1 frontend
```

浏览器打开 `http://127.0.0.1:5174`，先看到首页（顶部导航、右上角「登录」）；点击「登录」进入浅色登录页，可用学生/工作人员页签与演示账号一键填入。学生登录后进入服务首页，可点击「校园卡丢了怎么办？」快捷提问，查看带来源、版本和适用范围的答复，再打开「问答记录」搜索刚才的问题或补充反馈；未解决的校园事务可在「人工咨询」提交并跟进。后端监听 18081，两个终端分别按 Ctrl+C 停止。H2 数据保存在 backend/data/。后端重启后重新登录即可查看已有记录。首次运行需要联网下载依赖。

在 macOS 或 Linux 上，可在 `backend/` 执行 `mvn spring-boot:run`，在 `frontend/` 依次执行 `pnpm install --frozen-lockfile` 和 `pnpm dev`。

## 客服助手与服务分析

用演示客服 agent01 进入「咨询单」，选中工单后点击「AI 辅助」。可先看摘要和资料，受理后可插入建议或润色已有草稿。发送前核对资料版本、适用范围和办理条件。助手不会自动发送消息，也不改变工单状态。

- 本地离线模式会摘录学生诉求、最近补充和办理状态，按关键词匹配当前有效且已发布的知识。资料不匹配时请人工核实。
- 模型模式通过本机 127.0.0.1 的 11434 端口调用 Ollama。按 [本地复现教程](docs/本地复现教程.md) 准备本地模型，默认使用 qwen2.5:7b-instruct-q4_K_M。可在启动后端前设置环境变量 RAG_MODEL 指定已安装的本地模型。输入包含问题、工单状态、最近六条学生或客服消息、推荐资料和需要润色的草稿，不含内部备注。
- 启动 [RAG 服务](rag/README.md) 后可使用语义检索。服务不可用时保留关键词匹配。模型回复要求能关联到有效资料；引用不代表模型内容已经人工核实。
- 「服务分析」按本地提交日期、当前承接部门筛选。首次响应按第一条客服消息计算，受理和转交不计回复。平均解决用时仅统计已关闭工单。满意度为四星或五星评价数除以已评价总数。点击部门或状态可查看对应工单。

## 四人分工建议

后端根包为 `backend/src/main/java/com/campus/desk/`，前端模块位于 `frontend/src/modules/`。每人负责同名目录中的页面、服务和相应测试。

| 成员 | 模块 | 第一项工作 | 给队友的接口 |
| --- | --- | --- | --- |
| A | platform 平台与权限 | 建立本地登录和身份检查，区分学生、客服和知识维护角色 | 向各模块提供当前用户、角色与授权部门 |
| B | chat 学生问答 | 从一条已发布的示例资料生成带来源和版本的回答 | 从 C 获取证据，无依据时展示 D 的咨询入口 |
| C | knowledge 知识审核 | 建立草稿、提交审核、由另一账户批准发布的流程 | 向 B 返回有效版本、来源、正文及适用范围 |
| D | tickets 人工咨询 | 实现学生确认共享后提交、所属部门受理、学生确认关闭 | 接收学生确认的摘要和目标部门 |

四个模块共用一个后端进程。每个模块维护自己的数据写入，跨模块通过服务方法交换数据。第一轮可先约定身份、证据、工单提交的数据结构，再各自在模块分支实现，用一次联调串起“有效资料回答”和“无依据转人工”两个场景。

## 账号与权限（成员 A：platform）

登录与角色由 `backend/src/main/java/com/campus/desk/platform/` 统一提供，所有接口使用同一份 HttpSession 会话：

- 学生：`POST /api/v1/auth/register | login`，`GET /api/v1/auth/me`，`POST /api/v1/auth/logout`；
- 工作人员（人工客服 / 知识维护 / 系统管理员）：`POST /api/v1/auth/staff/login`，同一 `/api/v1/auth/me` 与 `/logout`；
- `GET /api/v1/auth/me` 返回 `{kind, id, username, name, role, departments}`；`kind` 为 `STUDENT` 或 `STAFF`，`role` 为 `STUDENT / AGENT / STAFF / ADMIN`；
- 知识运营台 `/api/v1/admin/knowledge/**` 只允许知识维护工作人员（`STAFF`），不再使用 `X-Admin-User / X-Admin-Role` 模拟请求头；
- 客服按授权部门处理咨询单：后端调用 `PlatformSession.requireDepartment(session, 部门)`（授权部门写在 `staff_account.departments`）；
- 系统管理员登录后进入「系统管理」控制台，含「运行概览」「审计事件」「账号与权限」：概览展示账号启用率、角色分布、客服部门覆盖、近 7 日审计趋势、近 30 天高频动作、最近失败/拒绝事件与只读平台数据；点击告警可跳到对应审计筛选。相关接口仅管理员可用：
  - `GET /api/v1/platform/overview`（只读聚合，不返回口令、会话或业务正文）
  - `GET /api/v1/platform/staff`、`POST /api/v1/platform/staff`、`PUT /api/v1/platform/staff/{id}`、`GET /api/v1/platform/staff/meta`
  - `GET /api/v1/platform/audit-events?result=&actor=&limit=`、`POST /api/v1/platform/audit-events/cleanup`
  - 「审计事件」按结果/主体筛选并以卡片展示，可将当前筛选结果导出为带 BOM 的 CSV（单元格做 CSV 转义与公式注入防护）；「账号与权限」支持搜索筛选、新建/编辑、角色切换、客服部门授权、启停与重置密码。
  - 角色/部门变更在该账号下一次请求立即生效，停用后现有会话立即失效；
- 统一身份认证（SSO）适配位：`POST /api/v1/auth/sso/login {ticket}`；配置 `CAMPUS_SSO_VERIFY_URL`（或 `campus.sso.verify-url`）后向学校校验服务提交票据；未配置/不可用时返回 503，不默认放行；工作人员角色与部门始终以本系统 `staff_account` 为准（真实学校接口仍待核实 AS-01）；
- 审计保留清理：默认保留 180 天（候选，`campus.audit.retention-days`），每天 03:30 清理并写 `AUDIT_RETENTION_CLEANED` 审计，管理员也可在控制台手动触发；
- 审计：关键操作写入 `audit_event`（成功与业务同事务，登录失败 / 越权拒绝独立事务）；
- 错误响应统一为 `{timestamp, status, code, error, message, requestId, retryable}`，响应头带 `X-Request-Id`。

演示账号（仅本地演示，口令不用于生产；工作人员账号种子在 `backend/src/main/resources/data.sql`）：

| 账号 | 口令 | 角色 | 说明 |
| --- | --- | --- | --- |
| `studemo1` | `pass1234` | 学生 | 启动时不存在才创建，也可在登录页自注册 |
| `staff01` | `staff123` | 知识维护 | 一个账号覆盖编写与审核；仍不能审核自己编写或提交的条目 |
| `agent01` | `staff123` | 人工客服 | 授权部门：教务处 / 学生事务中心 / 后勤保障处 / 校园卡服务中心 |
| `admin01` | `staff123` | 系统管理员 | 可查审计；不自动获得知识审核 / 咨询处理权限 |

每个角色只保留一个演示账号。`staff01` 自审仍会被后端拒绝；如需演示跨人审核，可由 `admin01` 在「系统管理 → 账号与权限」临时新建另一位知识维护工作人员。`agent01` 覆盖四个部门，若管理员另建限定部门的客服账号，仍按账号授权部门隔离可见工单。后端启动时会幂等清理旧版拆分的演示账号（`staff02`、`agent02`~`agent04`）。

## B 模块联调与演示

1. 在在线问答输入“你好，请问我的饭卡不见了，该怎么办呀？”。回答卡片展示答复时间、示例来源、版本和适用范围。
2. 选择“校园卡去哪里补办？”，再点“东校区”。点“西校区”可以更正条件。打开问答记录可查看各次回答所引用的版本和范围。
3. 对有依据的回答选择“有帮助”“信息不全”或“内容有误”。同一学生对同一回答保留最后一次选择。
4. 输入“补校园卡具体收费多少？”或“帮我查一下我的余额”，检查相应提示。点“转人工咨询”后可编辑摘要、选择部门并确认共享。只有提交表单才会创建咨询单。

C 侧对接点为 knowledge/PublishedGuides.java 与 knowledge/SemanticFallback.java。B 传入事务标识和答复时刻，C 提供该时刻已审核发布且学生可见的有效资料，含标题、版本、适用范围及正文。规则主题支持 CARD_LOSS、CARD_DESK、ENROLLMENT、REPAIR、STUDENT_ID 五类事务；旧的内置示例条目已移除，知识条目由知识运营台维护（或从 Word / Markdown 导入），规则未命中或主题下没有已发布资料时走 RAG 语义兜底（需 RAG 侧车与本地 Ollama 模型）。B 在选定范围内生成答复并保存引用快照。不同适用资料同时命中或读取失败会给出人工咨询入口。

POST /api/v1/questions 接收 text，可选 replyTo 指向本人需要澄清或更正的问答记录。响应保留 text、answer、source，并提供 id、kind、evidence、answeredAt、contextQuestion、feedback、feedbackDetail。GET /api/v1/questions 按时间从新到旧返回本人的回答快照。POST /api/v1/questions/{id}/feedback 接收 value（HELPFUL、INCOMPLETE、INCORRECT）以及可选的 detail（学生填写的具体补充说明），成功返回 204。

## 接口与验证

学生端通过 /api/v1/auth/register 和 /api/v1/auth/login 注册或登录，通过 /api/v1/auth/me 恢复会话，使用 /api/v1/auth/logout 退出。/api/v1/questions 与 /api/v1/tickets 均支持 POST 提交和 GET 查询本人账号的记录。人工咨询提交前需选择部门并确认共享；人工客服通过 `GET /api/v1/tickets/staff` 查看自己授权部门内的咨询单。课程演示包含四类校园事务的示例指南及常见问法，其他问题可转人工。人工咨询的幂等提交、受理/回复、学生追问/确认关闭、重新开启与撤销已经实现，知识审核发布与流式问答也已接入；学校统一身份认证与正式校方资料仍需接入。环境检查接口为 `GET /api/v1/health`。数据库查询成功时返回 HTTP 200 和 `{"database":"UP"}`，查询失败时返回 HTTP 503 和 `{"database":"DOWN"}`。

### 知识条目导入（Word / Markdown）

- 知识运营台「新建条目 / 编辑」弹窗支持「从 Word / Markdown 导入」：`.docx`、`.doc`（旧版 Word 经 Apache POI HWPF 解析）与 `.md`，文件不超过 2MB；导入后自动填入标题和正文（`.md` 取首个标题，其余取文件名），正文上限 20000 字，可继续修改后保存草稿、提交审核。
- 列表中每个条目底部都有「查看详情」，弹窗展示编号、标题、状态、分类、版本、适用范围、来源、有效期、编辑人、提交人、更新时间和完整正文（长文内部滚动）。
- 人工客服在咨询单侧栏「知识入库 → AI 整理」生成初稿（模型不可用时降级为模板整理），修改后「申请入知识库」进入待审核；审核通过后立即发布并同步 RAG。详见[功能说明文档](docs/功能说明-知识运营与智能问答.md)。
- 后端接口 `POST /api/v1/admin/knowledge/import`（multipart 字段 `file`，需知识维护工作人员会话）返回 `{title, body, charCount}`，失败返回 400（不支持的类型/解析失败）/ 413（超过 2MB）/ 422。
- `docs/reference/` 下的 1213 篇学校参考文档（`.doc/.docx`，约 130MB）已随仓库提交。后端启动时 `ReferenceKnowledgeSeeder` 会自动把打包好的提取文本 `backend/src/main/resources/reference/reference-knowledge.jsonl.gz` 导入知识库（版本号 `ref-<路径哈希>`、分类「学校规章」、适用范围「全校师生」、有效期 2026-01-01 起长期有效、初始状态已发布），在「系统管理 → 知识运营」里可分页查看/搜索并调整有效期；向量库按内容指纹跳过已有切片、只同步元数据，因此重复启动不会重新嵌入。需要重建提取文本时可运行 `scripts/extract_reference.ps1`（Word COM）再用 `scripts/ingest_reference.py --purge` 重建向量；Word COM 打不开的 5 篇当时已通过后端导入接口提取。
- 有效期兜底：检索侧（RAG `store.search`）同时过滤 `valid_from <= 当前日期` 与 `valid_to >= 当前日期`；知识运营台调整有效期后已发布条目立即同步检索元数据，失效日期早于今天会自动下架。
- 入库后可运行 `rag\.venv\Scripts\python.exe -X utf8 scripts\recall_reference.py` 评估召回：35 条有金标准答案的学校事务问题 + 7 条语料未收录问题（检测生产阈值 0.55 下的误召回），输出 Hit@1、Recall@3/5/8、MRR@8 与逐题明细，`--json` 可导出 JSON。实测 1213 篇语料：Hit@1 82.9%、Recall@8 100%、MRR@8 0.887。

### 流式问答（D）

`POST /api/v1/questions/stream` 与 `POST /api/v1/questions` 接收相同的 `{text, replyTo?}` 请求体，响应为 `text/event-stream`（SSE），事件均为 `data: {json}` 帧：

- `{"type":"token","text":"..."}`：逐段推送答复文本（确定性规则答复整段推送一次；语义兜底由 RAG 侧车 `/answer/stream` 逐段推送）；
- `{"type":"done","answer":{...}}`：完整回答并已落库，字段与同步接口的 `Answer` 一致；
- `{"type":"error","message":"回答生成失败，请稍后重试"}`：生成中途失败，不落库半截答案。

前端在线问答优先走流式；若流式在收到任何 token 之前失败，会自动回退到普通问答接口，已有部分 token 时则报错并移除临时回答。需要登录，未登录 401，入参非法 400。

### 人工咨询闭环（B 联动 D）

- 学生：`POST /api/v1/tickets` 提交（需选择部门并 `consent=true`，可选 `requestId`，最长 64 字符）；`GET /api/v1/tickets` 查看自己的咨询单，`GET /api/v1/tickets/{id}` 查看详情与对话；`POST /api/v1/tickets/{id}/messages` 补充说明；仅在客服已回复后可用 `POST /api/v1/tickets/{id}/close` 确认关闭；`POST /api/v1/tickets/{id}/reopen` 重新开启已关闭的咨询单；`POST /api/v1/tickets/{id}/withdraw` 撤销尚未关闭的咨询单。前端会有意保存同一份草稿的请求标识：网络重试返回原咨询单，内容改变后自动生成新标识。
- 客服（`AGENT`，只能处理授权部门）：`GET /api/v1/tickets/staff` 查看授权部门咨询单，`POST /api/v1/tickets/{id}/accept` 受理（待受理 → 处理中），`POST /api/v1/tickets/{id}/messages` 回复（已回复），非本部门 403；受理前不能直接回复，并发重复受理返回当前详情而不会重复写审计。工作台顶部各「授权部门」标签及「待受理 / 全部咨询单」统计卡片均可点击筛选：部门与待受理状态可组合，再次点击标签或点「全部咨询单 / 清除筛选」即可恢复全部授权咨询单；筛选只影响当前列表，不会放宽后端部门权限。
- 状态流转：`待受理 → 处理中 → 已回复 →（学生确认）已关闭`；已关闭可重新开启回到待受理；`待受理 / 处理中 / 已回复` 可由学生撤销为 `已撤销`。学生补充会让已回复回到处理中；已关闭和已撤销均拒绝继续写入消息、受理、回复或重开；重复关闭、重复撤销和重复受理是幂等的。详情接口返回 `{ticket, messages[]}`，`messages[].authorKind` 区分学生与客服。
- 并发与幂等：后端以 `(student, requestId)` 唯一索引和条件状态更新保证不重复建单、不覆盖并发关闭/撤销，并在事务中同时写业务记录与 `audit_event`；同一标识重放相同内容返回原单，复用标识提交不同内容返回 409。

## 一键回归与 CI

在仓库根目录：

- `.\dev.ps1 verify`（或 `.\scripts\verify.ps1`，可加 `-Only backend|frontend|rag`）：后端 `mvn test`、前端 `pnpm install --frozen-lockfile` + `pnpm build`、RAG `uv sync` + `uv run pytest -q`；
- `.\dev.ps1 e2e`（或 `.\scripts\e2e.ps1 [-SkipRag] [-KeepServices]`）：自动拉起未运行的后端(18081)/前端(5174)/RAG(8011，可选)，运行 `scripts/e2e_smoke.py`，结束后停止本次启动的进程；
- 直接运行冒烟脚本：`python scripts/e2e_smoke.py`（仅标准库；`API_BASE / RAG_BASE / WEB_BASE` 可覆盖地址，`SKIP_RAG=1` 跳过 RAG 检查；RAG 未启动时自动跳过）。

`scripts/e2e_smoke.py` 覆盖：服务健康、未登录拦截、学生注册/登录、确定性规则问答（“校园卡丢了怎么办？”）、历史与反馈、流式 SSE token/done 一致性、知识运营闭环（建草稿→提交→自审 403→撤回）、咨询单闭环（幂等提交与冲突→部门越权→受理→回复→学生补充→等待回复门禁→客服再次回复→确认关闭→重开→撤销→撤销后写入拦截）与入参校验。当前后端 66 个 JUnit 用例通过，前端构建成功；本机实测冒烟 42/42 通过（RAG 未启动，语义相关项未纳入此轮）。

GitHub Actions 工作流 `.github/workflows/ci.yml` 在每次 push/PR 时执行：后端测试、前端构建、RAG 测试，以及真实前后端 + `SKIP_RAG=1` 的端到端冒烟（不依赖 Docker/Ollama）。

后端在 `backend/` 执行 `mvn test`。前端在 `frontend/` 执行 `pnpm install --frozen-lockfile` 后执行 `pnpm build`。

登录页照片来自 Unsplash（photo-1498243691581-b145c3f54a5a），随前端资源本地加载。
