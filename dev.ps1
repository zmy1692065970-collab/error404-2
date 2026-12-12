param([Parameter(Mandatory)][ValidateSet('backend','frontend','rag')][string]$Service)
$ErrorActionPreference = 'Stop'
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
