$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot 'Invoke-MavenProcess.ps1')
$testPath=Join-Path ([IO.Path]::GetTempPath()) ('SportHub-maven-exit-'+[Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $testPath | Out-Null
$fake=Join-Path $testPath 'fake-maven.cmd'
@'
@echo off
if "%~1"=="failure" (
echo BUILD FAILURE
echo synthetic stderr 1>&2
exit /b 7
)
echo BUILD SUCCESS
exit /b 0
'@ | Set-Content -LiteralPath $fake -Encoding ascii
foreach($case in @(@{argument='success';expected=0},@{argument='failure';expected=7})){
    $log=Join-Path $testPath ($case.argument+'.log')
    $result=Invoke-V12MavenProcess -Executable $fake -Arguments @($case.argument) -Log $log -WorkingDirectory $testPath
    if($result -ne $case.expected -or [IO.File]::ReadAllText("$log.exit").Trim() -ne [string]$case.expected){throw 'NATIVE_EXIT_REGRESSION'}
    if($case.expected -ne 0 -and (Get-Content -LiteralPath $log -Raw) -notmatch 'BUILD FAILURE'){throw 'FAILURE_LOG_LOST'}
}
Write-Output 'MAVEN_PROCESS_SUCCESS0_FAILURE7_AND_STDERR_CAPTURE_PASS'
Write-Output "Retained synthetic evidence: $testPath"
