# Synthetic gate tests only. Does not run Run-V4, javac, Java, Flyway or JDBC.
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'CompilerGate.ps1')
$workspace = (Resolve-Path (Join-Path $PSScriptRoot '../../../../..')).Path
$evidence = Join-Path $workspace ('.audit-local/gate-tests-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $evidence | Out-Null
$class = Join-Path $evidence 'OwnerFlywayV4.class'
# Deliberate synthetic class header: this tests the decision function, not actual javap.
[IO.File]::WriteAllBytes($class, [byte[]](0xCA,0xFE,0xBA,0xBE,0,0,0,65,0,1))
$signature = "public final class OwnerFlywayV4 {`npublic static void main(java.lang.String[]);`n descriptor: ([Ljava/lang/String;)V`n}"
function Expect-Rejected([string]$Name, [scriptblock]$Action) {
 $rejected = $false
 try { & $Action } catch { $rejected = $true }
 if (!$rejected) { throw "FAIL: $Name unexpectedly accepted" }
 Write-Output "PASS rejection: $Name"
}
function New-SyntheticJdk([string]$Name) {
 $homeDir = Join-Path $evidence $Name
 $binDir = Join-Path $homeDir 'bin'
 New-Item -ItemType Directory -Path $binDir | Out-Null
 foreach ($tool in @('javac','javap','java')) { [IO.File]::WriteAllText((Join-Path $binDir ($tool + '.exe')), 'synthetic: never execute') }
 [IO.File]::WriteAllText((Join-Path $homeDir 'release'), 'JAVA_VERSION="21.0.12"')
 return $homeDir
}
$jdkA = New-SyntheticJdk 'jdk A'
$jdkB = New-SyntheticJdk 'jdk B'
$paths = @((Join-Path $jdkA 'bin/javac.exe'), (Join-Path $jdkB 'bin/javac.exe'))
$chosen = Resolve-LauncherJdk -HomePath $jdkA -CandidatePaths $paths
if ($chosen.Home -ne $jdkA -or $chosen.Javac -isnot [string] -or $chosen.Javap -isnot [string] -or
    $chosen.Java -isnot [string] -or (Split-Path $chosen.Javac) -ne (Split-Path $chosen.Javap) -or
    (Split-Path $chosen.Javac) -ne (Split-Path $chosen.Java)) { throw 'Invalid scalar/same-JDK resolution' }
Write-Output 'PASS: multiple candidates with valid JAVA_HOME; scalar paths in same JDK'
Expect-Rejected 'ambiguous candidates without JAVA_HOME' { Resolve-LauncherJdk -HomePath '' -CandidatePaths $paths }
Expect-Rejected 'array executable rejected before process start' { Invoke-CompilerGateTool -Executable $paths -ToolArguments @() -LogPrefix (Join-Path $evidence 'must-not-start') }
# Missing-tool fixtures are created directly; no evidence/cache cleanup.
foreach ($missing in @('javac','javap')) {
 $missingHome = Join-Path $evidence ('missing-' + $missing)
 $missingBin = Join-Path $missingHome 'bin'
 New-Item -ItemType Directory -Path $missingBin | Out-Null
 foreach ($tool in @('javac','javap','java')) {
  if ($tool -ne $missing) { [IO.File]::WriteAllText((Join-Path $missingBin ($tool + '.exe')), 'synthetic') }
 }
 [IO.File]::WriteAllText((Join-Path $missingHome 'release'), 'JAVA_VERSION="21.0.12"')
 Expect-Rejected "missing $missing" { Resolve-LauncherJdk -HomePath $missingHome -CandidatePaths @((Join-Path $missingBin 'javac.exe')) }
}
foreach ($marker in @('AccessDeniedException','FindFirstFileW','WindowsLinkSupport.getRealPath','ZipFileSystem.close','JavacFileManager.close','    at jdk.zipfs.Foo.close(Foo.java:1)')) {
 Expect-Rejected "exit 0 + stderr $marker" { Assert-CompilerGateDiagnostics 0 '' $marker }
 Expect-Rejected "exit 0 + stdout $marker" { Assert-CompilerGateDiagnostics 0 $marker '' }
}
Expect-Rejected 'exit 1, silent' { Assert-CompilerGateDiagnostics 1 '' '' }
Expect-Rejected 'exit 0 + compiler error' { Assert-CompilerGateDiagnostics 0 '' 'error: cannot find symbol' }
Expect-Rejected 'exit 0 + unknown diagnostic' { Assert-CompilerGateDiagnostics 0 'unexpected output' '' }
Expect-Rejected 'missing class' { Assert-CompilerGateBytecode (Join-Path $evidence 'absent.class') 0 $signature '' }
Expect-Rejected 'javap exit 1' { Assert-CompilerGateBytecode $class 1 $signature '' }
Expect-Rejected 'javap stderr despite exit 0' { Assert-CompilerGateBytecode $class 0 $signature 'AccessDeniedException' }
Expect-Rejected 'missing main' { Assert-CompilerGateBytecode $class 0 'public final class OwnerFlywayV4 {}' '' }
Assert-CompilerGateDiagnostics 0 '' ''
Assert-CompilerGateBytecode $class 0 $signature ''
Write-Output 'PASS acceptance: exit 0 + clean diagnostics + synthetic class/main verification'
Write-Output "SYNTHETIC_GATE_TESTS=PASS; evidence=$evidence; no launcher or DB executed"
