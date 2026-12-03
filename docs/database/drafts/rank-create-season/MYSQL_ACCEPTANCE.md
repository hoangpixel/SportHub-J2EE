# MySQL acceptance — READY-FOR-REVIEW checklist, ALL NOT RUN

## Status update — 2026-11-23

The original title and checklist describe the preparation-time record. This update supersedes its
ALL NOT RUN and parser/privilege BLOCKED statements only for the gates below; the checklist and
previous decisions are retained unchanged under Historical record.

| Gate | Current evidence/status |
|---|---|
| Owner CompileOnly | PASS: COMPILE_GATE=PASS, COMPILE_ONLY_EXIT=0, database NOT contacted; evidence `.audit-local/owner-v4-3d1cb3e11e514ed68a0c9852493722f0` |
| V1–V4 isolated baseline | Successfully applied and audited on `localhost:3306/sporthub_j2ee_rank_parity_test_20261123`, server DESKTOP-RCV23VL, MySQL 8.0.46; history success and source checksums match |
| V5/V6 parser | PASS: actual Flyway MySQL 9.22.3 consumed complete unchanged files to EOF; V5=2 and V6=4 statements, compound triggers and DELIMITER handled; parser runtime exit 0, stderr empty |
| Migration privileges | PASS metadata for root@localhost, including CREATE/ALTER/INDEX/REFERENCES/TRIGGER/SELECT/SUPER; actual V5/V6 DDL/trigger execution remains NOT RUN |
| Clean compiler build | WARN: sandbox javac emitted the known JAR/ZipFS AccessDeniedException despite exit 0; owner CompileOnly PASS and parser runtime PASS are distinct evidence, not a general clean-build claim |
| Runtime identity / DELETE policy | BLOCKED: runtime account/effective grants remain unidentified; root cannot demonstrate restricted DELETE privileges, and V6 has no DELETE trigger |
| V5/V6 deployment and behavior | NOT APPLIED; READY-FOR-REVIEW outside runtime; CHECK/FK/unique/trigger behavior, mapping, rollback and concurrency tests remain NOT RUN |

**Do NOT rerun Run-V4.ps1 against the already migrated target above.** CompileOnly is database-free;
neither mode grants approval to create another schema or apply V5/V6.

Evidence: [V1–V4 database audit](../../audits/post-v1-v4-database-audit.md) and
[V5/V6 parser, permissions and recovery audit](../../audits/v5-v6-preflight-parser-permissions.md).
Before acceptance, owner must approve the exact isolated target, hashes, test-only migration location,
fixtures and backup/recovery plan. Genuine activation remains a J7 gate; no fabricated ACTIVE proof.
MySQL DDL implicit commits remain material: on any failure STOP and preserve schema, history and
evidence; no automatic repair, clean, drop, baseline, retry or assumed DDL rollback. Runtime wiring
and Rank POST require separate approvals. All original checklist requirements below remain in force.

## Historical record — retained unchanged

This checklist is a plan, not permission to connect/apply, activate a Season, run the backend,
enable persistence scanning, open POST or create fixtures. Owner must separately approve the exact
isolated J2EE test target, scripts, credentials/privileges and fixture scope. No .NET/legacy target.

| Gate | Evidence required before PASS |
|---|---|
| Target and backup | Exact server/schema, MySQL patch >=8.0.16, InnoDB, utf8mb4_0900_ai_ci, strict SQL mode, FK/unique checks enabled; owner-approved backup + tested restore to a separate approved target before DDL. Do not expose secrets in receipts. |
| Baseline history | Flyway history V1–V4 success, exact versions/descriptions/checksums and source SHA; pinned V3/V4 Git blobs from MANIFEST; no failed/future/conflicting entries. Verify physical schema, not history alone. |
| Migration ordering | Verify no V5/V6 version collision at review time, source hashes and deployment manifest; V5 before V6. Never edit applied V1–V4, auto-baseline, repair or use IF NOT EXISTS to hide drift. Runtime directory remains V1–V4 until separate promotion approval. |
| Collision/preflight | rank_seasons/user_season_enrollments, new alternate key and all constraint/index/trigger names absent; verify parent signed BIGINT types/keys, engine, current Rank uniqueness and data consistency; stop on pre-existing external schema. No silent adoption/backfill. |
| Parser and privilege | Flyway MySQL 9.22.3 offline parsing: V5 table + trigger = 2 statements; V6 ALTER + table + 2 triggers = 4, no DELIMITER leakage. Confirm CREATE/ALTER/INDEX/REFERENCES/TRIGGER privileges and server trigger/binary-log restrictions on approved test setup. |
| Controlled application | Execute only separately approved promoted bytes with writers stopped; capture logs/history. MySQL DDL implicitly commits: V5/V6 are NOT an atomic rollback pair. On partial failure preserve metadata/history/backup and review forward recovery; no automatic drop/repair/replay. |
| Metadata | SHOW CREATE TABLE/TRIGGER and INFORMATION_SCHEMA verify PK/FKs/index column order, RESTRICT actions, generated occupied_sport_id expression, signed rating types, UTC DATETIME(6) mapping, enforced CHECK definitions and all three triggers; Flyway history through V6 successful. |
| Season uniqueness/checks | Reject duplicate sport+number and a second ACTIVE/CLOSING for a sport; allow terminal rows with NULL occupied key. Reject bad status/case, interval, version<=0, sequence<0, ratio !=0.50, invalid closed/voided/proof values. Demonstrate half-open intervals in service contract; DB does not prevent overlapping schedules. |
| Enrollment identity/checks | Reject duplicate season+user, wrong user/sport composite identity, orphan Rank/Season/User, invalid source/case/tier, negative or inconsistent counters, bad activation version and differing created/enrolled times. Negative initial Elo with IRON must remain valid (e.g. LEGACY baseline consistent with its source). |
| Insert/proof trigger | Accept FRESH_START (zero matches) and LEGACY_CARRY_FORWARD (positive matches) only during UPCOMING activation with version+1; NEW_RANK only ACTIVE with matching version, proof and enrollment in [start,end), enrolled>=proof. Reject missing proof, wrong version/source/time. Do not create ACTIVE rows by direct fake-proof fixture. |
| UPDATE/DELETE policy | Every baseline UPDATE, including a no-op, must fail. Proof changes only UPCOMING->ACTIVE/version+1. Referenced parent deletion fails via FKs. Source has NO enrollment DELETE trigger: verify runtime role cannot DELETE baselines and no exposed writer/API can do so; owner-approved fixture cleanup uses separately authorized credentials/scope. |
| Activation/J7 | A genuine approved J7 transaction captures every baseline then changes status/version/proof once; validate complete matching enrollments on ACTIVE retry, reject missing proof/baseline without repair. ResultSequence changes must not auto-increment lifecycle version. J7 activation is not implemented/enabled by these scripts. |
| Mapping/time | Explicitly opt-in both new entity/repository packages to the same persistence unit only after schema gate; Hibernate validate with SQL init/Flyway/seeders disabled in an approved isolated harness, never main. Round-trip UTC microseconds under differing host/session timezones; reject unsupported fractional precision, retain signed Elo/lifetime counters. |
| Atomic rollback | Inject failure after Rank insert and after Enrollment insert/before commit: neither row remains; lifetime data unchanged. Missing Season table/column must fail, not become empty history. FK/CHECK/trigger failure is not success or blanket duplicate. Database test required; mocks alone are insufficient. |
| Concurrent create | Two independent connections/UoWs: both absent precheck, serialize at Sport->live Season->User/Rank, one insert and one valid enrollment; loser rereads committed Rank and returns created=false without mutation. Existing precheck conflicts. Test simultaneous activation/close only after J7 writer integration; no second writer/legacy bypass. |
| Failure outcomes | Distinguish duplicate1062, deadlock1213, timeout1205, constraint/trigger and missing-schema failures; rollback known failures, no blind retry or ownership receipt on unknown commit outcome. Capture safe SQLState/vendor-code evidence and final rows. |
| HTTP gate, later | POST remains absent until separate approval. Then verify current active principal, no caller-supplied userId/Elo, precheck409, committed201+Location+X-SportHub-Rank-Created true/false; business-conflict local mapping approved, no global Auth/Support handler change. Anonymous mutations remain denied. |

References: .NET checkpoint `5e9a1c6c`, `SCHEMA_MAP.md`, `SeasonEnrollmentService`,
`UserSeasonEnrollment.Matches` and the two source migrations for enrollment/proof.
MySQL syntax/metadata execution, Flyway parser acceptance, DB concurrency/rollback and runtime wiring
are **NOT RUN/BLOCKED** until the above target/operation approvals. Owner-reported clean compile exit 0
is build evidence only, not SQL/DB acceptance. No full tests are required for this document-only change.
