# 待办与验收（01_todo.md，成员 A 平台与权限）

## A. 立即可做（验证本轮改动）

后端（在 `backend/` 执行）：

```powershell
mvn test
# 期望：Tests run: 39, Failures: 0, Errors: 0
```

前端（在 `frontend/` 执行）：

```powershell
pnpm install --frozen-lockfile
pnpm build
# 若本机 pnpm 是 11.x 且因 “Ignored build scripts: esbuild” 返回非 0：
node node_modules/vite/bin/vite.js build
# 期望：✓ built in ...
```

启动（仓库根目录）：

```powershell
.\dev.ps1 backend        # 需要时先 $env:CAMPUS_RAG_ENABLED='false'
.\dev.ps1 frontend
```

## B. 浏览器验收清单（未在本次环境执行，接手请补）

1. 打开 `http://127.0.0.1:5174`：先显示**首页**（顶部导航、右上角「登录」按钮；主视觉九宫格、示例回答卡片、服务能力三卡片、四步流程）。点亮右上角「登录」才进入登录页（浅色系，左侧小图 + 品牌/要点，右侧学生 / 工作人员页签表单）；也可直接访问 `/#/login`。
2. 学生 `studemo1 / pass1234` 登录 → 进入学生服务台；刷新页面仍保持登录。
3. 「工作人员登录」用 `staff01 / staff123`（林编辑）登录 → 进入知识运营台；点击「新建知识条目」保存草稿 → 提交审核。
4. 同一账号点「通过并发布」应被拒绝（403，自审拦截）；点「切换账号」→ `staff02 / staff123`（王审核）→ 通过并发布成功。
5. `agent01 / staff123` 登录 → 显示「人工客服工作台」与授权部门「教务」；直接访问 `/api/v1/admin/knowledge` 应为 403。
6. `admin01 / staff123` 登录 → 显示管理员说明；`GET /api/v1/platform/audit-events?limit=20`（同一会话 cookie）返回审计事件，含 `LOGIN_SUCCESS`、`KNOWLEDGE_APPROVED`、`ACCESS_DENIED` 等。
7. 学生登录后（或直接 curl 无会话）访问 `/api/v1/admin/knowledge` → 401 / 403，且 `audit_event` 有 `ACCESS_DENIED` 记录。
8. 登录页可切换学生 / 工作人员页签，演示账号按钮可一键填入账号密码；登录页「返回首页」可回到首页。
9. 移动端（390px 视口）首页和登录页无横向溢出（本次仅验证了桌面渲染，移动端需真实浏览器/设备复核）。

## C. 与队友对齐（后续）

- 与 B：无强依赖；`api()` 仍带 cookie 会话，学生端行为不变。
- 与 C：知识运营台已改为会话身份；`actor` 使用登录后的显示名（林编辑 / 王审核）与角色 `STAFF`；如后续要恢复「编辑员 / 审核员」双角色，只需在 `PlatformRole` 增加枚举并在 `knowledgeStaff()` 放行。
- 与 D：受理 / 答复接口请调用 `PlatformSession.requireDepartment(session, department)` 校验客服部门范围，并写 `AuditService.record/denied` 留痕；客服工作台 UI 可直接复用 `frontend/src/modules/platform/StaffHome.vue` 的身份卡片或自行扩展。

## D. 后续增强（未开始）

- 角色 / 部门管理接口与页面（当前靠 `data.sql` 种子维护），变更写审计。
- 管理员审计查询页面（当前仅接口）。
- 真实统一身份认证（SSO）适配；本地账号仅作演示。
- 登录失败限流 / 退避（当前只有审计与恒定时延）。
- 审计事件保留与清理（BR-16 候选 180 天）。
- 浏览器端到端走查与移动端截图（PR 里补证据）。

## D. 组员反馈项处理（2026-12-17）

| 反馈项 | 处理结果 | 验证 |
|---|---|---|
| 移动端 390px 未验证 | 用无头 Edge + CDP `Emulation.setDeviceMetricsOverride(390×900, mobile)` 检查首页、登录页、学生在线问答、人工咨询、知识运营台、管理台审计/账号页：`scrollWidth == 390`，无页面级横向溢出；宽表格在自身容器内横向滚动 | 自动截图人工核对通过 |
| 未接真实 SSO | 新增 `SsoVerifier` + `POST /api/v1/auth/sso/login`，配置 `CAMPUS_SSO_VERIFY_URL` 即可对接（票据无效 401、超时/5xx 503、未配置 503）；工作人员角色/部门仍以 `staff_account` 为准；登录页保持「学生登录 / 工作人员登录」两个页签（接口可用但按用户要求不展示统一认证页签） | `SsoAuthTest` 3 用例（本地 HTTP 桩，含超时/5xx/无效票据） |
| 角色/部门管理无接口无页面 | 新增 `GET/POST /api/v1/platform/staff`、`PUT /api/v1/platform/staff/{id}`、`GET /api/v1/platform/staff/meta` 与管理员控制台「账号与权限」页；`IdentityRefreshFilter` 每请求刷新身份，变更下一请求生效、停用立即 401；管理员不能停用/降级自己，至少保留一个启用管理员 | `PlatformAdminTest` 3 用例 + 真实服务冒烟 |
| 管理员无独立页面 | 新增「系统管理」控制台 `AdminConsole.vue`：审计事件（结果/主体筛选、清理过期审计）与账号与权限管理；`admin01` 登录直接进入 | 无头 Edge 桌面与 390px 截图核对 |
| 人工客服工单属于 D | 不越界实现；A 已提供客服账号、管理台可创建/调整部门、`PlatformSession.requireDepartment` 与占位工作台 | — |
| 审计保留清理（S4）未做 | 新增 `AuditRetentionService`：默认保留 180 天（候选），每日 03:30 清理并写 `AUDIT_RETENTION_CLEANED`；管理员可手动触发 `POST /api/v1/platform/audit-events/cleanup` | `AuditRetentionTest` 3 用例 |

## 实测证据（本轮）

- 后端：`mvn test` → `Tests run: 39, Failures: 0, Errors: 0`（原 23 + PlatformAccess 7 + PlatformAdmin 3 + SsoAuth 3 + AuditRetention 3；KnowledgePipelineTest 已改会话身份）。
- 关键用例：
  - `PlatformAccessTest.studentAndAgentCannotEnterKnowledgeAdminButStaffCan`：未登录 401 / 学生与客服 403 / 知识维护 200，且 `ACCESS_DENIED` 审计与 `X-Request-Id` 关联；
  - `PlatformAccessTest.departmentScopeIsCheckedPerRequest`：教务客服可过、后勤部门 403、未登录 401、学生 403；
  - `PlatformAccessTest.adminCanQueryAuditEventsAndOthersCannot`：仅管理员 200；
  - `KnowledgePipelineTest`：staff01（林编辑）提交后自审 403，staff02（王审核）审核通过；`audit_event` 有 `KNOWLEDGE_APPROVED` 与 `KNOWLEDGE_REVIEW/DENIED`。
- 前端：`vite build` → `✓ built in 1.67s`（dist 产出正常）。
- 浏览器（无头 Edge + CDP 自动登录，1440px）：首页、登录页、学生在线问答、人工咨询、知识运营台（知识条目）、审核记录、管理员控制台（审计事件/账号与权限/新建弹窗）、统一认证页签截图核对通过；颜色与首页/登录页统一为浅蓝白。
- 移动端 390px：上述主要页面 `scrollWidth == 390`（无页面级横向溢出），管理台宽表格在容器内横向滚动。
- 真实服务冒烟：`GET /api/v1/health` 200；管理员登录后 `GET /api/v1/platform/staff` 200（5 个种子账号）、`/meta` 返回角色与部门、`POST /api/v1/platform/audit-events/cleanup` 200（`removed`/`retentionDays=180`）；`POST /api/v1/auth/sso/login` 未配置返回 503；`staff01` 访问 `/api/v1/platform/staff` 403。
