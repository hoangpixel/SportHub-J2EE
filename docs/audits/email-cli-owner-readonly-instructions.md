# Owner-run MySQL CLI readiness — SELECT/probe only

Current agent attempt could not present a safe native password prompt. Owner requested cancellation; its output files remained empty. These commands are for **you to run in your own native PowerShell console**, not through chat, Codex stdin, a transcript or an IDE output panel. Do not send any password. No migration is executed by this procedure.

**Correction after owner-run evidence review:** `--result-file` was an incorrect option in the earlier instructions and is unsupported here (first attempt exit 7). The block below saves stdout through PowerShell `Out-File`; stderr remains visible on the native console. Existing logs/exit files are historical and must not be overwritten. Owner retry metadata/DELIMITER/stdout sequence passed review; actual stderr 3141 remains missing. See Stage C report section 12 before running anything again; these are read-only instructions, not an execution approval.

Use a new task-only PowerShell window. Paste the blocks as commands, not as a `.ps1` file; script-file execution is disabled on this machine and no execution-policy change is needed. No `Start-Transcript`, stdin pipeline, password argument value or stderr redirection. If `Enter password:` is not visible, press Ctrl+C and stop. Do not retry with a password in arguments.

## 1. Local preparation and offline option proof

```powershell
Set-Location -LiteralPath 'C:\Users\mhoang\OneDrive\Desktop\SportHub_Full\SportHub-J2EE'
$cliExe = 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe'
$runDir = Join-Path (Get-Location) ('.audit-local\email-cli-owner-' + [DateTime]::UtcNow.ToString('yyyyMMddTHHmmssfff'))
if (Test-Path -LiteralPath $runDir) { throw 'Log directory already exists' }
New-Item -ItemType Directory -Path $runDir | Out-Null
$env:MYSQL_TEST_LOGIN_FILE = Join-Path $runDir 'unused-login-file.DOES-NOT-EXIST'
if (Test-Path -LiteralPath $env:MYSQL_TEST_LOGIN_FILE) { throw 'Login isolation path exists' }
$env:MYSQL_PWD = $null
& $cliExe --no-defaults --version
& $cliExe --no-defaults --skip-reconnect --batch --help |
    Select-String -Pattern '^force\s','^reconnect\s'
```

Expected 8.0.46, `force FALSE`, `reconnect FALSE`. `--no-login-paths` is unsupported in this installed client. `--no-defaults` alone still permits the default encrypted login file, so the **nonexistent child login-file path is mandatory**. Do not read/print any existing login-path or Workbench cache. These environment overrides affect this task console/children only; close the task console afterward. [Official option-file behavior](https://dev.mysql.com/doc/refman/8.0/en/option-file-options.html).

## 2. Identity only, owner enters password directly

```powershell
& $cliExe --no-defaults --skip-reconnect --batch --raw --protocol=TCP --host=localhost --port=3306 --user=root --password --database=sporthub_j2ee_email_testing --execute="SELECT @@server_uuid AS server_uuid,VERSION() AS mysql_version,@@port AS port,DATABASE() AS target_schema,CONNECTION_ID() AS operator_id;"
$identityExit = $LASTEXITCODE
Write-Host ('Identity exit code: ' + $identityExit)
```

Require exit 0, UUID `24841f12-98af-11f1-b17e-047c16aa0506`, MySQL `8.0.46`, port `3306`, schema `sporthub_j2ee_email_testing`. Stop on any mismatch/auth error; no automatic retry or credential fallback. The password goes only into the native `mysql.exe` prompt, not PowerShell/history/chat. Do not share a password, credential dump or screenshot of entry.

## 3. Fresh full metadata, DELIMITER SELECT and controlled stop probe

This opens **another read-only connection**; enter your password at the native prompt again. It verifies current metadata/counts, exercises client DELIMITER using SELECT only, then intentionally fails with 3141. Do not substitute the migration file.

```powershell
if ($identityExit -ne 0) { throw 'Identity check did not pass' }
$probePath = Join-Path (Get-Location) 'docs\database\client-readiness\20261117_email_cli_readonly.sql'
$expected = 'E07D6FAFE2C4E62D865E641409BD9E89164524FC0ADBB9EFDD3ADD50F3D34DEC'
if ((Get-FileHash -LiteralPath $probePath -Algorithm SHA256).Hash -ne $expected) { throw 'Read-only artifact hash mismatch' }
$probeSql = [IO.File]::ReadAllText($probePath)
if ($probeSql -match '(?im)^\s*(CREATE|ALTER|DROP|TRUNCATE|INSERT|UPDATE|DELETE|CALL|USE)\b') { throw 'Prohibited statement' }
$outFile = Join-Path $runDir 'readonly-results.txt'
& $cliExe --no-defaults --skip-reconnect --batch --raw --verbose --show-warnings --protocol=TCP --host=localhost --port=3306 --user=root --password --database=sporthub_j2ee_email_testing --execute=$probeSql | Out-File -LiteralPath $outFile -Encoding utf8
$probeExit = $LASTEXITCODE
[IO.File]::WriteAllText((Join-Path $runDir 'probe-exit-code.txt'),[string]$probeExit)
Write-Host ('Probe exit code: ' + $probeExit)
Write-Host ('Read-only results: ' + $outFile)
Select-String -LiteralPath $outFile -Pattern '^CLI_DELIMITER_OK$','^context\s','^fingerprint\s','^CLI_READONLY_SESSION\s','CLI_SENTINEL_MUST_NOT_RUN'
```

The JSON context row can be long. Expected results: `CLI_DELIMITER_OK`, complete 51 metadata rows, `CLI_READONLY_SESSION` with ACK absent=1, one deliberate console error **3141**, nonzero exit (normally 1), and **no** `CLI_SENTINEL_MUST_NOT_RUN` in results/native echoed execution. `--execute` is noninteractive batch execution, no `--force`, no reconnect; the intentional failure ends that process. A success exit or sentinel output means FAIL: stop and send the evidence, do not run migration. An earlier error means the probe has not proved stop-on-error at 3141. This SELECT parser test does not compile CREATE PROCEDURE or prove native constraints.

Keep stderr on your console so the native password prompt/error remain visible. Copy only the actual `ERROR 3141 ...` diagnostic line after the process exits if present, and associate it with this output path/connection ID/exit receipt. Do not fabricate a line from the expected code, merge a previous failure's exit receipt or treat absence of a sentinel as proof of the exact SQL error. The result file contains selected metadata/SQL only; no account rows, OTP, JWT or credential value is queried. Review it before sharing. Send identity output, exit code, actual diagnostic line and the result file (or reviewed metadata). Do not send password/secret or entire terminal history. Preserve logs from failed attempts; do not overwrite or infer results.

**Stop here.** These commands assign only a probe variable/PREPARE, never migration ACKs; no GET_LOCK, helper, CREATE/ALTER/CALL, fixture, runtime or Gmail. Do not append migration SQL to this probe: a passing stop test deliberately exits. C2 needs a new approved execution session, fresh full preflight and an owned idle helper.
