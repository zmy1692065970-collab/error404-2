param([switch]$SkipRag, [switch]$KeepServices)
# 一键端到端冒烟：自动拉起缺失的后端/前端/RAG 服务，跑完 scripts/e2e_smoke.py 后停止本次启动的进程。
# 用法：.\dev.ps1 e2e ；或 .\scripts\e2e.ps1 [-SkipRag] [-KeepServices]
# 说明：RAG 需要 Docker 容器 campus-pg（5433）与 Ollama；缺失时自动跳过 RAG 检查，规则问答/知识/工单仍完整验证。
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$scripts = Join-Path $root 'scripts'
$logDir = Join-Path $root '.local\e2e'
New-Item -ItemType Directory -Force $logDir | Out-Null
$started = @()

function Test-PortListening([int]$port) {
    return (Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue) -ne $null
}

function Wait-Ready([string]$name, [int]$port, [string]$url, [int]$seconds) {
    $deadline = (Get-Date).AddSeconds($seconds)
    while ((Get-Date) -lt $deadline) {
        if (Test-PortListening $port) {
            try {
                $resp = Invoke-WebRequest -Uri $url -UseBasicParsing -TimeoutSec 5
                if ($resp.StatusCode -eq 200) { return $true }
            } catch { }
        }
        Start-Sleep -Seconds 2
    }
    return $false
}

function Start-Service-Process([string]$name, [string]$file, [string[]]$arguments, [string]$workdir) {
    $out = Join-Path $logDir "$name.out.log"
    $err = Join-Path $logDir "$name.err.log"
    $p = Start-Process -FilePath $file -ArgumentList $arguments -WorkingDirectory $workdir -PassThru -WindowStyle Hidden -RedirectStandardOutput $out -RedirectStandardError $err
    $script:started += [pscustomobject]@{ Name = $name; Process = $p }
    Write-Host "已启动 $name (PID $($p.Id))，日志: $out / $err"
}

function Resolve-Tool([string]$name, [string]$fallback) {
    $cmd = Get-Command $name -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    if ($fallback -and (Test-Path $fallback)) { return $fallback }
    return $null
}

# ---- 后端 18081 ----
if (-not (Test-PortListening 18081)) {
    if (-not $env:JAVA_HOME -and (Test-Path 'C:\Program Files\Java\jdk-17')) { $env:JAVA_HOME = 'C:\Program Files\Java\jdk-17' }
    $mvn = Resolve-Tool 'mvn.cmd' 'C:\Program Files\apache-maven-3.9.16\bin\mvn.cmd'
    if (-not $mvn) { throw '找不到 mvn.cmd，无法启动后端' }
    Start-Service-Process 'backend' $mvn @('spring-boot:run') (Join-Path $root 'backend')
    if (-not (Wait-Ready 'backend' 18081 'http://127.0.0.1:18081/api/v1/health' 180)) { throw '后端 180 秒内未就绪，请查看 .local/e2e/backend.*.log' }
    Write-Host '后端已就绪'
} else {
    Write-Host '后端已在运行（18081）'
}

# ---- 前端 5174 ----
if (-not (Test-PortListening 5174)) {
    $pnpm = Resolve-Tool 'pnpm.cmd' $null
    if (-not $pnpm) { throw '找不到 pnpm.cmd，无法启动前端' }
    if (-not (Test-Path (Join-Path $root 'frontend\node_modules'))) {
        Push-Location (Join-Path $root 'frontend'); try { & $pnpm install --frozen-lockfile } finally { Pop-Location }
    }
    Start-Service-Process 'frontend' $pnpm @('dev') (Join-Path $root 'frontend')
    if (-not (Wait-Ready 'frontend' 5174 'http://127.0.0.1:5174/' 90)) { throw '前端 90 秒内未就绪，请查看 .local/e2e/frontend.*.log' }
    Write-Host '前端已就绪'
} else {
    Write-Host '前端已在运行（5174）'
}

# ---- RAG 8011（可选） ----
$skipRagFinal = $SkipRag.IsPresent
if (-not $skipRagFinal -and -not (Test-PortListening 8011)) {
    $uv = Resolve-Tool 'uv' $null
    $docker = Resolve-Tool 'docker' $null
    if ($uv) {
        if ($docker) {
            try { & $docker start campus-pg 2>$null | Out-Null } catch { }
        }
        Start-Service-Process 'rag' $uv @('run', 'rag') (Join-Path $root 'rag')
        if (-not (Wait-Ready 'rag' 8011 'http://127.0.0.1:8011/health' 120)) {
            Write-Host 'RAG 未能在 120 秒内就绪，本次跳过 RAG 检查' -ForegroundColor Yellow
            $skipRagFinal = $true
        } else {
            Write-Host 'RAG 已就绪'
        }
    } else {
        Write-Host '未安装 uv，跳过 RAG 启动与检查' -ForegroundColor Yellow
        $skipRagFinal = $true
    }
}

# ---- 运行冒烟脚本 ----
$python = Join-Path $root 'rag\.venv\Scripts\python.exe'
if (-not (Test-Path $python)) { $python = (Resolve-Tool 'python' $null) }
if (-not $python) { $python = (Resolve-Tool 'py' $null) }
if (-not $python) { throw '找不到 Python，无法运行 scripts/e2e_smoke.py' }

$oldSkip = $env:SKIP_RAG
if ($skipRagFinal) { $env:SKIP_RAG = '1' } else { Remove-Item Env:SKIP_RAG -ErrorAction SilentlyContinue }
$pushLocation = $false
try {
    if (Test-Path $python) { Push-Location $root; $pushLocation = $true; & $python (Join-Path $scripts 'e2e_smoke.py') } else { & $python (Join-Path $root 'scripts\e2e_smoke.py') }
    $smokeExit = $LASTEXITCODE
} finally {
    if ($pushLocation) { Pop-Location }
    if ($oldSkip) { $env:SKIP_RAG = $oldSkip } else { Remove-Item Env:SKIP_RAG -ErrorAction SilentlyContinue }
    if (-not $KeepServices) {
        foreach ($s in $started) {
            try {
                & taskkill /PID $s.Process.Id /T /F 2>$null | Out-Null
                Write-Host "已停止 $($s.Name) (PID $($s.Process.Id))"
            } catch { }
        }
    } else {
        Write-Host "KeepServices：服务保持运行（$($started.Name -join ', ')）"
    }
}

exit $smokeExit
