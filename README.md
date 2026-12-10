# 校园事务问答智能客服系统

四人课程项目的开发起点。Vue 3 工作台通过 Vite 代理访问 Spring Boot，后端实际查询 H2 后返回连接状态。当前仅实现环境检查。登录、业务问答、知识审核与人工咨询留给后续迭代。

## 本地运行

准备 JDK 17、Maven 3.9+、Node.js 20+ 和 pnpm 9。在仓库根目录打开两个 PowerShell 终端，分别执行以下命令。


```powershell
.\dev.ps1 backend
```

```powershell
.\dev.ps1 frontend
```

浏览器打开 `http://127.0.0.1:5174`，工作台应显示“已连接后端和 H2”。后端监听 18081，两个终端分别按 Ctrl+C 停止。H2 使用内存模式，重启后数据清空。首次运行需要联网下载依赖。

在 macOS 或 Linux 上，可在 `backend/` 执行 `mvn spring-boot:run`，在 `frontend/` 依次执行 `pnpm install --frozen-lockfile` 和 `pnpm dev`。

## 四人分工建议

后端根包为 `backend/src/main/java/com/campus/desk/`，前端模块位于 `frontend/src/modules/`。每人负责同名目录中的页面、服务和相应测试。

| 成员 | 模块 | 第一项工作 | 给队友的接口 |
| --- | --- | --- | --- |
| A | platform 平台与权限 | 建立本地登录和身份检查，区分学生、客服和知识维护角色 | 向各模块提供当前用户、角色与授权部门 |
| B | chat 学生问答 | 从一条已发布的示例资料生成带来源和版本的回答 | 从 C 获取证据，无依据时展示 D 的咨询入口 |
| C | knowledge 知识审核 | 建立草稿、提交审核、由另一账户批准发布的流程 | 向 B 返回有效版本、来源、正文及适用范围 |
| D | tickets 人工咨询 | 实现学生确认共享后提交、所属部门受理、学生确认关闭 | 接收学生确认的摘要和目标部门 |

四个模块共用一个后端进程。每个模块维护自己的数据写入，跨模块通过服务方法交换数据。第一轮可先约定身份、证据、工单提交的数据结构，再各自在模块分支实现，用一次联调串起“有效资料回答”和“无依据转人工”两个场景。

## 接口与验证

目前的可调用接口为 `GET /api/v1/health`。数据库查询成功时返回 HTTP 200 和 `{"database":"UP"}`，查询失败时返回 HTTP 503 和 `{"database":"DOWN"}`。页面上的“重新检查”会再次请求接口。

后端在 `backend/` 执行 `mvn test`。前端在 `frontend/` 执行 `pnpm install --frozen-lockfile` 后执行 `pnpm build`。
