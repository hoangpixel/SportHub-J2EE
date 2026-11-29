# C2 CLI session/input procedure — readiness design, not execution permission

**No live execution entrypoint is provided by the offline controller core.** It constructs a proposed input batch in memory for tests; it never starts mysql, reads a password, opens a socket, sends ACK/DDL or produces an apply receipt. Final C2 execution remains blocked until native 3141 evidence and a verified same-connection live input transport are reviewed and approved.

**Latest update 18/11/2026:** README-EVIDENCE and all five owner-supplied TXT files have been read. **Manual rehearsal package PASS with provenance limits:** helper 12/PID 10588/port 57680, operator 13/PID 24724/port 54798; same operator ID across a 347.949230-second hold; helper Sleep/ACK absent; 51 metadata records compared, **3,741 leaf comparisons / 0 mismatches**, independently recomputed definition digest matches Stage A. These are owner-assembled conversation outputs, not an authenticated native capture or automated transport test. Preflight SQL echo is truncated, diagnostics completeness unproven, ports have no timestamp/second OS snapshot. Section 8 checklist and audit section 18 record current boundaries. Do not repeat the accepted 3141 probe or manual rehearsal to resolve the separate adapter gap.

## 1. Minimal native probe, owner only

Open `Invoke-OwnerCli3141Probe.ps1`, inspect it, then paste its complete contents into a NEW native PowerShell console; the identical concrete block was supplied in chat. Do not invoke the .ps1 file if execution policy blocks it; no policy changes/Bypass are required. The child inherits console stdin, never redirects/reads password input. It mirrors stderr immediately so a prompt without newline stays visible, drains stdout asynchronously, and persists only numeric error/warning lines from stderr. No transcript, password argument value, credential cache or login-path reads. MYSQL_TEST_LOGIN_FILE points to a new nonexistent path and MYSQL_PWD is cleared only for the child.

SQL probe: `20261117_cli_3141_probe.sql`, SHA-256 **BCDE3C66B12E249F134145E5108F92BA19B401C3E419312BF10197F84904BDBC**. Only identity SELECT, probe-only SET/PREPARE/EXECUTE invalid JSON, sentinel. No migration ACK/DDL/CALL. If no safe native prompt appears, cancel and report; this console inheritance/mirroring arrangement has not been authenticated live by the agent.

Each attempt creates a NEW `.audit-local/cli-3141-<UTC>/` containing `stdout.txt`, `native-diagnostics.txt`, `receipt.json`. Require matching identity/UUID/schema/version, one native `ERROR 3141`, nonzero exit, complete verbose sequence ending at probe EXECUTE, no sentinel echo/result, matching probe hash and corresponding receipt/PID/timestamps. An empty/missing diagnostic, exit 0, different SQL error, sentinel or interrupted process is not PASS. Preserve all failed-attempt evidence; no automatic retry. No deliberate disconnect/server stop/KILL test.

The old exit-7 and owner exit-1 evidence remains separate. Capturing a new actual diagnostic is evidence for the new run, never a replacement for missing old stderr.

## 2. Two owner-authenticated CLI sessions

1. Owner saves SQL buffers/logs and closes the owned Workbench connection normally **when the final execution window is being prepared**. Do not close unknown connections, use KILL or merely move default schema labels to hide them. Workbench's pair of Email sessions plus CLI operator fails the canonical one-helper guard.
2. Owner opens an **idle helper** in a dedicated native console, using the same root identity, exact host/port/Email schema, `--password` without value, isolated option/login-file handling and `--skip-reconnect --batch --raw --unbuffered --skip-auto-rehash`. Do not pass `--execute` for this persistent helper. Owner enters password directly. Run only:

```sql
SELECT 'C2_HELPER_IDENTITY' AS marker,CONNECTION_ID() AS helper_id,
       @@server_uuid AS server_uuid,VERSION() AS mysql_version,
       DATABASE() AS target_schema,UTC_TIMESTAMP(6) AS checked_at_utc;
```

Then leave the helper open/idle, no BEGIN/transaction or additional query during the execution window. Do not assign migration variables in helper. This step is an owner-run procedure proposal, not an action performed in this readiness turn.
3. Owner authenticates the **operator** in a second native console using a reviewed persistent batch-input transport. It must use the same fixed root/host/port/schema/no-defaults/no-login-file/no-reconnect/no-force policy. Input stays open; the transport does not send EOF after preflight. Native stdout/stderr are drained concurrently; password belongs only to mysql's native console input, never the controller.
4. Obtain operator ID from actual SELECT output and a `CONNECTION_ID()` fence in that same process, plus helper ID from fresh processlist. Match local ports/PIDs/executable/start times using read-only OS metadata. Both users root; helper Sleep/DB NULL or exact Email. Exactly the operator and helper may select Email. Other sessions, other target transactions or foreign physical target metadata locks block. Snapshot flags/privileges/instrumentation and known source digest must match the approved baseline. Never reuse 8/9/48 or another probe ID based on old logs.

**Live transport acceptance still required:** demonstrate in read-only mode that operator can emit preflight/fence, remain open while owner reviews output, then emit a second identity fence with the same connection ID/PID/port. Helper stays idle. No ACK or DDL in that test. A new `mysql -e` process for each stage is incompatible; using `--init-command` for ACKs/replay or an unverified SOURCE wrapper is prohibited.

## 3. Offline controller contract and checks

Files: `sporthub-api/scripts/email-c2-input-controller.cjs` and `.test.cjs`. Test with:

```powershell
node --test sporthub-api/scripts/email-c2-input-controller.test.cjs
```

The offline state sequence is NEW → CONNECTED_OFFLINE → WAITING_PREFLIGHT → WAITING_OWNER_EXECUTION_APPROVAL → OFFLINE_BATCH_STAGED_NOT_EXECUTED. Any invalid gate/disconnect is terminal STOPPED; no reattach/retry/resume. There is no live transport or command-line execution switch in this module.

- Pin canonical bytes SHA **0761B60FB988DAF3E8CAF53B2D947B3C96A3DD75759F13489EF3BB647FA00B45**; copy bytes without modifying DELIMITER, comments, whitespace, guards or CALL.
- Permit only the full reviewed read-only preflight input hash **6A5964622890BEAA632251E88943D36D80D7B1AB9D024D1ED6A1525D06288388**, followed by a connection fence; no ACK input before review/approval.
- Check target UUID/schema/8.0.46/3306/charset/collation, FK/UNIQUE/strict/NO_ENGINE_SUBSTITUTION/autocommit, visibility/instrumentation, absence of transactions/foreign locks, all core metrics, full metadata digest recomputed from definitions, native fingerprint, 24 zero counts and no reset objects/ACK/helper routine.
- Require native client/3141 proof, current OS identity mapping, verified backup/restore receipt/hash evidence, owner writer-stop assurance, exact two-session topology/helper Sleep. Reject stale/future evidence, another connection or unexpected warning/error.
- Owner's latest acceptance covers **1287 warnings in metadata reads only**. It does not permit ignoring warnings in migration or other warnings. The controller diagnostic policy stops on migration warnings/errors, including 1287 there; any such actual event needs review under the approved recovery policy.
- An explicit **offline simulation** approval is needed even to assemble ACK + canonical buffers in memory. It is not a live approval and not sent. The four session preamble statements pin the reviewed operator/helper IDs and restore receipt. One-shot staging prevents duplicate send proposals.

Test fixtures use synthetic session/PID/port/time values and an in-memory copy of previously reviewed metadata. Tests are NOT new MySQL evidence. No live SELECT, ACK, GET_LOCK, CREATE/ALTER/CALL, database changes or fabricated APPLIED result occur in them.

## 4. Future live-input boundary, only after final approval

The live adapter must bind this protocol to **one** authenticated child process/connection: read-only preflight → same-ID fence → pause for external metadata/ownership/writer/backup review and final authorization → four approved session preamble statements → original canonical bytes exactly once. It must verify snapshot freshness again at release; if approval takes too long, stop before DDL and obtain a fresh reviewed gate rather than silently refresh or reconnect. It must never queue ACK/DDL before the gate.

The adapter must be implemented/reviewed and tested read-only before an execution gate can be READY. Current offline core is not a substitute. Its actual argument vector, native authentication visibility, line framing, byte encoding, continuous stdout/stderr drain and no-relaunch behavior must be verifiable. Do not claim that offline tests establish these properties in a real child process.

Only an actual successful CALL result and subsequent full read-only postcheck can establish apply status. Do not queue postcheck before CALL completion/diagnostic review. The authorized postcheck expects 26 tables/241 columns/48 FK/26 PK/17 UNIQUE/42 nonunique indexes/5 enforced CHECK/23 identity/one retained helper and 26 zero counts, with exact definitions/original-core preservation.

After any error, disconnect, partial input/write or unexpected warning/mismatch: stop and preserve native log/process/commit evidence. No automatic reconnect, resend, helper cleanup, DROP/recreate, marker, rollback claim, forward fix or restore. No Phase 3/Stage D/native fixture/runtime/Gmail scope.

## 5. Conditional final approval gate

Before asking for execution approval, supply native 3141 evidence and a verified same-connection live transport/read-only rehearsal with the two owned CLI sessions, plus fresh original C2 gates and stopped-writer assurance. Then present the exact reviewed controller/adapter hashes and arguments, canonical hash unchanged, target **localhost:3306/sporthub_j2ee_email_testing**, UUID **24841f12-98af-11f1-b17e-047c16aa0506**, MySQL 8.0.46, and write set **one retained INVOKER helper + ALTER users + two CREATE TABLE**, complete guarded file once and read-only postcheck. Until then **BLOCKED; no execution permission requested or exercised**.

## 6. Prepared two-fence read-only rehearsal, no ACK or migration

The following concrete SELECT files are ready: `20261118_helper_identity_readonly.sql`, `20261118_operator_fence_a_readonly.sql`, `20261118_operator_fence_b_readonly.sql`. The helper must be a separate process/connection, not a tab sharing the operator. Fence B must run only after a human review/hold between the two fences; two adjacent statements in one prequeued batch do not prove an input controller can pause and safely release later input.

Owner saves buffers and normally closes their owned Workbench connection when ready. Do not KILL, hide sessions by schema switching or reuse historical IDs. In each of **two native owner consoles**, set a new nonexistent `MYSQL_TEST_LOGIN_FILE` path and clear `MYSQL_PWD` without reading it, then authenticate directly (no password value in the command):

```powershell
$cliExe='C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe'
$env:MYSQL_TEST_LOGIN_FILE=Join-Path $env:TEMP ('sporthub-unused-login-'+[guid]::NewGuid().ToString()+'.DOES-NOT-EXIST')
if(Test-Path -LiteralPath $env:MYSQL_TEST_LOGIN_FILE){throw 'Isolation path exists'}
$env:MYSQL_PWD=$null
& $cliExe --no-defaults --skip-reconnect --batch --raw --verbose --unbuffered --skip-auto-rehash --protocol=TCP --host=localhost --port=3306 --user=root --password --database=sporthub_j2ee_email_testing
```

There is deliberately **no `--execute`, stdin redirection or SOURCE command** here; the console remains the interactive input source for this read-only rehearsal. Enter password only at the native prompt, never into chat or a controller. If no safe prompt appears, stop. This is an owner-operated console transport test, not proof of an automated stdin adapter.

In the helper console, paste only the helper identity SELECT file's contents, then leave it idle (no BEGIN/additional SQL). In the operator console, paste only fence A's SELECT contents and the existing full `20261116_password_reset_preflight_readonly.sql` SELECT. Review the returned identity/metadata and pause. Then, in that **same still-open operator process**, paste only fence B's SELECT contents. Do not paste the probe/migration; the probe would deliberately exit this batch connection.

Preserve complete SELECT result/echo sections and UTC timestamps in new evidence files after reviewing them; do not copy credential entry or unrelated console history. Required evidence: helper identity, fence A, fence B, full current preflight, current MySQL sessions, and read-only OS mapping for the reported local ports. Never replace actual output with inferred IDs. Compare both fence IDs/UUID/schema/version and PID/port pairs, unchanged across the hold; helper distinct/root/Sleep, exactly two Email sessions, no other target transaction/foreign metadata lock, ACK absent in both fences. The same-connection witness can be checked offline; it is not a claim that the live rehearsal already ran.

Read-only OS ownership command, **substitute only ports actually reported in the fresh processlist**, no passwords/command-line retrieval:

```powershell
# Set $helperPort and $operatorPort to the reviewed numeric local ports first.
Get-NetTCPConnection -RemotePort 3306 -State Established |
    Where-Object { $_.LocalPort -in @($helperPort,$operatorPort) } |
    ForEach-Object {
        $ownerProcess=Get-Process -Id $_.OwningProcess
        [pscustomobject]@{LocalPort=$_.LocalPort;RemotePort=$_.RemotePort;PID=$_.OwningProcess;Name=$ownerProcess.ProcessName}
    }
```

No such live consoles/rehearsal were launched by agent during the 18/11 evidence review: this environment's automated visible-password handoff previously failed. The owner must establish a genuinely usable console; no credential retrieval/retry is substituted. A successful owner console rehearsal would verify that console model only. An automated adapter still needs its own read-only two-fence test before it may send an approved execution batch. Stop after readiness evidence; migration ACK/DDL/CALL remain forbidden.

## 7. Live launch follow-up and exact manual fallback (18/11/2026)

In the subsequent Computer Use attempt, a normal visible PowerShell launch returned PID **21524**, title `SportHub C2 READ-ONLY HELPER 20261118`, at **2026-11-18T01:59:46.2281190Z**. Windows process metadata subsequently reported session 1 and HWND 786522. However, two Computer Use window inventories did not return this console. Do not construct a Computer Use window from that OS handle or claim a safe native prompt has been observed. **No mysql client was launched; no authentication or SQL occurred.** No second console or hidden fallback was attempted. Workbench was left open; its presence does not establish actual MySQL sessions. The launched PowerShell was left idle, not terminated. All old evidence remains intact.

If using the manual fallback, only the following owner actions are required. This is a SELECT-only readiness procedure, not permission to run migration:

1. Save Workbench SQL buffers and normally close only your owned connection. Open two native PowerShell consoles yourself. Do not use a console you cannot see or KILL a connection.
2. In **both** consoles, change to the repository and run the complete section 6 PowerShell block. Enter the password only at mysql's native prompt. Do not change Execution Policy. If the prompt is unusable or any error occurs, stop. These are persistent processes: keep both open throughout the test.
3. In the **helper** mysql console, paste the complete contents of `20261118_helper_identity_readonly.sql`. Record the actual returned identity and UTC timestamp, then leave it idle. No additional helper query/transaction.
4. In the **operator** mysql console, paste the complete contents of `20261118_operator_fence_a_readonly.sql`, followed by the complete **SELECT** in `../migrations/20261116_password_reset_preflight_readonly.sql`. Paste SQL text, not `SOURCE` or a PowerShell command, while mysql is reading input. Do not paste fence B yet. Record full output, not just selected metrics.
5. Pause for review. Check the UUID/version/schema against the task, ACK absent = 1, exactly two owned Email sessions, helper root/Sleep, operator ID, baseline metrics, all 24 exact counts, full fingerprint, no foreign lock/other transaction. Any extra session/error/mismatch blocks the test. Historical IDs are not ownership evidence. Obtain the fresh ports from PROCESSLIST and run section 6's read-only OS mapping in a **third PowerShell console without starting another mysql**; preserve the result. No process CommandLine/environment/password inspection.
6. After the review, paste only `20261118_operator_fence_b_readonly.sql` into the **same still-open operator mysql process**. Record its output and UTC timestamp; compare connection ID/UUID/schema/version with fence A, and confirm the OS process/ports have not changed. Do not reconnect or start another client for B. If the connection exited or input/outcome is unknown, report that fact rather than repeat.
7. Preserve only the complete SELECT echo/results in a **new** evidence directory, for example `.audit-local/email-c2-owner-two-cli-<new UTC timestamp>/`: `helper.txt`, `operator.txt` (both fences and full preflight), and `os-ownership.txt`. Do not copy password entry, unrelated console history or secret-bearing transcripts. Attribute any owner-copied output as such; do not label it tool-captured native stdout. If copying the full preflight output is not practical, stop and request an output-capture procedure review before retrying; screenshots/summary metrics alone do not establish full metadata equivalence.

Share the new directory path for offline comparison. These steps do not assign ACK, run the migration/probe, change database or start an application. Unknown current server/schema/sessions remain UNKNOWN until actual output is reviewed. A manual-console PASS would prove that console input model; a different automatic execution adapter still needs its own review. No C2 execution approval gate is READY while this evidence is absent.

## 8. Owner-reported manual PASS and remaining adapter acceptance

The owner reports the section 6/7 manual rehearsal succeeded on 18/11/2026. See audit section 17 and `../../audits/evidence/email-c2-owner-manual-rehearsal-review-20261118.json`. No raw output directory was supplied with the summary; a path has been requested. Do not create native stdout, metadata definitions, diagnostics or receipts from the summary.

**Owner follow-up:** full output was not saved; exact fences are 02:20:04.070281 and 02:25:52.019511 UTC, a **347.949230-second** interval. ACK absence = 1 is reported at both fences. Capture existing scrollback following `.audit-local/email-c2-manual-rehearsal-20261118/README-capture.md` (repository-relative): five output files, complete headers/rows/JSON, no credentials/unrelated terminal history. If old output is unavailable, state that limitation; no native output is to be reconstructed or SQL rerun under this guide. The earlier approximately 348-second values are whole-second summaries.

| Readiness condition | Status and evidence boundary |
|---|---|
| Distinct helper/operator IDs, PIDs and ports | PASS in owner-supplied files: 12/10588/57680 versus 13/24724/54798. One undated OS mapping; no two-time PID/start-time proof |
| Manual same-connection hold | PASS in supplied fences: ID 13, exact 02:20:04.070281–02:25:52.019511 UTC, 347.949230 seconds; same reported HOST ports |
| Helper idle and migration ACK absent | PASS in A/B: root helper Sleep, ACK absent = 1; full preflight also shows helper Sleep |
| Expected UUID/8.0.46/Email schema, 24/220/47, 24 zero counts, fingerprint, no foreign locks/other target transactions/reset objects | PASS offline comparison of supplied records; historical snapshot, no current live revalidation |
| Full definitions/settings/constraints and two root Email sessions | PASS in 51 parsed payloads; 3,741 total leaf comparisons / 0 mismatches, definition digest recomputed |
| Complete native statement sequence, invocation flags, stderr/warnings, continuous OS identity | PARTIAL/UNKNOWN: incomplete preflight echo, no complete native diagnostic/argument receipt, only one undated OS snapshot |
| Automated stdin/controller transport | BLOCKED: existing controller is offline-only; manual paste is a different input model |
| Immediate migration gates and approval | BLOCKED: historical rehearsal is not a current pre-write gate; no ACK/DDL permission in this review |

**Partial output now received:** `helper.txt` (705 bytes, SHA-256 `DB4D591558C335F57A18474D466C8CDFAF6A561F3911443646838D5AC5743B2E`) has been fully verified: helper ID 12, correct UUID/8.0.46/Email, timestamp 02:18:14.935245 UTC, only identity SELECT input/verbose echo/header/one result row. Alias `helper_id` is compatible with section 2. This promotes helper identity to file-verified owner-copied output. Sleep/root/PID/port/fences/full metadata still require the remaining output. `helper.txt` is accepted as-is; no rename or repeat is needed. Preserve the existing console result blocks as `fence-a.txt`, `full-preflight.txt`, `fence-b.txt`, `os-ownership.txt` next. The earlier table describes the initial summary review; this paragraph records the partial evidence upgrade.

The 348-second pause proves the reported manual hold; it does not bypass the existing controller's **120-second metadata freshness check**. A later execution needs fresh metadata and a fresh same-connection fence. Do not shorten timestamps, alter the freshness rule or treat 12/13 as permanent IDs. Owner previously confirmed saving buffers and allowed normal closure of their Workbench connection; no closure was performed by agent, and current ownership/topology must still be checked.

**Next proposed test — read-only live adapter only, not run here:**

1. Review a small adapter with an explicit SELECT-only entrypoint and pinned hashes for the helper/fence/full-preflight files. It must reject arbitrary input and have no ACK, canonical-migration dispatch, DDL or CALL path in this test. Record its exact source hash and actual CLI arguments. Existing offline controller does not implement this transport.
2. Prove a visible native owner-password handoff without reading/retrieving/logging/typing credentials. Use `--no-defaults --skip-reconnect`, no `--force` or credential value; isolate login-file handling and clear inherited password input without inspecting it. If a usable native prompt cannot be shown with the intended transport, stop; manual-console success is not a waiver. Do not attach to an existing mysql process with an unreviewed injection mechanism.
3. Use one adapter-owned operator process/connection. Reuse an existing helper only if it is still genuinely owned/idle and identity/port/PID are freshly verified. If the old connections have ended, obtain owner-authenticated connections under the reviewed procedure; never assume historical IDs, KILL sessions or open hidden clients. Do not repeat the old manual experiment or 3141 probe.
4. Adapter sends fence A and the full pinned SELECT preflight; drains native stdout/stderr concurrently, identifies complete result boundaries and preserves hashes/timestamps/PID/ports. **Do not queue B.** Enter a real hold state and inspect output/ownership/session health before any further input.
5. After a separate read-only release, send only fence B through the same open stdin/process. Compare actual ID/UUID/schema/version/PID/ports, helper Sleep and ACK absence. Preserve the input-write events and held/released state so evidence proves the adapter, not adjacent prequeued SQL or a second mysql invocation.
6. Any unexpected error/warning, EOF, timeout, process/connection change or partial/unknown input stops the adapter without relaunch/reconnect/resend. Test failure paths offline with a fake process; no live disconnect fault, server stop or SQL KILL. Known 1287 is accepted only for metadata reads. Keep captured diagnostics distinct from owner-reported diagnostics.

Before running this proposed test, review its actual implementation and safe authentication mechanism; there is no live adapter implementation to execute today. Saved manual output can be parsed offline against Stage A using the existing normalization approach; this does not require new database queries. Fresh metadata on a later adapter session is necessary to validate that session, rather than a request to repeat already-PASS manual work.

Only after full output review and actual adapter PASS may a final C2 execution proposal name the exact transport hash/arguments, unchanged migration checksum, live target/UUID/version, backup evidence, renewed writer-stop assurance and approved recovery rules. Do not request/assume migration approval now. Stop after this readiness review.

## 9. Packaged manual evidence reviewed — no further manual repetition required

Audit section 18 supersedes the initial missing-file notes in section 8. Accepted primary inputs are README-EVIDENCE.md and `helper.txt`, `fence-a.txt`, `preflight.txt`, `fence-b.txt`, `ports.txt`. Read them as owner-supplied conversation output, not Codex-captured stdout. Existing `helper copy.txt` / `ports copy.txt` are not substituted for the named primary files or removed. No source evidence was modified and no new capture/receipt was manufactured during review.

Full metadata is now checked: 24 InnoDB tables / 220 columns / 47 FK / 24 PK / 16 UNIQUE / 40 nonunique indexes / 2 enforced CHECK / 22 identity; 24 exact counts zero; settings/visibility/instrumentation/absence of reset objects and locks/transactions match. All FK parents are Email-local. Recomputed normalized definition digest is `75ABC62BF2F01997714B5A7948D8D371BA532909DB3966B66DCD641DA1808B8C`; supplied native fingerprint matches the existing pin. This is not a fresh native SQL computation.

The record set is complete even though the SQL echo starts mid-statement. Do not label preflight.txt a complete original statement transcript or infer zero diagnostics from missing lines. PROCESSLIST A/preflight/B each has two root Email sessions with matching IDs/ports; helper Sleep times 110/273/458 are consistent with the reported hold. `ports.txt` maps those ports to mysql PIDs but does not timestamp that mapping or establish before/after process start times.

**Remaining C2 blockers:** actual reviewed automated adapter/read-only transport acceptance; and fresh immediate pre-write identity/ownership/schema/backup/writer gates plus new execution approval. Manual file availability/full metadata comparison is no longer an open blocker. Do not repeatedly request the same manual run or 3141 probe. Treat transcript authenticity/diagnostic/OS continuity limits as explicit evidence boundaries; a future adapter should capture these directly instead of retroactively filling old logs.

At fence B, supplied full preflight was already **184.531076 seconds** old (02:22:47.488435 to 02:25:52.019511 UTC), beyond existing 120-second controller freshness. This does not invalidate the manual hold, and must not be used to bypass freshness checks for a later migration. Next adapter work remains the narrow SELECT-only proposal in section 8; not implemented or executed by this review. Final migration execution gate remains BLOCKED.
