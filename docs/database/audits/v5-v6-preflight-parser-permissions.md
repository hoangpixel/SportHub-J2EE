# V5/V6 parser, permissions and recovery preflight

Date: 2026-11-23, Asia/Bangkok. Worktree `SportHub-J2EE-net-rank-parity`, branch `feat/net-rank-parity`.

| Gate | Result |
|---|---|
| Actual Flyway MySQL parser on complete V5/V6 files | PASS |
| Parser harness compilation without environment diagnostics | WARN |
| Migration account privilege metadata | PASS; DDL execution NOT RUN |
| Application runtime identity/effective grants | BLOCKED |
| Runtime DELETE protection | BLOCKED |
| Recovery procedure | Prepared; owner approval/rehearsal pending |
| Permission to create acceptance schema/apply migrations | NOT granted by this report |

## Parser version and dependency verification

Independent harness: `.audit-local/v5-v6-parser/ParserProbe.java`. No JShell, datasource, JDBC driver,
connection, Spring, Flyway migrate or SQL execution is used. The harness directly instantiates
`org.flywaydb.database.mysql.MySQLParser`, with `ClassicConfiguration` and `ParsingContext`.
Placeholder replacement is disabled. Statement discovery/splitting uses Flyway, not regex.

JDK is the explicit `C:\Program Files\Java\jdk-21.0.12\bin` installation; runtime verifies
`java.version=21.0.12`. Dependency versions are read from each loaded JAR's Maven pom.properties,
not inferred from filenames. Runtime prints code-source paths and SHA256:

| Loaded artifact | Verified version | SHA256 |
|---|---|---|
| flyway-core | 9.22.3 | dc6b0410c173c2a5d48269ac3031123452e379b60282eadc0b3d3cd1b55aac89 |
| flyway-mysql | 9.22.3 | 081bcd0eaa90979088cce9aa1c8277e271f976dfec9973585e079b489e3b38cc |

Classpath is retained in `.audit-local/v5-v6-parser/classpath.txt`: only the two Flyway artifacts,
Gson 2.10.1 and Jackson core/annotations/databind/TOML 2.15.4 from the existing repository.
No commercial Flyway dependency or MySQL Connector/J is included.

## Actual parse results

Final runtime evidence: `.audit-local/v5-v6-parser/run2/parser.stdout.log`, `parser.stderr.log`
(0 bytes), `parser.exit-code.txt` (**0**). All six full parser-returned statement bodies are retained
beside these logs. Source files were read directly from `docs/database/drafts/rank-create-season/`.

| Source | Source SHA256 | Characters consumed | EOF | Statements |
|---|---|---:|---|---:|
| V5__rank_seasons.READY-FOR-REVIEW.sql | f58dd2293d977f6687e27894bce66206987b41c66c89b9b5cb3f289c4ee1cfd1 | 3768 | true | 2 |
| V6__season_enrollments.READY-FOR-REVIEW.sql | b13cc5079e9036a8b80cbf0947a1778270fbb63b7afebf61a33288df05e6c357 | 4671 | true | 4 |

| File/statement | Source line | Parsed object | Delimiter |
|---|---:|---|---|
| V5/1 | 6 | CREATE TABLE rank_seasons | ; |
| V5/2 | 53 | CREATE TRIGGER tr_rank_season_activation_proof | $$ |
| V6/1 | 6 | ALTER TABLE user_sport_ranks / uk_rank_identity | ; |
| V6/2 | 9 | CREATE TABLE user_season_enrollments | ; |
| V6/3 | 56 | CREATE TRIGGER tr_season_enrollment_immutable | $$ |
| V6/4 | 63 | CREATE TRIGGER tr_season_enrollment_insert | $$ |

The harness exhausts the iterator, checks expected count/order, counts every source character and
requires EOF. Each trigger remains one BEGIN…END statement with SIGNAL; conditional triggers retain
END IF. DELIMITER directives do not leak into executable statement bodies. These checks establish
Flyway parsing, not MySQL server semantic acceptance or trigger execution.

Evidence caveats: first harness run exited 1 because the assertion expected SQL at the start of
getSql(), while Flyway retains preceding comments. The harness was corrected to ignore leading
blank/comment lines only for statement identity assertions; the original source still goes directly
to the same parser. First-run logs are preserved in the parent evidence directory; no migration changed.

Both javac attempts returned 0 but emitted the known AccessDeniedException during ZipFS/JAR close;
compiler stdout/stderr/exit codes are retained separately. This is **WARN**, not a clean-build claim.
The generated independent, offline parser harness then executed successfully and provided the
complete-file results above. This does not relax/bypass the fail-closed owner migration launcher
gate, which remains unchanged; that launcher was not run here. A clean owner-context harness build
is still desirable before packaging an acceptance launcher.

## MySQL permission audit via Computer Use

Existing Workbench connection `Local instance MySQL80`, host **localhost**, port **3306**;
connection settings were not modified. Workbench Session pane shows login root and current root@localhost.
Only `SHOW GRANTS` and a SELECT of identity, flags and INFORMATION_SCHEMA privileges were submitted.
The earlier baseline/absence checks were not rerun.

| Observed item | Result |
|---|---|
| CURRENT_USER() | root@localhost |
| CURRENT_ROLE() | NONE |
| DATABASE() | sporthub_j2ee_rank_parity_test_20261123 |
| VERSION() | 8.0.46 |
| log_bin | 1 |
| log_bin_trust_function_creators | 0 |
| Direct global grants | SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES, TRIGGER, SUPER |
| Grantability for each listed privilege | YES |

SHOW GRANTS returned three rows (static global privileges, dynamic privileges, PROXY). Workbench
truncates long displayed grant text; the focused INFORMATION_SCHEMA.USER_PRIVILEGES SELECT independently
verified every privilege listed above for exactly `'root'@'localhost'`. No full user/credential table,
password, hash or private configuration was read.

V5/V6 require CREATE for new tables; ALTER (and relevant CREATE/INSERT rights for MySQL table-alter
implementation) for the alternate key; REFERENCES for parent FKs; TRIGGER for trigger definitions;
SELECT for trigger-referenced/OLD/NEW columns. INDEX supports index operations. Flyway additionally
needs its history SELECT/INSERT/UPDATE and CREATE for a fresh history table. All are present for root.
No extra DEFINER is specified: the creator becomes the trigger definer and must retain required
trigger-body privileges. There is no procedure requiring CREATE ROUTINE in these two files.

With binary logging enabled and trust=0, CREATE TRIGGER can additionally require SUPER; the audited
root has it. No global-variable change is proposed or performed. This is a privilege-metadata PASS,
not proof that a CREATE TRIGGER was executed successfully. See the official
[CREATE TRIGGER reference](https://dev.mysql.com/doc/refman/8.0/en/create-trigger.html) and
[binary logging variable reference](https://dev.mysql.com/doc/refman/8.0/en/replication-options-binary-log.html).

## Migration account versus runtime account

The approved test migration account is **root@localhost**. This is not evidence of an application
runtime identity or safe runtime privileges. `sporthub-api/src/main/resources/application.properties`
only resolves `spring.datasource.username=${DB_USERNAME}`. Public `docs/local-flyway.md` specifies
an account placeholder; historical root examples do not establish the current runtime account.
No authoritative nonsecret deployment mapping identifies an account for this acceptance environment.

**BLOCKED:** runtime identity, existence and effective grants (global/schema/table, active/default
roles, proxy access and any elevated routine path) cannot be audited without that mapping. We did not
read `.env`, secret configuration, passwords/hashes or environment credential values, and did not
enumerate unrelated users and guess which is the app. Owner can supply just the nonsecret user@host
and intended deployment/role mapping for a subsequent read-only grants audit.

Current application configuration runs Flyway with the application datasource. Before deploying a
restricted runtime account, migration/startup responsibilities must be explicitly reviewed; do not
assume root migration grants can be assigned to the app or change the configuration in this task.

## DELETE policy

V6 blocks **every UPDATE**, including no-op UPDATE. It contains no enrollment DELETE trigger.
Outbound FKs restrict deleting referenced parents; they do not prevent deleting an enrollment row.
V5 similarly has no general Season DELETE trigger. Do not call these tables append-only under root.

Required runtime policy for owner approval: no DELETE on user_season_enrollments, no runtime DDL
or trigger alteration, and no exposed delete path for baseline records. Review all inherited/global
and schema grants: a broad DELETE grant cannot be neutralized by simply omitting a table grant.
Any maintenance/retention deletion requires a separate approved account, scope and procedure.
**BLOCKED** until actual runtime identity/grants and service paths are reviewed and, later, tested
under that runtime account. Root has DELETE and cannot provide a negative-permission acceptance PASS.

## Recovery plan: preserve first, then owner-reviewed continuation

MySQL DDL implicit commits mean V5/V6 are not an atomic migration pair. MySQL 8 atomicity of an
individual supported DDL statement does not roll back preceding statements in a Flyway migration.
Flyway history alone is insufficient to infer physical state after an interruption.

| Failure point | Possible committed state | Required read-only investigation |
|---|---|---|
| V5/1 fails or connection outcome unknown | rank_seasons absent or present depending on completion | Inspect existence/SHOW CREATE and indexes/CHECK/FK; preserve server error and connection outcome |
| V5/2 fails | rank_seasons exists; proof trigger absent or uncertain | Inspect table and exact trigger definition/definer; compare both V5 statements |
| V5 succeeds; V6/1 fails | V5 objects committed; uk_rank_identity may be absent/present | Verify V5 history, trigger and alternate-key metadata; do not rerun V5 |
| V6/2 fails | uk_rank_identity may already be committed; enrollment table absent/present | Inspect key and enrollment DDL, every composite FK/index/CHECK |
| V6/3 fails | Enrollment table may exist without immutable trigger | Stop all writers; inspect table and all trigger names/bodies; do not permit Rank POST |
| V6/4 fails | Immutable trigger may exist but INSERT validation missing | Keep writers disabled; inspect both enrollment triggers and V5 proof trigger |
| History write fails / session dies after DDL | Objects can be complete while history is absent/failed/uncertain | Reconcile every actual object against exact statement bytes plus history and execution logs |

On the first error: STOP; keep the schema, history, raw stdout/stderr, SQLState/vendor code, failing
statement/line, source hashes, tool versions, target identity, metadata and backup references. Block
all application/J7/test writers. No blind retry, clean, repair, baseline, DROP or assumed DDL rollback.
Do not edit an applied source file/checksum or manufacture a successful history entry.

Before any continuation, owner must approve a specific recovery plan based on the observed state:
identify exactly which statements committed, validate remaining objects and dependencies, resolve
the underlying privilege/syntax/connection fault, verify authorized target and backup/recovery
evidence, and choose an explicitly reviewed forward completion/history reconciliation procedure
compatible with Flyway 9.22.3. If history reconciliation would require repair or another mutation,
it remains separately blocked pending explicit approval. This document executes none of it.

## Remaining acceptance gates

- Owner approves isolated schema `sporthub_j2ee_rank_v5_v6_acceptance_20261123`, exact V1–V6 source
  hashes, baseline replay, test-only locations and schema-creation/apply scope. No schema was created
  or changed in this task; its prior absence is evidence from J2.3B-5A, not a new existence check.
- Prepare/review a separate acceptance launcher; the V4 launcher targets the earlier schema and
  must not be repurposed implicitly. Keep READY-FOR-REVIEW files outside runtime.
- Approve backup/recovery and fixture ownership. Stop on any pre-existing target or partial failure.
- Resolve runtime account/DELETE policy before any runtime-safety or Rank POST acceptance claim.
- Actual MySQL V5/V6 DDL, CHECK/FK/unique/trigger rejection tests remain NOT RUN. Genuine activation
  must use J7; no fabricated ACTIVE proof. Real atomic rollback/concurrency requires the approved
  persistence harness; mocks/parser results cannot establish those properties.

Only this report and ignored parser evidence/harness were added/updated. Java business logic,
migrations, Windows/MySQL permissions and variables were not changed. No backend, seeder, migration,
fixture creation, account mutation, cleanup, commit or push occurred. **STOP for owner review.**
