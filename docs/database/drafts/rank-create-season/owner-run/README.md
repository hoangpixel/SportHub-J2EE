# Owner-run V1–V4 only

## Status update — 2026-11-23

**Do NOT rerun Run-V4.ps1 against sporthub_j2ee_rank_parity_test_20261123: V1–V4 are already applied.**
The non-CompileOnly run command below is retained as historical guidance for the original empty
target. No replay, target substitution or V5/V6 execution is authorized by this README update.

| Gate | Current evidence/status |
|---|---|
| Owner CompileOnly | PASS: COMPILE_GATE=PASS, COMPILE_ONLY_EXIT=0, database NOT contacted; evidence `.audit-local/owner-v4-3d1cb3e11e514ed68a0c9852493722f0`; owner also confirmed synthetic compiler-gate tests PASS |
| V1–V4 isolated baseline | Successfully applied and audited on `localhost:3306/sporthub_j2ee_rank_parity_test_20261123`, server DESKTOP-RCV23VL, MySQL 8.0.46; history success and source checksums match |
| V5/V6 parser | PASS in a separate offline harness: Flyway MySQL 9.22.3 consumed complete unchanged files to EOF, V5=2/V6=4 statements, compound triggers and DELIMITER handled; parser runtime exit 0, stderr empty |
| Migration privileges | PASS metadata for root@localhost, including CREATE/ALTER/INDEX/REFERENCES/TRIGGER/SELECT/SUPER; V5/V6 DDL execution remains NOT RUN |
| Clean compiler build | WARN: sandbox javac emitted the known JAR/ZipFS AccessDeniedException despite exit 0; owner CompileOnly PASS does not erase that history or establish a general clean build; the launcher fail-closed gate is unchanged |
| Runtime identity / DELETE policy | BLOCKED: runtime account and effective grants remain unidentified from nonsecret configuration; root grants cannot prove runtime safety; V6 has no DELETE trigger |
| V5/V6 deployment | NOT APPLIED; READY-FOR-REVIEW outside runtime and this launcher's location; no V5/V6 server behavior, rollback or concurrency acceptance is claimed |

CompileOnly remains password-free/database-free and does not authorize migration. The dated results
above supersede earlier NOT RUN statements for those completed gates only. Earlier execution-policy
blocks and build warnings below remain traceable historical evidence; no launcher code was changed.

Evidence: [V1–V4 database audit](../../../audits/post-v1-v4-database-audit.md) and
[V5/V6 parser, permissions and recovery audit](../../../audits/v5-v6-preflight-parser-permissions.md).
Any future acceptance requires separate owner approval of target, exact hashes, fixture scope and
backup/recovery plan. On partial MySQL DDL failure STOP, preserve schema/history/evidence, and seek
reviewed recovery; no automatic repair, clean, drop, baseline, retry or assumed DDL rollback. No fake
ACTIVE proof, runtime persistence opt-in or Rank POST is authorized. Original safety gates remain.

## Historical record — retained unchanged

Prepared for owner execution, NOT RUN by Codex. Target is hardcoded:
`127.0.0.1:3306/sporthub_j2ee_rank_parity_test_20261123`, MySQL `8.0.46`, user `root`.
Owner reported an empty test database. Launcher verifies this again and refuses existing
tables/views, triggers, routines or events (including Flyway history). Do not rerun after success
or failure. Ensure no other process writes to this test schema during execution.

From an interactive Windows PowerShell console, at the worktree root:

```powershell
& .\docs\database\drafts\rank-create-season\owner-run\Run-V4.ps1
```

Requires JDK 21 `java` and `javac` on PATH. Uses the existing ignored Maven repository;
no downloads, Maven invocation or dependency substitution. If execution policy blocks the script,
STOP and report it; this launcher does not change policy. Compilation occurs before any connection.
Enter root password only at Java `Console.readPassword`, then confirm `MIGRATE V1-V4`.
Do not pipe input or use PowerShell ISE where Java has no Console. Never send password in chat.

Tool resolution prefers a valid `JAVA_HOME` containing `release` metadata and all three executables
`bin/javac.exe`, `bin/javap.exe`, `bin/java.exe`. Otherwise it inspects every PATH javac candidate
and accepts exactly one valid JDK home; ambiguity fails and lists candidates. No PATH ordering
selection or array-to-string conversion is used. Runtime Java also comes from that same JDK.
Before tool processes start, `jdk-resolution.log` records absolute tool paths and the JDK release
version; each `*.tool.txt` records that executable's path and file version. Candidate paths are
retained in `jdk-candidates.log`. No system PATH or execution policy is modified.

## Fail-closed compiler gate

JDK `javap` is also required; missing verification tools fail the gate. Before the sole Java runtime
invocation, the script captures complete compiler stdout/stderr and exit code into `javac.*` evidence
files. Nonzero exit, known Windows/ZipFS exception markers, stack traces, compiler errors or any
unexpected nonempty compiler output (including warnings) reject the build, even with exit 0.
Only one nonempty class file with CAFEBABE header is expected for this source. `javap -p -s -c`
must successfully decode it and confirm the class and public static main descriptor; its stdout,
stderr and exit code are retained as `javap.*`. Any failed check exits 1, preserves evidence and
cannot reach the runtime invocation. No fallback is provided. These logs precede password input
and contain only tool diagnostics, not credentials.

Owner can verify compilation alone, without password input, JDBC or Flyway execution:

```powershell
& .\docs\database\drafts\rank-create-season\owner-run\Run-V4.ps1 -CompileOnly
```

Success prints `COMPILE_GATE=PASS`, `COMPILE_ONLY_EXIT=0`, then exits 0 before invoking Java.
Failure exits 1. This does not establish migration acceptance. `Test-CompilerGate.ps1` exercises
synthetic diagnostics/class-verification decisions only; it never runs the launcher or contacts DB.
In this preparation, PowerShell syntax parsing and `git diff --check` passed. Execution of the
synthetic test script was blocked by Windows Execution Policy (scripts disabled), so its cases
remain NOT RUN. No policy override or launcher execution was attempted.

Password is not placed in files, command arguments or explicit logs. Its char array is cleared;
the JDBC library necessarily retains a password String in process memory. Do not capture heap dumps
or enable JDBC debug tracing. Login paths, `.env`, application properties and private config are not read.

## Execution and safety

Flyway **9.22.3**, `flyway-mysql` **9.22.3**, Connector/J **8.3.0**; these are the versions
managed by Boot **3.2.5** in the current POM. Jackson **2.15.4** and Gson **2.10.1** are pinned
to the same BOM. No Spring or application classes/resources are on the launcher classpath.
Runtime normally uses `classpath:db/migration`; the launcher uses a unique, retained directory
under `.audit-local/owner-v4-*/migrations` containing exact byte copies of V1–V4 only.
SHA256 is checked before connecting. No V5/V6 or SQL callbacks are copied.

Java API configuration: target=4, cleanDisabled=true, validateOnMigrate=true,
baselineOnMigrate=false, outOfOrder=false, createSchemas=false, placeholderReplacement=false,
skipDefaultCallbacks=true, exact schemas/defaultSchema and default history table.
No clean, repair, baseline, database creation or Spring startup entry point is present.
V3 contains an upstream pinned `CREATE TABLE IF NOT EXISTS venue_staff_assignments`;
it is preserved, never added as recovery. The strict empty-schema precondition prevents adopting
an existing table. SQL review found no USE, cross-schema object references or DROP DATABASE.
All migration object names are unqualified within the fixed connection schema.

Application startup paths reviewed: `SafeFlywayConfiguration` invokes `FreshE2eGuard` then migrate;
`GoogleAuthSchemaCompatibility` can alter schema when Hibernate update is enabled;
`DatabaseSeeder`, `DemoAccountSeeder`, `TimeSlotSeeder` are runners. None is loaded here.
Application Flyway properties already disable clean/baseline/schema creation, enforce validation,
disable out-of-order and SQL init. Their Spring callbacks are deliberately outside this launcher.

## Expected evidence / failure handling

Record console output (without password), `OWNER_FLYWAY_EXIT` and retained evidence directory.
Expected: four SOURCE PASS lines, TARGET PASS, migrations V1→V2→V3→V4,
four HISTORY rows with success=true and Flyway CRC checksums, final PASS and exit=0.
Byte SHA256/Git blob identities are distinct from Flyway history CRC checksums; history CRCs are
obtained on owner execution, not invented in this report.

Source verification for this preparation: V1/V2 SHA256 match MANIFEST exactly; V3 Git blob is
`f2916b52df490f2264b432a0fea47898f021d5d4`, V4 is
`4ad2f59ba1ca39d3d0e44bc0f1e2b6e6e1e2cb3e`. The Java source embeds all four byte hashes.
Sandbox compile-only check emitted no source diagnostics but printed the known ZipFS-close
`AccessDeniedException` on flyway-mysql JAR while returning exit 0: verification is WARN,
not a claim of a clean build. Owner compilation must complete without that diagnostic.
No Java launcher execution, database connection or Flyway execution occurred in preparation.

On any failure STOP, retain schema and copied SQL; no automatic retry, clean, repair, drop or DDL
rollback. MySQL DDL implicitly commits: earlier statements may remain after a failed migration.
Flyway prints the failing migration/statement; launcher reports SQLState/vendorCode without dumping
exception messages or credentials. Owner should preserve Flyway output and inspect only the target
history/object metadata before approving a specific forward recovery. An empty starting database has
no application data to restore; recovery never means automatically recreating this schema.

## V5/V6 gate

READY-FOR-REVIEW SQL remains unchanged outside runtime and launcher locations. It is NOT applied
by this launcher. Before a separate owner-run stage: accept V1–V4 history, approve exact V5/V6 source,
verify Flyway DELIMITER parsing (V5 two statements, V6 four), review CHECK/trigger privileges and
implicit-commit failure recovery, approve UPDATE-only baseline immutability/no-DELETE runtime grants,
and genuine J7 activation provenance. No forged ACTIVE proof fixtures. Constraints, rollback and
concurrency for V5/V6 remain NOT RUN. Root execution cannot establish runtime DELETE permissions.
