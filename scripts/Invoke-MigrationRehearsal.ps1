param(
    [switch]$Run,
    [string]$BuildDirectory = 'target/p0-build',
    [string]$MavenRepository = (Join-Path $env:USERPROFILE '.m2\repository')
)
$ErrorActionPreference = 'Stop'
if (!$Run) { throw 'Pass -Run to create NEW local test schemas. The configured source is read-only; schemas are never dropped or reused.' }
$api = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\sporthub-api'))
$output = [IO.Path]::GetFullPath((Join-Path $api $BuildDirectory))
if (!$output.StartsWith($api + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
    throw 'BuildDirectory must stay inside sporthub-api.'
}
Push-Location -LiteralPath $api
try {
    & mvn -o "-Dmaven.repo.local=$MavenRepository" "-Dsporthub.build.directory=$BuildDirectory" test `
        '-Dspring.config.import=' '-Dtest=MigrationPrepareMysqlTest' `
        '-Dsporthub.migration.prepare=true' '-Dsporthub.migration.rehearsal=true'
    if ($LASTEXITCODE -ne 0) { throw 'Migration rehearsal failed. Inspect the private logs and leave partial schemas for diagnosis; never run repair/clean blindly.' }
} finally { Pop-Location }
