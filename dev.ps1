param([Parameter(Mandatory)][ValidateSet('backend','frontend')][string]$Service)
$ErrorActionPreference = 'Stop'
Push-Location (Join-Path $PSScriptRoot $Service)
try {
    if ($Service -eq 'backend') {
        mvn.cmd spring-boot:run
    } else {
        pnpm.cmd install --frozen-lockfile
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
        pnpm.cmd dev
    }
    exit $LASTEXITCODE
} finally {
    Pop-Location
}
