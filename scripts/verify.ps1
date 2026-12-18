param([ValidateSet('all', 'backend', 'frontend', 'rag')][string]$Only = 'all')
# 一键回归：后端 mvn test / 前端 pnpm build / RAG uv run pytest
# 用法：.\dev.ps1 verify ；或 .\scripts\verify.ps1 -Only backend
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$script:failed = @()

function Resolve-Tool([string]$name, [string]$fallback) {
    $cmd = Get-Command $name -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    if ($fallback -and (Test-Path $fallback)) { return $fallback }
    throw "找不到命令 $name，请先安装并在 PATH 中可用"
}

function Invoke-Step([string]$title, [string]$workdir, [string]$file, [string[]]$arguments) {
    Write-Host "`n==== $title ====" -ForegroundColor Cyan
    Push-Location $workdir
    try {
        & $file @arguments
        $code = $LASTEXITCODE
    } finally {
        Pop-Location
    }
    if ($code -ne 0) {
        $script:failed += "$title (exit $code)"
        Write-Host "FAIL  $title" -ForegroundColor Red
    } else {
        Write-Host "PASS  $title" -ForegroundColor Green
    }
}

if ($Only -in @('all', 'backend')) {
    if (-not $env:JAVA_HOME -and (Test-Path 'C:\Program Files\Java\jdk-17')) { $env:JAVA_HOME = 'C:\Program Files\Java\jdk-17' }
    $mvn = Resolve-Tool 'mvn.cmd' 'C:\Program Files\apache-maven-3.9.16\bin\mvn.cmd'
    Invoke-Step '后端测试（mvn test）' (Join-Path $root 'backend') $mvn @('test')
}

if ($Only -in @('all', 'frontend')) {
    $pnpm = Resolve-Tool 'pnpm.cmd' $null
    Invoke-Step '前端依赖（pnpm install --frozen-lockfile）' (Join-Path $root 'frontend') $pnpm @('install', '--frozen-lockfile')
    Invoke-Step '前端构建（pnpm build）' (Join-Path $root 'frontend') $pnpm @('build')
}

if ($Only -in @('all', 'rag')) {
    $uv = Resolve-Tool 'uv' $null
    Invoke-Step 'RAG 依赖同步（uv sync）' (Join-Path $root 'rag') $uv @('sync')
    Invoke-Step 'RAG 测试（uv run pytest）' (Join-Path $root 'rag') $uv @('run', 'pytest', '-q')
}

Write-Host ''
if ($script:failed.Count -gt 0) {
    Write-Host "验证失败：$($script:failed -join '；')" -ForegroundColor Red
    exit 1
}
Write-Host '全部验证通过' -ForegroundColor Green
exit 0
