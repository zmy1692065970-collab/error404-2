# 待办与验收（01_todo.md）

本文件记录：剩余待办、今天的实测验收步骤与命令。

## A. 立即可做

1. **推送到 GitHub**（加速器已开）
   ```powershell
   cd C:\Users\mill\Desktop\error404-2
   & 'C:\Program Files\Git\cmd\git.exe' push origin main
   & 'C:\Program Files\Git\cmd\git.exe' log --oneline origin/main -3
   ```
   期望看到 `4c4f0b7 fix(knowledge): 工作人员兼任编写与审核…` 已在远端。

2. **确认 软件需求 文档目录已入库**
   ```powershell
   & 'C:\Program Files\Git\cmd\git.exe' ls-files -- '软件需求：校园事务问答智能客服系统' | Measure-Object -Line
   ```
   期望数量 ≥ 5（已在 commit 4c4f0b7 一并提交）。

3. **运营台回归一轮**（浏览器）
   - http://127.0.0.1:5174/ → 学生登录 `studemo1/pass1234` → 提问“校园卡丢了怎么办” → 应返回带 `[1]` 引用与“来源 知识库”面板。
   - 点“进入知识运营台” → `staff01/staff123` 登录 → 等待审核的号由自己提交时只出现「撤回 / 等待其他同事审核」。
   - 「切换账号」→ `staff02/staff123` → 同一条出现「通过并发布 / 驳回」→ 通过后学生端可检索到。

4. **重启后的数据仍在**：H2 是文件库（`backend/data/campus-desk.mv.db`），重启后端 K-01~K-10 都在，只是会话失效、需重新登录；换机器演示才需要重新造数据（或拷 `backend/data/`）。走查全过程见 `docs/本地复现教程.md` 第 8 节。

## B. 与队友对齐（未开始）

- 与 A：~~正式登录/会话替换 `X-Admin-User` / `X-Admin-Role` 模拟头；审计事件表与同事务写入口；工作人员角色枚举。~~ ✅ 已接入（2026-12-16）：统一会话 `/api/v1/auth/staff/login`，角色 `STUDENT/AGENT/STAFF/ADMIN`，`audit_event` 全局审计（成功同事务、拒绝独立事务），运营台已改为会话身份；详见 `docs/202612162355_platform_work_statement/`。
- 与 B：检索返回结构（`versionId/title/sourceTitle/validFrom/validTo/score`）与 `citations` 字段对齐；`resultType` 枚举。
- 与 D：人工咨询相关材料（`source_materials`）与知识条目互链字段。

## C. 后续增强（未开始）

- 运营台移动端与窄屏适配；条目正文富文本/分段预览。
- RAG 阈值与语料扩充后的重标定；首答延迟优化（warm-up、keep_alive）。
- 启动脚本 `dev.ps1` 增加 rag/pg 容器一键拉起与健康等待。
- 知识条目版本历史页（当前只有审核记录）。

## 实测证据（今天）

- 后端测试：`mvn test` → `Tests run: 23, Failures: 0, Errors: 0`。
- 自审拦截：创建→提交（林编辑）→ 本人 approve `403`；王审核 approve `200`。
- RAG 健康：`GET http://127.0.0.1:8011/health` → `{"ok":true,"ollama":true,"db":true,"chunks":8,...}`。
- 学生端问答：`kind=ANSWERED`，证据面板显示“知识库 · 快递驿站取件指引 · v1.0”。
- 运营台截图 1（工作人员待审核）：`C:\Users\mill\AppData\Local\Temp\dsh-wcu-browser-screenshots\fd417c69-f9d5-4d41-9f47-027e7516977f.png`
- 运营台截图 2（条目列表）：`C:\Users\mill\AppData\Local\Temp\dsh-wcu-browser-screenshots\89a97d67-855b-4b38-adc6-c6c881c55ba5.png`
