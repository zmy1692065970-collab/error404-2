# 决策展开（03_decisions.md）

本文件记录：今天关键架构/权限决策的背景、备选方案与理由。

## 1. 为什么 RAG 用独立 Python 服务

- 背景：后端是 Spring Boot 3.3/JDK17，团队想让知识问答“先查已审核资料、查不到再用语义检索兜底”，需要 embedding + 向量检索 + LLM 生成。
- 选定：`rag/` 独立 FastAPI（:8011），依赖 langchain-postgres / langchain-ollama / psycopg / uvicorn，内网本机部署，后端 HTTP 调用。
- 备选：① 纯 Java（Spring AI + pgvector JDBC）；② 直接把检索塞进后端定时任务。
- 理由：Python 侧生态成熟、可快速换模型；故障隔离，RAG 挂了后端降级为 NO_EVIDENCE 不崩；团队分工上 RAG 归 C，边界清晰。
- 代价：多一个进程与端口，启动脚本要一起拉起。

## 2. 为什么语义兜底只在规则未命中时触发

- 规则（`ChatResolver`）命中时答案来自已审核标准答案，稳定、可测试；RAG 结果适合“没覆盖到的问题”。
- 若每次都走 RAG，可能出现“已审核答案被相似但过时的资料覆盖”，违背“以审核结果为准”。
- 实现：先规则 → 未命中或主题下无已发布资料 → `SemanticFallback` 调 RAG → 无结果/低分/服务不可用 → `NO_EVIDENCE`。

## 3. 为什么发布要先入索引再切状态

- 需求 ST-K09：发布失败必须回滚，不能出现“状态已发布但检索不到”。
- 实现：`approve()` 单事务内先 `rag.ingest(versionId)`，成功后 `UPDATE` 版本状态与 `published_version_id`，再删除旧版本索引；任一失败抛异常回滚。
- 下架相反：状态先变、索引清理失败只告警（检索侧仍按有效期与状态兜底）。

## 4. 权限模型：从“编辑员/审核员”到“工作人员兼任 + 自审拦截”

- 用户明确口径：工作人员同时是编辑员和审核员，能写能审；唯一约束是**自己编辑/提交的内容要别人审**。
- 实现：
  - 后端 `Actor.staff()` 兼容 `STAFF/EDITOR/REVIEWER/ADMIN`；
  - `approve`/`reject` 比较 `actor` 与 `submitter`（`knowledge_review` 最近一条“提交审核”的 actor）以及 `owner`，命中则 403；
  - `VersionView` 增加 `submitter`，前端据此显示「撤回/等待其他同事审核」或「通过并发布/驳回」。
- 备选：保留双角色，允许 REVIEWER 编辑但不能自审（用户已否定）。

## 5. 为什么运营台和学生端是同一个 Vue 应用

- 演示与课程验收阶段，一个应用 + 一个入口按钮成本最低；运营台用 `AdminKnowledge.vue` 独立布局，靠 `?admin` 状态切换。
- 后续若独立站点，只需把该组件路由拆出。

## 6. 运营台登录为什么先做本地演示账号

- 需求 Q-01/ADR-07 允许演示账户；A 的正式登录/角色系统尚未合并，先给 `staff01/staff02` 让页面可测。
- 接口形态与 A 对齐：`POST /login` 返回 `{username, role, name}`；后续换成真实鉴权只需替换 Controller 实现。

## 7. 学生端证据面板为什么显示“知识库 · 标题 · 版本”

- 需求要求回答可追溯：`citations` 带 `title/version/sourceTitle/validity`；前端底部展示来源条，学生能看到答案依据。
- RAG 返回的 `Evidence` 同样映射到该结构，保证“示例答案”和“语义兜底答案”在 UI 上一致。
