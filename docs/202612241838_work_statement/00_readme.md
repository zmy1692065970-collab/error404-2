# 工作归档 2026-12-24

归档时间：2026-12-24 18:38 / 快照负责人：lead（DSH 会话 session-8e346b5e-02d2-4524-a603-a2928f571519） / 项目：error404-2（main 分支，HEAD `417546e`，与 origin/main 同步） / 复核状态：部分待复核（自动测试与浏览器验证通过，业务口径待人工复核）

## ① 一句话现状

今天把「设计文档 + 真实校规语料 + 知识运营台导入/有效期 + 召回率评估」这一条线做完并推上远端：新增两份设计文档；清理 4 条教学测试知识条目；把 `docs/reference/` 的 1213 篇学校文件（130.7MB）抽取入库 RAG 并生成管理端可编辑的知识条目；知识条目新增支持 Word/Markdown 导入；修掉管理台首屏不加载、旧后端进程导致概览 404 等问题。后台 18081 / 前端 5174 / RAG 8011 / pgvector 5433 / Ollama 11434 均在运行。

## ② 已完成 / 待办

| 事项 | 状态 | 证据（实体文件路径或命令） | 下一步 |
|---|---|---|---|
| 总体架构设计书 + 详细设计书 | 【已验证可用】 | `docs/总体架构设计书.md`、`docs/详细设计书.md`；提交 `c3dde78` | 请用户/队友人工审阅内容与口径 |
| 拉取并运行队友新代码（工单回复闭环、管理台概览/审计） | 【已验证可用】 | `d8c95d0`、`b7ffabf`、`99cd791`；服务 18081/5174/8011/5433/11434 | 演示前保持 Ollama + Docker(campus-pg) 在线 |
| 修复首轮提问降级（模型预热 + 语义检索超时放宽） | 【已验证可用】 | `38520dc`；`rag/src/rag/embedding.py`、`rag/src/rag/main.py`、`backend/src/main/resources/application.properties` | 重启 RAG 后端后生效 |
| 清理 4 条教学示例知识条目，改以真实校规为语料 | 【已验证可用】 | `backend/src/main/resources/data.sql`（删种子知识）、`EmptyPublishedGuides.java`、`backend/src/test/java/com/campus/desk/DemoGuideFixtures.java` | 不要再把演示条目写回 `data.sql` |
| 1213 篇学校文件抽取并入库 RAG | 【已验证可用】 | `scripts/extract_reference.ps1`、`scripts/ingest_reference.py`、`.local/reference-text.jsonl`（不入库）；RAG `knowledge_chunk` 共 30657 切片，`/health` chunks=30657 | 新增文档复用同一脚本（幂等跳过已入库） |
| 1213 篇作为知识条目进入管理端，可搜索/调有效期/下架 | 【已验证可用】 | `backend/src/main/java/com/campus/desk/knowledge/ReferenceKnowledgeSeeder.java`、`backend/src/main/resources/reference/reference-knowledge.jsonl.gz`；提交 `2aedeae`；`KnowledgeValidityTest.java`、`ReferenceKnowledgeSeederTest.java` | 已发布条目的统一有效期为演示值（2026-01-01 → 长期），按需逐条调整 |
| 知识新增支持 Word / Markdown 导入 | 【已验证可用】 | `KnowledgeDocumentParser.java`、`POST /api/v1/admin/knowledge/import`、`frontend/src/modules/knowledge/AdminKnowledge.vue`、`KnowledgeImportTest.java` | 支持 `.docx/.doc/.md`，文件 ≤ 2MB、正文 ≤ 20000 字，超限返回 413 |
| 召回率测试（35 条正例 + 7 条无关对照） | 【已验证可用】 | `scripts/recall_reference.py`、`scripts/recall_reference_negative.json`；结果：Hit@5 100%（35/35）、MRR 0.749、nDCG@5 0.860、Top-1 57.1%，7 条无关问题无误召回 | 人工抽检标注与排序质量 |
| 管理台概览 404 与知识列表首次显示 0 条 | 【已验证可用】 | 概览 404 系旧后端进程未重启（已重启）；首屏不加载修复提交 `417546e`；文档 `AdminKnowledge.vue` 加 `onMounted(() => run(load))` | 无需其他动作 |
| `docs/reference/` 文档上传远端 | 【已验证可用】 | 提交 `2aedeae` 已推送，包含 1213 个文件、130.7MB；`.gitignore` 移除忽略规则 | 仓库体积变大，clone 变慢属预期 |
| 知识条目「选择文件」点击无反应 | 【已验证可用】 | 实为点击了自动化测试浏览器窗口（browser lane 拦截系统文件选择框）；已关闭该窗口；在自动化窗口用文件注入验证 `import-test.md` 导入成功（标题/正文自动填入 62 字） | 用用户自己的 Edge 窗口（`http://127.0.0.1:5174`，staff01/staff123）测试 |

## ③ 硬性规则与项目约定

- **演示账号**：学生 `studemo1/pass1234`；知识维护 `staff01/staff123`（不能审核自己提交的条目）；人工客服 `agent01/staff123`（四部门）；管理员 `admin01/staff123`。
- **知识条目状态机**：草稿 → 待审核 → 已发布 → 已下架；编辑与审批分离（自审 403）；仅草稿可改正文，待审核需先撤回；已发布条目改「有效期」立即同步检索元数据、不重算向量；失效日期早于今天会自动下架；待审核版本调整有效期请先撤回（409）。
- **RAG 检索口径**：`RAG_MIN_SCORE=0.55`；语义兜底只在规则未命中主题或主题下无已发布资料时触发；收费/时限/电话/余额/审批进度等细节一律 `NO_EVIDENCE` 不交模型；RAG 不可用时后端降级为 `NO_EVIDENCE`，不崩、不编造引用；检索实时过滤有效期（`valid_from <= 今天` 且 `valid_to` 为空或 `>= 今天`）。
- **基础设施**：`campus-pg` 为 Docker 容器 `pgvector/pgvector:pg16`，端口 5433（勿与 5432 本机 PostgreSQL 14 冲突）；Ollama 在 127.0.0.1:11434，模型 `qwen2.5:7b-instruct-q4_K_M` + `bge-m3`；RAG 8011、后端 18081、前端 5174。拉镜像用 `docker.m.daocloud.io/` 前缀。
- **参考文档约定**：RAG 版本号 `ref-<sha1(相对路径)[:16]>`；管理端条目编号 `REF-0001`…`REF-1213`，分类「学校规章」，编辑人「学校规章导入」；入口文件 `docs/reference/`；文本抽取结果在 `.local/reference-text.jsonl`（仅用于入库，不入 git）。
- **编码/脚本**：含中文的 `.ps1` 必须 UTF-8 带 BOM（PowerShell 5.1 否则乱码）；执行本地脚本用 `powershell.exe -NoProfile -ExecutionPolicy Bypass -File <脚本>`（未签名脚本直接运行会被拒绝）。
- **Git**：使用 `C:\Program Files\Git\cmd\git.exe`（不在 PATH）；提交信息沿用 conventional commits；推送后确认 `git log origin/main` 与本地一致。`.local/` 永不上传。

## ④ 决策记录

- **真实校规语料以知识条目形式进后端 H2，再同步进 RAG**：管理端能看见、能改有效期/下架/审计，检索条件统一以数据库有效期为准；备选「只入 RAG 不管管理端」被否，因为用户要求管理员能看到并编辑这 1000+ 文档。
- **有效期变更采用 RAG 元数据补丁而非重嵌入**：`rag/src/rag/store.py` 的 `_fingerprint` 只算内容（versionId + 分块参数 + 正文），日期/分类/标题变更走 `UPDATE` 元数据并返回 `skipped=True`；放弃「改日期就重算全部向量」——1213 篇重嵌入耗时且无必要。
- **1213 篇抽取用 Word COM 批量导出**（`.local/reference-text.jsonl`），5 篇 COM 打不开的改用后端 POI 上传接口补齐；放弃纯 python 方案，因老 `.doc` 无可靠解析库；也放弃手工逐篇处理。
- **文件上传进知识条目用 Apache POI（`.docx`/`.doc`）+ 纯文本（`.md`）**，标题从文档标题或文件名推导；前端导入只返回 `{filename,title,body,charCount}` 不直接落库，用户确认后保存草稿。
- **`docs/reference/` 全量提交进 git**（130MB）：满足“上传远端”和可复现；`.local/reference-text.jsonl` 等派生物继续忽略。
- **清理种子知识而非保留**：把 `data.sql` 里的 4 条教学知识删掉、把硬编码 `DemoGuides` 挪到测试夹具（`DemoGuideFixtures` + `EmptyPublishedGuides`），避免生产启动又把教学示例写回；没有采用“给种子改状态/删除时保留审计”的折中。
- **“选择文件无反应”不改代码**：验证为自动化浏览器窗口拦截了系统文件选择框（CDP fileChooser 模式），不是页面缺陷；关闭自动化窗口并在其内用文件注入验证了导入流程。若以后要支持自动化测试，可在测试里用 fileChooser API 注入文件。

### 试过并放弃的路

- 在 PowerShell 5.1 下用无 BOM 的 `.ps1` 抽取脚本 —— 中文参数变乱码，改为带 BOM 保存。
- 用后端 `RagBootstrap` 的启动入库做日期更新（旧逻辑每次启动全量重新嵌入）—— 改为元数据指纹短路，启动入库变成「未变 1213」。
- 通过改运行中进程的静态文件/只改前端不重启后端来修概览 404 —— 实际是旧后端进程没加载新控制器，必须重启。
- 用纯 `curl` + 端口探测定位前端构建结果 —— 最终以浏览器实际操作为准（自动化浏览器 vs 用户 Edge 区别）。

## ⑤ 风险与未验证猜想

> 以下内容不得被当作既定结论：

- 后端 `mvn test`（72 个用例）、RAG `pytest`（17 个）、前端 `pnpm build` 均通过，但**没有人工复核**；真实学生问答在 1213 篇语料上的准确性只做了少量样例抽查。
- 召回率测试的 35 条查询由现有文档标题构造，存在主观标注偏差，Hit@5 100% 不能代表真实提问分布；Top-1 57.1% 说明排序质量一般。
- 1213 篇条目的有效期统一填为 2026-01-01 → 长期（演示值），**未按每篇文件真实发布/废止日期校订**，过期文件仍可能被检索到。
- RAG 健康检查显示 30657 切片为归档时计数；重启后若文档/日期变化以 `/api/health` 为准。
- `docs/reference/` 130MB 二进制进入 git 后仓库 clone 速度与 GitHub 体积上限影响未观察。
- 自动化测试浏览器（browser lane）与用户 Edge 同标题「校园事务服务台」，用户可能仍误点；已关闭该窗口，若再次出现先确认窗口标题带「和另外 1 个页面」。
- 用户测试中发现但尚未由用户确认通过的项：管理端搜索/分页、有效期弹窗、Word 上传（仅自动化验证过）；待用户在自己的 Edge 上实测。

## 目录索引

- `01_今日成果与技术细节.md` — 今日各交付物的实现要点、接口与数据流、召回评估方法与指标，需要继续改代码或复现时看它。
- `02_踩坑与排障记录.md` — 今天遇到的全部故障/误判、根因与修复方式，再次遇到同类问题先看它。
- `03_待办与验收清单.md` — 账号、端口、启动/自检命令、复现入口与待人工复核项，接手或演示前看它。
