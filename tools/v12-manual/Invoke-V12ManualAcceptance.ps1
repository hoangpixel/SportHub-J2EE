[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateSet('PREFLIGHT','INSTALL_V11','VERIFY_V11','UPGRADE_V12','VERIFY_V12','ACCEPT')][string]$Operation,
    [Parameter(Mandatory)][ValidateSet('ACK_SANDBOX_ONLY_V12_ACCEPTANCE_WRITES')][string]$Consent,
    [Parameter(Mandatory)][ValidateSet('sporthub_dev_v12_manual_sandbox')][string]$Schema,
    [Parameter(Mandatory)][ValidatePattern('^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$')][string]$ServerUuid,
    [Parameter(Mandatory)][ValidateRange(1,65535)][int]$Port,
    [Parameter(Mandatory)][ValidatePattern('^v12_manual_migrator@(localhost|127\.0\.0\.1|%)$')][string]$MigratorPrincipal,
    [Parameter(Mandatory)][ValidatePattern('^v12_manual_runtime@(localhost|127\.0\.0\.1|%)$')][string]$RuntimePrincipal,
    [Parameter(Mandatory)][ValidateSet('dbec84379c95e16639522e35dd4f6529e74a795d404c9440d0ecbd604f8a91da')][string]$V12Sha256
)
$ErrorActionPreference = 'Stop'
$repoPath = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
. (Join-Path $PSScriptRoot 'Invoke-MavenProcess.ps1')
& (Join-Path $PSScriptRoot 'Test-V12SourceHashes.ps1')
$privateKeys = @('SPORTHUB_V12_MANUAL_MIGRATOR_PASSWORD','SPORTHUB_V12_MANUAL_RUNTIME_PASSWORD')
foreach ($key in $privateKeys) {
    if ([Environment]::GetEnvironmentVariable($key, 'Process')) { throw 'Do not reuse pre-existing manual credential environment; use the private prompts' }
}
$secrets = @()
try {
    foreach ($key in $privateKeys) {
        $privateValue = Read-Host -Prompt "Private password for $($key.Replace('SPORTHUB_V12_MANUAL_','').Replace('_PASSWORD',''))" -AsSecureString
        $secrets += $privateValue
        $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($privateValue)
        try { [Environment]::SetEnvironmentVariable($key,[Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer),'Process') }
        finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer) }
    }
    $testClass = if ($Operation -eq 'ACCEPT') { 'V12ManualMysqlAcceptanceTest' } else { 'V12ManualMysqlOperationTest' }
    $freshBuild=Join-Path $repoPath ('.audit-local/v12-manual-builds/'+[Guid]::NewGuid().ToString('N'))
    if(Test-Path -LiteralPath $freshBuild){throw 'FRESH_MAVEN_OUTPUT_ALREADY_EXISTS'}
    $arguments = @('-o',"-Dsporthub.build.directory=$freshBuild",'-Dmaven.compiler.useIncrementalCompilation=false',"-Dtest=$testClass","-Dsporthub.v12.manual.operation=$Operation","-Dsporthub.v12.manual.consent=$Consent",
        "-Dsporthub.v12.manual.schema=$Schema","-Dsporthub.v12.manual.server-uuid=$ServerUuid","-Dsporthub.v12.manual.port=$Port",
        "-Dsporthub.v12.manual.migrator-principal=$MigratorPrincipal","-Dsporthub.v12.manual.runtime-principal=$RuntimePrincipal",
        "-Dsporthub.v12.manual.sha256=$V12Sha256",'test')
    $evidenceDirectory = Join-Path $repoPath '.audit-local/v12-manual-execution'
    New-Item -ItemType Directory -Force -Path $evidenceDirectory | Out-Null
    $log = Join-Path $evidenceDirectory ("{0}-{1}.log" -f (Get-Date -Format 'yyyyMMdd-HHmmss-fff'),$Operation)
    Push-Location (Join-Path $repoPath 'sporthub-api')
    try {
        # Passwords are private child-process environment only, never Maven arguments/system properties.
        $maven=(Get-Command mvn.cmd -CommandType Application -ErrorAction Stop).Source
        $result=Invoke-V12MavenProcess -Executable $maven -Arguments $arguments -Log $log -WorkingDirectory (Get-Location).Path
        if ($result -ne 0) { throw "MANUAL_V12_STOP_WITHOUT_RETRY: Maven exit $result. Review sanitized evidence at $log. No retry/repair/cleanup is performed." }
        Write-Output "MANUAL_V12_OPERATION_COMPLETED: $Operation. Verify the exact Surefire counts and completion marker. Evidence: $log"
    } finally { Pop-Location }
} finally {
    foreach ($key in $privateKeys) { [Environment]::SetEnvironmentVariable($key,$null,'Process') }
    foreach ($privateValue in $secrets) { $privateValue.Dispose() }
}
