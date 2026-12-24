param(
    [Parameter(Mandatory)][ValidateSet('backend', 'frontend', 'rag', 'verify', 'e2e')][string]$Service,
    [Parameter(ValueFromRemainingArguments = $true)][string[]]$Rest = @()
)
# 用法：.\dev.ps1 backend|frontend|rag 启动服务；.\dev.ps1 verify 跑全部测试与构建；.\dev.ps1 e2e 跑端到端冒烟
$ErrorActionPreference = 'Stop'
if ($Service -eq 'verify') {
    & (Join-Path $PSScriptRoot 'scripts\verify.ps1') @Rest
    exit $LASTEXITCODE
}
if ($Service -eq 'e2e') {
    & (Join-Path $PSScriptRoot 'scripts\e2e.ps1') @Rest
    exit $LASTEXITCODE
}
Push-Location (Join-Path $PSScriptRoot $Service)
try {
    if ($Service -eq 'backend') {
        mvn.cmd spring-boot:run
    } elseif ($Service -eq 'rag') {
        # RAG 侧车：需要本机 Ollama + campus-pg 容器（见 rag/README.md）
        uv run rag
    } else {
        pnpm.cmd install --frozen-lockfile
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
        pnpm.cmd dev
    }
    exit $LASTEXITCODE
} finally {
    Pop-Location
}
