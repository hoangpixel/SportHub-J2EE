param([switch]$CompileOnly)
$ErrorActionPreference = 'Stop'
$stage = $null
try {
. (Join-Path $PSScriptRoot 'CompilerGate.ps1')
$workspace = (Resolve-Path (Join-Path $PSScriptRoot '../../../../..')).Path
if ((Split-Path $workspace -Leaf) -ne 'SportHub-J2EE-net-rank-parity') { throw 'Wrong worktree' }
$branch = & git -C $workspace branch --show-current
if ($LASTEXITCODE -ne 0 -or $branch -ne 'feat/net-rank-parity') { throw 'Wrong branch' }
$repo = Join-Path $workspace '.audit-local/j1-maven-repository'
$dependencies = @(
 'org/flywaydb/flyway-core/9.22.3/flyway-core-9.22.3.jar',
 'org/flywaydb/flyway-mysql/9.22.3/flyway-mysql-9.22.3.jar',
 'com/mysql/mysql-connector-j/8.3.0/mysql-connector-j-8.3.0.jar',
 'com/google/code/gson/gson/2.10.1/gson-2.10.1.jar',
 'com/fasterxml/jackson/core/jackson-core/2.15.4/jackson-core-2.15.4.jar',
 'com/fasterxml/jackson/core/jackson-annotations/2.15.4/jackson-annotations-2.15.4.jar',
 'com/fasterxml/jackson/core/jackson-databind/2.15.4/jackson-databind-2.15.4.jar',
 'com/fasterxml/jackson/dataformat/jackson-dataformat-toml/2.15.4/jackson-dataformat-toml-2.15.4.jar'
)
$jars = foreach ($relative in $dependencies) {
 $jar = Join-Path $repo $relative
 if (!(Test-Path -LiteralPath $jar)) { throw "Missing dependency: $relative; STOP, do not substitute versions" }
 $jar
}
$stage = Join-Path $workspace ('.audit-local/owner-v4-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $stage | Out-Null
$migrations = Join-Path $stage 'migrations'
New-Item -ItemType Directory -Path $migrations | Out-Null
$names = @('V1__core_schema.sql','V2__password_reset.sql','V3__venue_court_schedule.sql','V4__court_reservations.sql')
foreach ($name in $names) {
 Copy-Item -LiteralPath (Join-Path $workspace "sporthub-api/src/main/resources/db/migration/$name") -Destination $migrations
}
$cp = $jars -join [IO.Path]::PathSeparator
# Compile only this independent launcher; capture both streams before evaluating the gate.
$candidates = @(Get-Command javac -CommandType Application -All -ErrorAction SilentlyContinue | ForEach-Object { $_.Source })
[IO.File]::WriteAllText((Join-Path $stage 'jdk-candidates.log'), ($candidates -join "`n"))
$jdk = Resolve-LauncherJdk -HomePath $env:JAVA_HOME -CandidatePaths $candidates
[IO.File]::WriteAllText((Join-Path $stage 'jdk-resolution.log'), "JDK=$($jdk.Home)`nReleaseVersion=$($jdk.Version)`njavac=$($jdk.Javac)`njavap=$($jdk.Javap)`njava=$($jdk.Java)")
$javac = $jdk.Javac
$javap = $jdk.Javap
$compiled = Invoke-CompilerGateTool -Executable $javac -ToolArguments @('-proc:none','-cp',$cp,'-d',$stage,(Join-Path $PSScriptRoot 'OwnerFlywayV4.java')) -LogPrefix (Join-Path $stage 'javac')
Assert-CompilerGateDiagnostics -Code $compiled.ExitCode -Stdout $compiled.Stdout -Stderr $compiled.Stderr
# Current source declares exactly one class, with no nested/anonymous companion classes.
$classes = @(Get-ChildItem -LiteralPath $stage -Filter '*.class' -File -Recurse)
if ($classes.Count -ne 1 -or $classes[0].Name -ne 'OwnerFlywayV4.class') { throw 'Unexpected or incomplete class output' }
$verified = Invoke-CompilerGateTool -Executable $javap -ToolArguments @('-p','-s','-c','-classpath',$stage,'OwnerFlywayV4') -LogPrefix (Join-Path $stage 'javap')
Assert-CompilerGateBytecode -ClassFile (Join-Path $stage 'OwnerFlywayV4.class') -JavapCode $verified.ExitCode -JavapStdout $verified.Stdout -JavapStderr $verified.Stderr
Write-Host "COMPILE_GATE=PASS; evidence directory=$stage"
if ($CompileOnly) { Write-Host 'COMPILE_ONLY_EXIT=0; database NOT contacted'; exit 0 }
# Sole runtime invocation; unreachable unless every compile and bytecode check passes.
& $jdk.Java -cp ($stage + [IO.Path]::PathSeparator + $cp) OwnerFlywayV4 $migrations
$result = $LASTEXITCODE
Write-Host "OWNER_FLYWAY_EXIT=$result; evidence directory=$stage"
exit $result
} catch {
 if ($stage -and (Test-Path -LiteralPath $stage)) {
  [IO.File]::WriteAllText((Join-Path $stage 'gate-failure.log'), [string]$_)
 }
 Write-Error "Compile/launcher preparation failed; STOP. Evidence=$stage" -ErrorAction Continue
 exit 1
}
