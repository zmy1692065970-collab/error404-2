# 决策展开（03_decisions.md，成员 A 平台与权限）

## 1. 会话用统一 HttpSession，不引入 JWT / Spring Security 过滤器链

- 背景：团队现有学生登录、问答、咨询、知识运营台全部基于 HttpSession（`StudentSession.student(session)`）；后端是 JDBC + H2，没有 Security 依赖（只有 `spring-security-crypto` 做口令哈希）。
- 选定：沿用 HttpSession 作为会话载体，新增 `PlatformSession`（统一读写 `auth.*` 属性、角色与部门校验），学生旧属性 `student` / `username` 保留兼容。
- 备选：① JWT 无状态令牌（需要前端存令牌、全接口改 Bearer 解析、改动大）；② 引入 Spring Security 过滤器链（需要重写所有现有接口与测试，课程周期不建议）。
- 理由：改动面最小；同源前端 fetch 默认带 cookie，无需改写接口签名；退出只需 `session.invalidate()`。
- 代价：会话存内存（后端重启后需重新登录，与团队现状一致）；多实例部署需外部会话存储（当前单机 `server.address=127.0.0.1`，不在范围内）。

## 2. 学生表不动，新增 `staff_account`

- 背景：`student_account` 已被问答、咨询、历史测试使用；成员 A 需要区分「学生 / 人工客服 / 知识维护 / 系统管理员」。
- 选定：新增 `staff_account(id, username, name, password_hash, role, departments, enabled, created_at)`；学生继续用 `student_account`。
- 备选：统一 `app_user` 表 + 角色关联表（更接近 SRS 的 User / RoleGrant 模型，但要迁移现有学生数据、改 `StudentSession` 与全部现有测试）。
- 理由：课程周期内保证已有功能零回归；`staff_account.departments` 用逗号分隔保存授权部门（教务 / 学生事务 / 后勤 / 校园卡），客服按部门校验。
- 代价：两类账号表并存；若将来要支持「一个账号多角色」需另做统一账号模型。

## 3. 角色枚举：`STUDENT / AGENT / STAFF / ADMIN`

- `STUDENT`：学生（`/api/v1/auth/register|login`），只能走学生端接口。
- `AGENT`：人工客服，`departments` 声明授权部门；`PlatformSession.requireDepartment(session, 部门)` 校验（供成员 D 的受理 / 答复复用）。
- `STAFF`：知识维护工作人员，兼任编写 + 审核；仍受「自己编写 / 提交的条目不能自己审核」约束（BR-06）。
- `ADMIN`：系统管理员，只有技术审计（`GET /api/v1/platform/audit-events`）与说明页；**不自动获得**知识审核与咨询处理权限（PM-02 最小权限）。
- 与 C 的既有口径对齐：C 之前用 `STAFF / EDITOR / REVIEWER / ADMIN` 都视为工作人员；本实现把角色收敛为 `STAFF` 一种知识维护角色（其他角色没有账号种子），更便于演示与权限解释。

## 4. 知识运营台改为会话身份，删除模拟头

- 背景：原 `KnowledgeAdminController` 用 `X-Admin-User / X-Admin-Role` 请求头 + 硬编码 `staff01 / staff02` 演示登录；C 的 `01_todo.md` 已注明「A 的登录上线后删除演示账号」。
- 选定：控制器从 `HttpSession` 取 `PlatformIdentity`：未登录 401；角色不是 `STAFF` 403 并写 `ACCESS_DENIED` 审计；`Actor` 的显示名取会话中的 `name`（林编辑 / 王审核），角色为 `STAFF`，`knowledge_review` 与自审比较逻辑保持不变。
- 前端：登录页「工作人员登录」直接调用 `/api/v1/auth/staff/login`，成功后由 `App.vue` 按角色进入知识运营台；运营台自己的登录表单改为调用同一接口，不再写 `localStorage` 会话，也不发 `X-Admin-*` 头。
- 代价：若旧浏览器缓存了 `localStorage['k-admin-session']`，不再使用，需要重新登录一次。

## 5. 审计语义（FR-10、BR-15）

- 表 `audit_event`：主体（id / 名称 / 角色）、动作、对象类型与编号、结果、原因、请求标识、时间；只追加，无修改 / 删除接口。
- 成功的重要操作：调用方在 `@Transactional` 业务方法内调用 `AuditService.record / recordBy`，与业务同事务（审计写失败 → 业务回滚）。知识流水线的 create / update / submit / withdraw / approve / reject / offline / expire 已接入。
- 失败 / 拒绝：`recordLoginFailure`、`denied`、`deniedBy` 用独立事务（`PROPAGATION_REQUIRES_NEW`）尽力写入，失败只写本地日志，不改变拒绝结果（ADR-10「拒绝不扩大为业务回滚」）。
- 请求标识：`PlatformRequestFilter` 读取 / 生成 `X-Request-Id`，写入响应头、错误体与审计 `request_id`，可把一次 403 与审计行对上。
- 未做：审计保留 / 清理；审计查询分页（当前 `limit` 上限 200，按 id 倒序）。

## 6. 统一错误响应

- 背景：原工程依赖 Spring 默认 `/error`，MockMvc 下没有 `message`，前端也拿不到 `requestId`。
- 选定：`PlatformErrorAdvice` 处理 `ResponseStatusException` 与 `DataIntegrityViolationException`，返回 `{timestamp,status,code,error,message,requestId,retryable}`；`code` 使用 SRS §11.2 风格（`AUTH-401 / FORBIDDEN-403 / VALIDATION-422 / CONFLICT-409 / DEPENDENCY-503` 等）。
- 代价：非 `ResponseStatusException` 的框架错误（如 405 / 415）仍走 `/error`，格式略有差异；后续可再统一。

## 7. 前端登录页与工作台

- `LoginPage.vue`：保留原「左图右表单」布局与 `.access / .library / .entrance / .auth-form` 类，增加「学生登录 / 工作人员登录」页签、演示账号一键填入、角色说明与更清晰的错误提示；移动端沿用全局媒体查询。
- `App.vue`：按 `/auth/me` 的 `kind + role` 分流 — 学生 → `StudentDesk`；`STAFF` → 知识运营台；`AGENT / ADMIN` → `StaffHome`（身份卡片、授权部门、说明与退出）。
- `StaffHome.vue`：客服显示授权部门与待接入说明（成员 D 的工单页面）；管理员显示审计接口说明。
- 保持「不伪造成功」：登录 / 操作失败都展示服务端 `message`，401 触发 `session-expired` 事件回到登录页。
