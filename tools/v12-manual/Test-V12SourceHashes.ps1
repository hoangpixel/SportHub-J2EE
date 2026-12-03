[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
$repoPath = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$manifest = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'source-sha256.json') -Raw | ConvertFrom-Json
if (@($manifest.PSObject.Properties).Count -ne 12) { throw 'Expected exactly twelve approved SQL resources' }
foreach ($item in $manifest.PSObject.Properties) {
    $sourcePath = Join-Path $repoPath $item.Name
    if ((Get-FileHash -LiteralPath $sourcePath -Algorithm SHA256).Hash.ToLowerInvariant() -cne $item.Value) { throw "SQL source identity mismatch: $($item.Name)" }
}
Write-Output 'MANUAL_V12_TWELVE_SOURCE_HASHES_PASS'
