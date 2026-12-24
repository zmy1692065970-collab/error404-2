# 用本机 Microsoft Word 把 docs/reference 下的 .doc / .docx 批量提取为纯文本 JSONL。
# 输出: .local/reference-text.jsonl，每行 {"path","title","text"}；已存在的 path 会自动跳过，可断点续跑。
param(
    [string]$Source = 'docs/reference',
    [string]$Out = '.local/reference-text.jsonl',
    [string]$Log = '.local/reference-extract.log'
)
$ErrorActionPreference = 'Continue'
$root = Split-Path -Parent $PSScriptRoot
$sourceDir = Join-Path $root $Source
$outPath = Join-Path $root $Out
$logPath = Join-Path $root $Log
New-Item -ItemType Directory -Force -Path (Split-Path $outPath) | Out-Null
$utf8 = New-Object System.Text.UTF8Encoding($false)

$done = [System.Collections.Generic.HashSet[string]]::new()
if (Test-Path $outPath) {
    Get-Content $outPath -Encoding UTF8 | ForEach-Object {
        try { $o = $_ | ConvertFrom-Json; if ($o.path) { [void]$done.Add([string]$o.path) } } catch {}
    }
}

$files = Get-ChildItem $sourceDir -Recurse -File |
    Where-Object { $_.Extension -in '.doc', '.docx' } |
    Sort-Object FullName

$word = New-Object -ComObject Word.Application
$word.Visible = $false
$word.DisplayAlerts = 0
$processed = 0
try {
    foreach ($f in $files) {
        $rel = $f.FullName.Substring($sourceDir.Length).TrimStart('\').Replace('\', '/')
        if ($done.Contains($rel)) { continue }
        try {
            $doc = $word.Documents.Open($f.FullName, $false, $true, $false)
            $text = $doc.Range().Text
            $doc.Close($false)
            $text = $text -replace "`r`n", "`n" -replace "`r", "`n"
            $text = $text -replace "`a", "`t" -replace "`v", "`n" -replace "`f", "`n`n"
            $text = $text -replace "[\x00-\x08\x0b\x0e-\x1f]", ""
            $text = ($text -split "`n" | ForEach-Object { $_.Trim() }) -join "`n"
            $text = $text -replace "`n{3,}", "`n`n"
            $text = $text.Trim()
            if ($text.Length -ge 20) {
                $obj = [ordered]@{ path = $rel; title = [System.IO.Path]::GetFileNameWithoutExtension($f.Name); text = $text }
                [System.IO.File]::AppendAllText($outPath, ($obj | ConvertTo-Json -Compress -Depth 3) + "`n", $utf8)
            }
        } catch {
            [System.IO.File]::AppendAllText($logPath, "$rel ERROR $($_.Exception.Message)`n", $utf8)
        }
        $processed++
        if ($processed % 25 -eq 0) {
            [System.IO.File]::AppendAllText($logPath, "$(Get-Date -Format o) processed=$processed remaining=$($files.Count - $done.Count - $processed)`n", $utf8)
        }
    }
} finally {
    $word.Quit()
    [System.Runtime.InteropServices.Marshal]::ReleaseComObject($word) | Out-Null
}
[System.IO.File]::AppendAllText($logPath, "$(Get-Date -Format o) DONE processed=$processed`n", $utf8)
