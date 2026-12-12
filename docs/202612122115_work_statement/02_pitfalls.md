# 踩坑记录（02_pitfalls.md）

本文件记录：今天实际踩过、值得复用的坑与规避方法。

## 1. Docker Desktop 打不开 / 引擎起不来

- 现象：双击没反应、托盘无图标；日志 `%LOCALAPPDATA%\Docker\log\host\electron-errd-<date>.log` 有错误弹窗痕迹；`docker info` 永远空。
- 根因：为了加镜像源直接改了 `%USERPROFILE%\.docker\daemon.json`，PowerShell 写出 **UTF-8 BOM**，Docker 解析 JSON 失败 → 引擎直接退出。
- 规避：
  ```powershell
  $p = "$env:USERPROFILE\.docker\daemon.json"
  [System.IO.File]::WriteAllText($p, $json, (New-Object System.Text.UTF8Encoding($false)))
  ```
  确认无 BOM：`(Get-Content $p -Encoding Byte -TotalCount 3) -join ','` 不应是 `239,187,191`。
- 拉起顺序：`Stop-Process -Name 'Docker Desktop','com.docker.backend' -Force` → `Start-Process <Docker Desktop.exe>` → 等 20~30 秒 → `docker info`。

## 2. 国内拉镜像

- 不改 daemon 配置，直接带前缀拉再打 tag：
  ```powershell
  docker pull docker.m.daocloud.io/pgvector/pgvector:pg16
  docker tag docker.m.daocloud.io/pgvector/pgvector:pg16 pgvector/pgvector:pg16
  ```
  实测 17 秒完成；1ms.run / xuanyuan.me / hub.rat.dev 可作备选。

## 3. 端口冲突

- 本机 5432 已被另一套 PostgreSQL 14 占用，pgvector 容器必须用 **5433**（`-p 5433:5432`）。
- 容器库/账号是 `campus/campus/campus`，不是默认 `postgres`；`psql -U postgres` 会报 role 不存在。

## 4. GitHub 连接失败（今天多次）

- 现象：`fatal: unable to access 'https://github.com/...': Failed to connect to github.com port 443: Could not connect to server`，`Test-NetConnection github.com -Port 443` 返回 False；本机无代理端口（7890/7897 均不通）。
- 处理：等网络/加速器恢复后重试 `git push origin main`；本地提交不会丢。
- 沙箱内经验（历史）：`git.exe` 全路径 + `http.sslBackend=openssl` + 自签 CA bundle + 凭据管理器 `gho_` token 走 `http.extraheader`，curl/node 直连 TLS 均失败。

## 5. H2 文件库与会话（容易误判成“数据丢了”）

- 现象：重启后端后学生会话失效、回到登录页；从别的目录启动后端时，运营台里手工建的条目“看起来没了”。
- 原因：`spring.datasource.url=jdbc:h2:file:./data/campus-desk` 是**文件库**（不是内存库），`./data` 相对启动目录；会话（`HttpSession`）在内存，重启必然重新登录。
- 规避：始终用仓库根的 `.\dev.ps1 backend` 启动（它会 `Push-Location backend`），或手动 `cd backend` 后再 `mvn spring-boot:run`；清库 = 删 `backend/data/`；同一库文件只允许一个进程打开，后端未停就再起会报锁文件错误。

## 6. 中文乱码排查

- PowerShell 5.1 `Out-String` / 管道会把 UTF-8 输出按 ANSI 解释，看到“鏍″洯”不代表数据坏了。
- 验证方式：`curl.exe -s ... -o file.json` 后用 `Get-Content file.json -Encoding UTF8 | ConvertFrom-Json` 读，或直接读文件。

## 7. pnpm 忽略 esbuild 构建脚本

- `pnpm install` 提示 `Ignored build scripts: esbuild@0.21.5`，但 vite 仍能启动（平台二进制包已下载）；若启动报 esbuild 缺失，执行 `pnpm approve-builds` 选 esbuild。

## 8. 运营台 UI 与后端协议

- 版本列表接口新增 `submitter` 字段（最近一次“提交审核”的操作人）；前端据此判断是否本人提交，避免出现“能点但必 403”的按钮。
- 后端 `Actor` 兼容旧角色名（EDITOR/REVIEWER/ADMIN 均视为 STAFF），避免用户 localStorage 旧会话失效。
