# Owner pastes this complete block into a NEW native PowerShell 5.1 console.
# READ-ONLY: never invokes migration, assigns ACKs, or reads stdin/password.
$ErrorActionPreference='Stop'
$taskRoot='C:\Users\mhoang\OneDrive\Desktop\SportHub_Full\SportHub-J2EE'
$runDir=Join-Path $taskRoot ('.audit-local\cli-3141-'+[DateTime]::UtcNow.ToString('yyyyMMddTHHmmssfff'))
if(Test-Path -LiteralPath $runDir){throw 'Evidence directory already exists'}
New-Item -ItemType Directory -Path $runDir | Out-Null
$probePath=Join-Path $taskRoot 'docs\database\client-readiness\20261117_cli_3141_probe.sql'
if((Get-FileHash -LiteralPath $probePath -Algorithm SHA256).Hash -ne 'BCDE3C66B12E249F134145E5108F92BA19B401C3E419312BF10197F84904BDBC'){throw 'Probe checksum mismatch'}
$sql=[IO.File]::ReadAllText($probePath)
if($sql.Contains('"') -or $sql -match '(?im)^\s*(CREATE|ALTER|DROP|TRUNCATE|INSERT|UPDATE|DELETE|CALL|USE)\b'){throw 'Unexpected probe text'}
$start=New-Object Diagnostics.ProcessStartInfo
$start.FileName='C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe'
$start.UseShellExecute=$false
$start.CreateNoWindow=$false
# Inherit console stdin: owner types password directly into mysql, never this wrapper.
$start.RedirectStandardInput=$false
$start.RedirectStandardOutput=$true
$start.RedirectStandardError=$true
$start.EnvironmentVariables['MYSQL_TEST_LOGIN_FILE']=Join-Path $runDir 'unused-login-file.DOES-NOT-EXIST'
$start.EnvironmentVariables['MYSQL_PWD']=''
if(Test-Path -LiteralPath $start.EnvironmentVariables['MYSQL_TEST_LOGIN_FILE']){throw 'Login isolation path exists'}
$start.Arguments='--no-defaults --skip-reconnect --batch --raw --verbose --show-warnings --protocol=TCP --host=localhost --port=3306 --user=root --password --database=sporthub_j2ee_email_testing --execute="'+$sql+'"'
Write-Host 'Only enter your password at the native mysql prompt. No value is read by this PowerShell wrapper.'
Write-Host 'If the native prompt is not visible, cancel; do not put a password in arguments or this console command text.'
$client=New-Object Diagnostics.Process
$client.StartInfo=$start
[void]$client.Start()
$startedAt=[DateTime]::UtcNow.ToString('o')
# Drain stdout asynchronously; mirror stderr immediately, character by character,
# so a non-newline prompt remains visible. Password input is not redirected/read.
$stdoutTask=$client.StandardOutput.ReadToEndAsync()
$diagnostics=New-Object 'Collections.Generic.List[string]'
$line=New-Object Text.StringBuilder
while(($next=$client.StandardError.Read()) -ne -1){
  [Console]::Error.Write([char]$next)
  if($next -eq 10){
    $rendered=$line.ToString()
    # Persist ONLY numeric native error/warning diagnostic, not prompt text.
    $match=[regex]::Match($rendered,'(?:ERROR\s+\d+[^\r\n]*|Warning \(Code \d+\)[^\r\n]*)')
    if($match.Success){$diagnostics.Add($match.Value)}
    [void]$line.Clear()
  } else {[void]$line.Append([char]$next)}
}
if($line.Length){$match=[regex]::Match($line.ToString(),'(?:ERROR\s+\d+[^\r\n]*|Warning \(Code \d+\)[^\r\n]*)');if($match.Success){$diagnostics.Add($match.Value)}}
$client.WaitForExit()
$stdout=$stdoutTask.GetAwaiter().GetResult()
$code=$client.ExitCode
$utf8=New-Object Text.UTF8Encoding($false)
[IO.File]::WriteAllText((Join-Path $runDir 'stdout.txt'),$stdout,$utf8)
[IO.File]::WriteAllLines((Join-Path $runDir 'native-diagnostics.txt'),$diagnostics.ToArray(),$utf8)
$receipt=@{pid=$client.Id;startedAtUtc=$startedAt;finishedAtUtc=[DateTime]::UtcNow.ToString('o');exitCode=$code;probeSha256=(Get-FileHash -LiteralPath $probePath -Algorithm SHA256).Hash;diagnosticSource='Filtered native StandardError; console stdin inherited, never captured';sentinelAbsent=(-not $stdout.Contains('CLI_3141_SENTINEL_MUST_NOT_RUN'));sql3141Present=(@($diagnostics | Where-Object {$_ -match '^ERROR 3141\b'}).Count -eq 1)}
[IO.File]::WriteAllText((Join-Path $runDir 'receipt.json'),($receipt | ConvertTo-Json),$utf8)
Write-Host ('Evidence directory: '+$runDir)
Write-Host ('Exit code: '+$code+'; actual 3141: '+$receipt.sql3141Present+'; sentinel absent: '+$receipt.sentinelAbsent)
Write-Host 'STOP. No migration/ACK was sent. Return only the reviewed evidence directory.'
