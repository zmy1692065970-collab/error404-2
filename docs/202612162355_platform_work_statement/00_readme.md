# 工作归档：平台与权限（成员 A）统一登录 / 角色 / 会话 / 审计

归档时间 2026-12-16 23:55 / 项目 error404-2 · main / 依据：四人工分工 A「建立本地登录和身份检查，区分学生、客服和知识维护角色；向各模块提供当前用户、角色与授权部门」

## ① 一句话现状

成员 A 的登录、会话、角色与部门范围已接入团队现有工程（Spring Boot + JDBC + H2 + HttpSession），知识运营台从 `X-Admin-User / X-Admin-Role` 模拟请求头切换到统一会话身份；全局审计表与写入入口已建立，知识模块关键操作与越权拒绝都留痕。后端 `mvn test` **30 个用例全部通过**，前端 `vite build` 成功，统一登录页（学生 / 工作人员）与知识运营台登录已同步接入。

## ② 已完成

| 事项 | 状态 | 证据（文件 / 行为） | 下一步 |
|---|---|---|---|
| 学生 / 工作人员统一登录会话 | 已完成 | `platform/PlatformSession.java`、`StudentAccountController.java`、`StaffAuthController.java`；`/api/v1/auth/register|login|me|logout`、`POST /api/v1/auth/staff/login` | 真实 SSO 接入时替换 `StaffAuthController` / `StudentAccountController` 的凭据校验 |
| 角色区分：学生 / 人工客服 / 知识维护 / 系统管理员 | 已完成 | `platform/PlatformRole.java`、`PlatformIdentity.java`；`/api/v1/auth/me` 返回 `{kind,id,username,name,role,departments}` | 角色管理（授权 API / 页面）属后续增强 |
| 客服按部门授权 | 已完成（供 D 调用） | `staff_account.departments`、`PlatformSession.requireDepartment(session, 部门)`；种子 `agent01` 教务、`agent02` 后勤 | 成员 D 在受理 / 答复接口调用；agent 工作台目前在 `StaffHome.vue` 展示授权部门 |
| 知识维护（兼任编写 + 审核，自审拦截） | 已完成 | `PlatformSession.requireKnowledgeStaff`；`KnowledgeAdminController` 会话取操作人；自审拦截保留并写 `KNOWLEDGE_REVIEW` 拒绝审计 | 无 |
| 知识运营台去掉模拟头 | 已完成 | `KnowledgeAdminController` 删除 `ADMIN_ACCOUNTS` 与 `/login`；前端 `knowledge/module.js`、`AdminKnowledge.vue` 改用统一登录 | 无 |
| 全局审计表 + 写入入口 | 已完成 | `schema.sql` 的 `audit_event`；`platform/AuditService.java`（成功同事务 / 登录失败与拒绝独立事务）；`GET /api/v1/platform/audit-events`（仅管理员） | 审计保留 / 清理（S4）未做 |
| 统一错误响应 | 已完成 | `platform/PlatformErrorAdvice.java`：`{timestamp,status,code,error,message,requestId,retryable}`，数据库完整性冲突映射 409 | 无 |
| 请求标识 | 已完成 | `platform/PlatformRequestFilter.java`：`X-Request-Id` 透传 / 生成，写入响应头、错误体与审计 `request_id` | 无 |
| 登录页更好看 + 工作人员入口 | 已完成 | `frontend/src/modules/platform/LoginPage.vue`（学生 / 工作人员页签、演示账号快速填入）、`StaffHome.vue` | 可按需再做视觉走查 |
| 首页 + 登录入口 | 已完成（2026-12-17 补充） | `frontend/src/modules/platform/HomePage.vue`：顶部导航、右上角「登录」按钮，主视觉区（办理范围九宫格 + 示例回答卡片）、平台特性条、服务能力三卡片、四步流程；`App.vue` 未登录先显示首页，点登录才进入登录页；`#/login` 可直接打开登录页 | 无 |
| 登录后页面统一浅色配色 | 已完成（2026-12-17 补充） | `src/style.css`（学生服务台侧栏/工作区/卡片/按钮/话题列表改为白底浅蓝、蓝色主按钮，橙色仅作“常见问题”强调线）；`chat/AnswerCard.vue`（引用块与反馈按钮）；`knowledge/AdminKnowledge.vue`（运营台登录、筛选、条目卡、审核记录表、弹层）；`platform/StaffHome.vue`（浅色）；顺带修复 `StudentDesk.vue` 中 `v-show` 加在碎片根组件上导致「人工咨询」页重复显示「问答记录」的问题（改为外层包裹） | 已用无头 Edge 自动登录并截图核对（学生在线问答、人工咨询、知识运营台、审核记录） |
| 文档补充 | 已完成（本文件集） | 本目录 + `README.md` + `docs/本地复现教程.md` 更新 | — |

## ③ 硬性规则与项目约定（A 负责部分）

- 端口不变：前端 5174、后端 18081、RAG 8011、pgvector 5433；H2 为文件库 `backend/data/campus-desk`。
- 演示账号（仅本地演示，口令不得用于生产）：
  - 学生：`studemo1 / pass1234`（启动时不存在才创建；也可在登录页自注册）
  - 知识维护：`staff01 / staff123`（林编辑）、`staff02 / staff123`（王审核）——兼任编写与审核，但自己编写或提交的条目必须由另一位工作人员审核
  - 人工客服：`agent01 / staff123`（授权部门：教务）、`agent02 / staff123`（授权部门：后勤）
  - 系统管理员：`admin01 / staff123`（可查审计，不含业务正文；不能进入知识运营台）
- 工作人员账号种子写在 `backend/src/main/resources/data.sql`（`MERGE ... KEY(username)`，幂等）；`staff_account` 表在 `schema.sql`。
- 会话只保存最小身份：`auth.kind / auth.id / auth.username / auth.name / auth.role / auth.departments`；学生仍兼容旧属性 `student` / `username`（`StudentSession.student` 不改）。
- 同一浏览器会话只保留一种身份：学生登录会清掉工作人员身份，工作人员登录会清掉学生身份。
- 权限口径：知识与咨询的业务角色不因「管理员」自动获得（PM-02）；管理员只获得技术与审计权限。
- 审计：成功动作与业务同事务（表 `audit_event`）；登录失败 / 越权拒绝用独立事务尽力写入，失败只记日志，不改变拒绝结果。
- 文件编码：所有写入 UTF-8 无 BOM（同 C 的约定）。

## ④ 决策记录

详见 [`03_decisions.md`](03_decisions.md)。要点：
1. 统一 HttpSession 会话身份，不引入 JWT / Spring Security 过滤器链（沿用团队现有 `HttpSession` 与 `StudentSession` 用法，改动最小）。
2. 学生表 `student_account` 不动，新增 `staff_account`（角色、部门、启用状态），保证已有问答 / 咨询数据与学生 API 兼容。
3. 角色枚举 `STUDENT / AGENT / STAFF / ADMIN`；知识运营台只允许 `STAFF`（管理员不是业务角色）。
4. 知识运营台改为会话取身份，删除演示请求头与演示登录接口；操作人显示名（林编辑 / 王审核）继续用于编辑 / 审核分离判断。
5. 审计拒绝写独立事务：`deniedBy` 在业务事务回滚时仍保留（自审 403 可追查）。

## ⑤ 风险与未验证

- 浏览器端到端走查 / 截图：本轮只做了 `vite build` 与后端接口测试，**登录页与运营台 UI 未在浏览器实测**；样式改动不改变原有 DOM 结构（仍用 `.access / .library / .entrance / .auth-form`）。
- 未接入真实统一身份认证（SSO）：当前为本地账号 + 演示口令，真实接口与字段映射待核实（SRS AS-01）。
- 角色 / 部门管理暂无接口与页面：当前通过 `data.sql` 种子维护；「角色授予变更审计」的变更接口属后续增强。
- 系统管理员没有独立页面：仅提供 `GET /api/v1/platform/audit-events` 接口，前端 `StaffHome.vue` 显示说明。
- 人工客服的咨询单受理 / 答复尚未实现（成员 D 的工作）；A 只提供 `PlatformSession.requireDepartment` 与账号。
- 审计保留 / 清理（BR-16、S4）未实现。
- 测试仍使用 H2 内存库（团队现有测试基座），非 PostgreSQL。

## 目录索引

- `01_todo.md` —— 剩余待办、验证命令与验收步骤（接手先看）；
- `02_pitfalls.md` —— 本轮实际踩坑（测试属性覆盖导致中文种子乱码、拒绝审计被回滚、MockMvc 无 /error 转发、pnpm 11 构建脚本、PowerShell 乱码等）；
- `03_decisions.md` —— 设计与取舍展开；
- [`../../README.md`](../../README.md) —— 项目总览与本轮新增接口 / 账号说明；
- [`../本地复现教程.md`](../本地复现教程.md) —— 从零跑通教程（已同步账号表与验收步骤）。
