# 02 验证记录与复跑方式

记录本轮实际执行过的验证命令与结果，以及接手人如何重跑。

## 环境前提（本机实测可用）

- 后端：`C:\Users\mill\Desktop\error404-2\backend`，JDK 17（`JAVA_HOME=C:\Program Files\Java\jdk-17`），Maven `C:\Program Files\apache-maven-3.9.16\bin\mvn.cmd`，端口 18081，H2 文件库（`backend/data/`）。
- 前端：`frontend`，`pnpm install --frozen-lockfile`（本机 pnpm 10.34.4 可装 lockfile 9.0），vite 端口 5174。
- RAG：`rag`，`uv sync --frozen` + `uv run pytest -q`；服务 `uv run rag` 端口 8011，需 Ollama 与 Docker 容器 `campus-pg`（5433）。
- 演示账号：学生自行注册；工作人员 `staff01/staff02` + `staff123`；客服 `agent01`（教务处）/`agent02`（后勤保障处）+ `agent123`。

## 本轮实测结果

1. 一键验证 `.\scripts\verify.ps1`（或 `.\dev.ps1 verify`）：通过
   - 后端 `mvn test` 全绿（`mvn exit: 0`；测试含新增 `TicketFlowTest` 与流式相关用例）。
   - 前端 `pnpm build` 成功。
   - RAG `uv sync` + `uv run pytest -q` 通过（含 `/answer/stream` 新测试）。
2. 端到端冒烟：`rag\.venv\Scripts\python.exe scripts\e2e_smoke.py`（对运行中的 18081 / 5174 / 8011）输出 **35/35 通过**，包含：
   - `chat.stream_sse_events`、`chat.stream_answer_matches_tokens`、`chat.stream_persisted`
   - `knowledge.create_draft → submit → self_review_forbidden → other_reviewer_approves → offline`
   - `ticket.create → agent_sees_department_tickets → other_department_forbidden → agent_accept → agent_reply → student_reads_reply → student_follow_up → student_close → student_reopen`
   - `ticket.consent_required`、`ticket.student_cannot_access_staff_list`、各 401 校验。
3. 提交与推送：`232b1fe feat: 人工咨询回复闭环、流式问答、一键回归脚本与 CI` 已推送到 `origin/main`（`git push origin main`），工作区干净。

## 复跑方式

```powershell
# 在仓库根目录
.\dev.ps1 verify                 # 全部测试/构建；可加 -Only backend|frontend|rag
.\dev.ps1 e2e                    # 自动拉起缺失服务并冒烟，结束后清理；可加 -SkipRag、-KeepServices
# 或直接用冒烟脚本（服务已启动时）
$env:PYTHONIOENCODING='utf-8'
& .\rag\.venv\Scripts\python.exe scripts\e2e_smoke.py
```

注意：CI 的 e2e job 只跑 `SKIP_RAG=1` 的冒烟（不依赖 Docker/Ollama）；RAG 相关逻辑靠 `rag` job 的 pytest 覆盖。
