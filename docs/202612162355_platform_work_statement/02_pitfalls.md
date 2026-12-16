# 踩坑记录（02_pitfalls.md，成员 A 平台与权限）

## 1. 测试里的中文种子变成乱码（林编辑 → 林编?）

- 现象：`KnowledgePipelineTest` 期望 `林编辑` 实际 `林编?`，客服部门「教务」校验也变成 403。
- 根因：`src/test/resources/application.properties` **整体覆盖** `src/main/resources/application.properties`（同名文件只加载测试侧那个），团队主配置里的 `spring.sql.init.encoding=UTF-8` 在测试里丢失 → `schema.sql / data.sql` 按 GBK 读，中文被吞。
- 修复：在测试配置里补 `spring.sql.init.encoding=UTF-8`。
- 教训：迁移 / 新增 `data.sql` 种子后，先确认测试属性文件有没有丢关键项。PowerShell 终端里看到的中文乱码可能只是 GBK 显示问题，**以文件实际 UTF-8 内容与接口 JSON 为准**（用 `curl.exe -o out.json` 落盘再读）。

## 2. 自审拒绝审计被业务事务回滚掉了

- 现象：`KnowledgeAdminService.approve` 里自审抛 403 后，`audit_event` 查不到 `KNOWLEDGE_REVIEW / DENIED`。
- 根因：`AuditService.deniedBy` 直接用同一个 `JdbcTemplate` 写入，参与 `approve` 的 `@Transactional` 事务；异常传播导致整个事务回滚，审计行一起没了。
- 修复：`AuditService` 为「登录失败 / 越权拒绝」保留一个 `TransactionTemplate(PROPAGATION_REQUIRES_NEW)`，`denied / deniedBy / recordLoginFailure` 走独立事务；成功写（`record / recordBy`）仍与业务同事务。
- 教训：审计的两种语义（同事务成功写、独立事务拒绝写）必须分开实现，不能共用一个数据库连接边界。

## 3. MockMvc 下 `ResponseStatusException` 没有 `message`

- 现象：`PlatformAccessTest` 断言 `$.message` 失败，401 响应体为空。
- 根因：Spring 默认把错误交给 `/error` 转发，MockMvc 不会真的二次转发；`server.error.include-message` 也就用不上。
- 修复：新增 `PlatformErrorAdvice`（`@RestControllerAdvice`）把 `ResponseStatusException` 与 `DataIntegrityViolationException` 收敛为稳定 JSON `{timestamp,status,code,error,message,requestId,retryable}`；前端 `error.message` 不再依赖 `/error` 行为。
- 额外收益：并发重复写触发的唯一约束冲突返回 409 而不是 500。

## 4. 同一会话里学生与工作人员身份混用

- 现象（设计时发现）：学生在同一浏览器先登工作人员再登学生，若不清掉旧属性，`/auth/me` 会同时看到两种身份。
- 处理：`PlatformSession.signInStudent / signInStaff` 先 `clear(session)` 再写本次身份；`StudentSession.student()` 只认旧属性 `student`，工作人员会话因此不会误入学生接口。

## 5. pnpm 11 因 esbuild 构建脚本返回非 0

- 现象：`pnpm install --frozen-lockfile`、`pnpm build` 报 `ERR_PNPM_IGNORED_BUILDS: Ignored build scripts: esbuild@0.21.5` 并以非 0 退出；队员用 pnpm 10 时只是警告，可正常构建。
- 规避：本轮用 `node node_modules/vite/bin/vite.js build` 直接构建（成功）；或用 `pnpm approve-builds` 允许 esbuild 构建脚本（会在 `frontend/pnpm-workspace.yaml` 生成配置）。**pnpm 11 自动生成的 `pnpm-workspace.yaml` 内容是不完整的占位（`set this to true or false`），不要提交**。

## 6. `mvn spring-boot:run` 在非 ASCII 路径下的类路径问题

- 现象（本机）：项目路径含中文时，`mvn spring-boot:run` 可能报 `ClassNotFoundException: DeskApplication`。
- 规避：`mvn -DskipTests package` 后 `java -jar backend/target/campus-service-desk-0.1.0.jar`（本轮冒烟即用此方式）；队友的 `dev.ps1` 在纯英文路径（如 `C:\Users\mill\Desktop\error404-2`）不受影响。

## 7. 演示学生账号被覆盖的风险

- 现象 / 风险：若用 `MERGE ... KEY(username)` 改 `student_account` 的 id，旧库中该学生的问答 / 咨询单归属（`student` 列存的是旧 id）会丢失。
- 处理：`DemoStudentSeeder` 改为「不存在才创建」，保留已有账号 id；工作人员账号表是新建的，才用 `data.sql` 的 `MERGE`。

## 8. 密码哈希格式

- `StaffAuthController` 与 `StudentAccountController` 都用 `Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8()`。
- `data.sql` 中 `staff123` 的哈希是一次性用同版本 encoder 生成的（`pbkdf2` 盐 + 哈希的十六进制串）；修改口令需重新生成同格式哈希，不能手写明文。

## 9. 重写 App.vue 时漏掉 onMounted 导致一直“正在打开服务台…”

- 现象：页面只显示“正在打开服务台…”，接口与代理都正常。
- 根因：重写 `App.vue` 时漏掉 `onMounted(() => { window.addEventListener('session-expired', expired); restore() })`，`restore()` 从未执行，`pending` 一直是 `true`。
- 修复：补回 `onMounted` / `onUnmounted` 监听；以后重写入口组件要先核对生命周期钩子是否保留。
- 附带：`#/login` 深链接判断要放在 `setHash()` **之前**（否则先清掉 hash 再判断永远是首页）。

## 10. 无头 Edge 截图与移动端宽度

- `msedge --headless=new --window-size=390,844 --screenshot=...` 在 Windows 上有最小窗口宽度限制（实际 CSS 视口约 500px），截出来的 390px 图是“裁切”而不是真实 390 布局，会误以为页面横向溢出；
- 用 `--force-device-scale-factor=2 --window-size=780,1688` 也不改变 CSS 视口（截图放大为 1560 物理像素），不能代替真实移动端视口；
- 需要验证 390px 时请用 DevTools 设备模拟或 Playwright 的 `setViewportSize`。桌面 1440px 的首页与登录页截图已核对通过。

## 11. `v-show` 加在多根节点组件上不起作用

- 现象：切到「人工咨询」时，页面顶部仍显示「问答记录」的标题和“还没有问答记录”。
- 根因：`StudentDesk.vue` 对 `<ChatPanel v-show="...">` 使用 `v-show`，而 `ChatPanel` 模板是多个根节点（fragment），`v-show` 无法作用于组件根元素（Vue 会忽略/告警）。
- 修复：用一个外层 `<div v-show="page !== pages[2]">` 包住 `<ChatPanel>`（用 `v-if` 会丢问答状态，保留 `v-show` 以保留已提问内容）。
- 教训：给第三方/自研组件套 `v-show` 前先确认它只有一个根元素；否则用包裹容器。
