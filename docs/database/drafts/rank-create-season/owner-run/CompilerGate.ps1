# Helpers only: dot-sourcing this file never starts Java, a compiler or a connection.
function Get-LauncherJdkAtHome {
 param([string]$HomePath)
 if ([string]::IsNullOrWhiteSpace($HomePath)) { return }
 $bin = Join-Path $HomePath 'bin'
 foreach ($tool in @('javac','javap','java')) {
  if (!(Test-Path -LiteralPath (Join-Path $bin ($tool + '.exe')) -PathType Leaf)) { return }
 }
 $release = Join-Path $HomePath 'release'
 if (!(Test-Path -LiteralPath $release -PathType Leaf)) { return }
 $match = [regex]::Match([IO.File]::ReadAllText($release), '(?m)^JAVA_VERSION="([^"]+)"\s*$')
 if (!$match.Success) { return }
 [pscustomobject]@{
  Home = (Get-Item -LiteralPath $HomePath).FullName
  Javac = (Get-Item -LiteralPath (Join-Path $bin 'javac.exe')).FullName
  Javap = (Get-Item -LiteralPath (Join-Path $bin 'javap.exe')).FullName
  Java = (Get-Item -LiteralPath (Join-Path $bin 'java.exe')).FullName
  Version = $match.Groups[1].Value
 }
}

function Resolve-LauncherJdk {
 param([string]$HomePath, [string[]]$CandidatePaths)
 $preferred = Get-LauncherJdkAtHome $HomePath
 if ($null -ne $preferred) { return $preferred }
 $valid = @{}
 foreach ($candidate in $CandidatePaths) {
  if (![IO.Path]::IsPathRooted($candidate)) { continue }
  $homeCandidate = Split-Path (Split-Path $candidate -Parent) -Parent
  $jdk = Get-LauncherJdkAtHome $homeCandidate
  if ($null -ne $jdk) { $valid[$jdk.Home] = $jdk }
 }
 if ($valid.Count -ne 1) {
  throw ('No unique valid JDK; JAVA_HOME=' + $HomePath + '; javac candidates=' + ($CandidatePaths -join ' | '))
 }
 # Exactly one verified JDK; no selection by PATH ordering.
 foreach ($jdk in $valid.Values) { return $jdk }
}

function Invoke-CompilerGateTool {
 param([object]$Executable, [string[]]$ToolArguments, [string]$LogPrefix)
 if ($Executable -isnot [string] -or ![IO.Path]::IsPathRooted($Executable) -or
     !(Test-Path -LiteralPath $Executable -PathType Leaf)) { throw 'Tool must be one existing absolute executable path' }
 $version = [Diagnostics.FileVersionInfo]::GetVersionInfo($Executable).FileVersion
 [IO.File]::WriteAllText($LogPrefix + '.tool.txt', "Executable=$Executable`nFileVersion=$version")
 $info = New-Object System.Diagnostics.ProcessStartInfo
 $info.FileName = $Executable
 $info.UseShellExecute = $false
 $info.CreateNoWindow = $true
 $info.RedirectStandardOutput = $true
 $info.RedirectStandardError = $true
 # These controlled arguments contain neither quotes nor terminal backslashes.
 # Reject unsupported quoting instead of passing ambiguous arguments to Windows.
 $quoted = foreach ($argument in $ToolArguments) {
  if ($argument.Contains('"') -or $argument.EndsWith('\')) { throw 'Unsupported tool argument' }
  '"' + $argument + '"'
 }
 $info.Arguments = $quoted -join ' '
 $process = New-Object System.Diagnostics.Process
 $process.StartInfo = $info
 try {
  if (!$process.Start()) { throw 'Tool failed to start' }
  $stdout = $process.StandardOutput.ReadToEndAsync()
  $stderr = $process.StandardError.ReadToEndAsync()
  $process.WaitForExit()
  $outText = $stdout.GetAwaiter().GetResult()
  $errText = $stderr.GetAwaiter().GetResult()
  $code = $process.ExitCode
  [IO.File]::WriteAllText($LogPrefix + '.stdout.log', $outText)
  [IO.File]::WriteAllText($LogPrefix + '.stderr.log', $errText)
  [IO.File]::WriteAllText($LogPrefix + '.exit-code.txt', [string]$code)
  [pscustomobject]@{ ExitCode = $code; Stdout = $outText; Stderr = $errText }
 } finally { $process.Dispose() }
}

function Assert-CompilerGateDiagnostics {
 param([int]$Code, [AllowEmptyString()][string]$Stdout, [AllowEmptyString()][string]$Stderr)
 if ($Code -ne 0) { throw "Compiler exit code $Code" }
 $diagnostics = $Stdout + "`n" + $Stderr
 if ($diagnostics -match 'AccessDeniedException|FindFirstFileW|WindowsLinkSupport\.getRealPath|ZipFileSystem\.close|JavacFileManager\.close|(?m)^\s*at\s+\S+\(|(?i)\berror\b|\bexception\b') {
  throw 'Compiler error/exception diagnostics, including zero-exit failures'
 }
 # javac without -verbose must be silent. Unknown warnings/output also require review.
 if (![string]::IsNullOrWhiteSpace($diagnostics)) { throw 'Unexpected compiler diagnostics; review logs' }
}

function Assert-CompilerGateBytecode {
 param([string]$ClassFile, [int]$JavapCode, [AllowEmptyString()][string]$JavapStdout, [AllowEmptyString()][string]$JavapStderr)
 if (!(Test-Path -LiteralPath $ClassFile -PathType Leaf)) { throw 'Missing OwnerFlywayV4.class' }
 $bytes = [IO.File]::ReadAllBytes($ClassFile)
 if ($bytes.Length -lt 10 -or [BitConverter]::ToString($bytes, 0, 4) -ne 'CA-FE-BA-BE') { throw 'Invalid/truncated class file' }
 if ($JavapCode -ne 0 -or ![string]::IsNullOrWhiteSpace($JavapStderr)) { throw 'javap failed or emitted stderr' }
 if ($JavapStdout -match 'AccessDeniedException|FindFirstFileW|WindowsLinkSupport\.getRealPath|ZipFileSystem\.close|JavacFileManager\.close|(?mi)^\s*at\s+\S+\(|^\s*(error:|exception in thread)') { throw 'javap diagnostics rejected' }
 if ($JavapStdout -notmatch 'public final class OwnerFlywayV4\b' -or
     $JavapStdout -notmatch 'public static void main\(java\.lang\.String\[\]\);\s+descriptor: \(\[Ljava/lang/String;\)V') {
  throw 'Class/main signature verification failed'
 }
}
