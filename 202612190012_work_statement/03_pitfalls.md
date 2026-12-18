# 03 本轮踩坑与本地环境注意事项

记录本轮验证/联调中踩过或确认过的坑，避免接手人重复排查。

1. **`Answer` JSON 字段名容易搞混**：`text` 是学生的问题原文，`answer` 才是答复文本。冒烟脚本比较流式拼接内容与同步结果时应比较 `answer` 与 `done.answer.answer`，不要比较 `text`（最初写错导致误报失败）。
2. **规则问答测试题别带细节词**：「图书馆今天几点开门」含「几点」会被细节守卫判为 `NO_EVIDENCE`（收费/时限/电话/余额/审批进度等细节一律不交模型）。冒烟用「校园卡丢了怎么办？」得到确定性 `ANSWERED`。
3. **PowerShell 5.1 下 `mvn ... 2>&1 | Select-Object` 会因 stderr 的 `JAVA_TOOL_OPTIONS` 提示被报成 `NativeCommandError`，退出码显示 1，但 `mvn test` 实际 exit 0**。改为 `mvn -q test *> log` 到文件后单独检查 `$LASTEXITCODE`，或看 `backend/target/surefire-reports/*.txt`。
4. **pnpm 版次差异**：仓库锁文件为 lockfileVersion 9.0，本机 pnpm 10.34.4 可正常安装；CI 按 README 固定 pnpm 9。不要混用 npm/yarn 生成锁文件。
5. **流式契约**：事件只有 `data: {json}` 三种 `type`（token/done/error），无命名 event；中途失败不落库半截回答，前端仅在「尚未收到任何 token」时回退同步接口，收到部分 token 后失败要移除临时回答并报错。
6. **审核自审拦截**：编辑与审批分离，自己提交的条目自己审核必须 403；冒烟里由 `staff01` 提交、`staff01` 审批断言 403、再由 `staff02` 审批通过。
7. **RAG 未启用不影响知识发布**：后端日志会出现「RAG 未启用，跳过发布入库」，属预期降级；CI 的 e2e job 以 `SKIP_RAG=1` 跑冒烟，本地全量验证则需先起 `campus-pg` 容器（5433）、Ollama 与 rag 服务（8011）。
8. **H2 文件库与部门迁移**：`backend/data/` 为 H2 文件库，重启保留数据；`schema.sql` 里对旧部门值做了 `UPDATE` 迁移（校园卡→校园卡服务中心等），旧数据不会出现未知部门。测试用内存库 `jdbc:h2:mem:testdesk`。
9. **`.local/` 不入库**：本机临时脚本、e2e 日志放 `.local/e2e/`，已追加到 `.gitignore`；归档文件夹在项目根目录，按 skill 约定位于 `YYYYMMDDHHmm_work_statement/`。
10. **Windows 上写文件编码**：`README.md`、`rag/README.md`、`application.properties` 等均为无 BOM UTF-8；PowerShell 5.1 控制台显示中文乱码不代表文件有问题，判断编码要看原始字节或 `-Encoding UTF8` 读取。
