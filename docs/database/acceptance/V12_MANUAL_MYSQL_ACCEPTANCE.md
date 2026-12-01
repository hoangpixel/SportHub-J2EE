# V12 manual MySQL sandbox acceptance — operator runbook

Source/tool preparation only. **No database execution has been authorized by this implementation milestone.** Obtain separate owner approval binding the exact server UUID/port, fresh reserved schema, two dedicated principals, twelve source hashes, DDL, fixture writes and all24 tests. This is not application startup or an owner-database upgrade.

## Isolation prerequisites — STOP unless all hold

Prefer a separate local MySQL8.0.46 instance (no Docker dependency), bound to loopback with a distinct data directory/port. Only allowlisted schema: `sporthub_dev_v12_manual_sandbox`. No fallback to `sporthub_dev_rank_v11_acceptance`, `sporthub_dev_hoang`, another schema, root, Workbench saved credentials, `.env` or application DataSource.

Have the owner/DBA separately provision and reserve a **new** schema and dedicated accounts through their approved administration process. The acceptance tooling deliberately does not CREATE/DROP DATABASE, CREATE USER, GRANT or change server settings. It cannot safely infer historical freshness from zero objects; the owner must attest new/exclusive use and absence of previous installation attempts.

Required schema: utf8mb4 / utf8mb4_0900_ai_ci. Two private credentials:

- `v12_manual_migrator@<approved-host>`: schema-scoped ALL PRIVILEGES **without GRANT OPTION**, or the explicitly checked DDL/DML/view/trigger privileges. No global/dynamic/role/proxy/outside-schema grants.
- `v12_manual_runtime@<approved-host>`: exactly SELECT, INSERT, UPDATE, DELETE, SHOW VIEW, TRIGGER on the sandbox; global USAGE only. No DDL, grant option, roles or privileges on another application schema. TRIGGER is required to read complete trigger metadata, not permission to change runtime application grants.

`<approved-host>` must be the exact CURRENT_USER host: `localhost`, `127.0.0.1` or `%`. Both connection usernames are fixed; no root bootstrap is permitted. Grants must use the **literal escaped schema scope**, as displayed by SHOW GRANTS:

```text
`sporthub\_dev\_v12\_manual\_sandbox`.*
```

With partial_revokes=0, underscores in unescaped database grants are wildcards. Such grants are rejected even if the present server has no matching extra schema. This tool does not amend grants; ask the DBA for a narrowly scoped correction, then obtain execution approval. Unexpected grants/roles stop before DDL.

Sessions must report `@@session.time_zone='+00:00'`, `foreign_key_checks=1`, `unique_checks=1`, strict SQL mode and NO_ENGINE_SUBSTITUTION, CURRENT_ROLE()=NONE, no mandatory roles, partial_revokes=0. `log_bin=0` or `log_bin_trust_function_creators=1` is required for schema-scoped trigger creation without global powers. Use an independently configured isolated UTC sandbox instance; do not change the owner's server global settings to make this test pass. `serverTimezone=UTC` in JDBC alone does not establish UTC. No connection-init/global SQL is issued by this tooling.

For shared-server use, both dedicated principals must have **no rights outside this exact literal schema**. The tool checks SHOW GRANTS and active/mandatory roles on every connection, exact catalog/URL/UUID/server port/version and expected CURRENT_USER. Exact approved SQL uses the selected schema; no cross-schema/global provisioning statements were found in the twelve authenticated sources. Existing application schemas need not be queried. Failure to prove isolation => STOP and use a separate local instance.

## 1. Obtain target facts — owner-approved read-only session

Use a legitimate private connection selected explicitly by the owner, with its connection default database set to the exact sandbox. Do not issue USE or select an unrelated database. For each dedicated identity, run only:

```sql
SELECT DATABASE() AS db, @@server_uuid AS uuid, VERSION() AS version,
       @@port AS port, USER() AS connected_user, CURRENT_USER() AS principal,
       @@session.time_zone AS session_utc, @@foreign_key_checks AS fk,
       @@unique_checks AS uk, @@sql_mode AS sql_mode,
       CURRENT_ROLE() AS roles, @@mandatory_roles AS mandatory_roles,
       @@partial_revokes AS partial_revokes, @@log_bin AS log_bin,
       @@log_bin_trust_function_creators AS trigger_prerequisite;
SHOW GRANTS FOR CURRENT_USER();
SELECT SCHEMA_NAME, DEFAULT_CHARACTER_SET_NAME, DEFAULT_COLLATION_NAME
FROM information_schema.SCHEMATA
WHERE SCHEMA_NAME='sporthub_dev_v12_manual_sandbox';
SELECT TABLE_NAME, TABLE_TYPE FROM information_schema.TABLES
WHERE TABLE_SCHEMA='sporthub_dev_v12_manual_sandbox';
SELECT TRIGGER_NAME FROM information_schema.TRIGGERS
WHERE TRIGGER_SCHEMA='sporthub_dev_v12_manual_sandbox';
SELECT ROUTINE_NAME FROM information_schema.ROUTINES
WHERE ROUTINE_SCHEMA='sporthub_dev_v12_manual_sandbox';
SELECT EVENT_NAME FROM information_schema.EVENTS
WHERE EVENT_SCHEMA='sporthub_dev_v12_manual_sandbox';
```

Absent schema is not empty schema: STOP and obtain separately authorized DBA provisioning. Hidden metadata is not emptiness: require the exact scoped privileges/complete visibility. No queries on owner databases are needed. Verify and record actual UUID/port/principals privately; never export passwords.

## 2. Offline source identity

From repository root in PowerShell:

```powershell
& .\tools\v12-manual\Test-V12SourceHashes.ps1
```

Expected: `MANUAL_V12_TWELVE_SOURCE_HASHES_PASS`. The complete raw twelve-resource manifest is `tools/v12-manual/source-sha256.json`. V1–V11 are runtime sources; V12 is read only from the reviewed external candidate. Existing canonical/normalization policies and semantic/checksum verifiers are also enforced by Java. A changed checkout/packaged resource fails; do not normalize or edit SQL to force a match.

V12 SHA256: `dbec84379c95e16639522e35dd4f6529e74a795d404c9440d0ecbd604f8a91da`.

## 3. Freeze operator approval values

Only after separate owner authorization, fill these **non-secret** values from the observations. No default UUID/port is provided:

```powershell
$v12Approval = @{
    Consent = 'ACK_SANDBOX_ONLY_V12_ACCEPTANCE_WRITES'
    Schema = 'sporthub_dev_v12_manual_sandbox'
    ServerUuid = '<exact-lowercase-observed-server-uuid>'
    Port = <exact-observed-local-port>
    MigratorPrincipal = 'v12_manual_migrator@localhost' # replace host with exact approved CURRENT_USER host
    RuntimePrincipal = 'v12_manual_runtime@localhost'   # same rule
    V12Sha256 = 'dbec84379c95e16639522e35dd4f6529e74a795d404c9440d0ecbd604f8a91da'
}
```

Every operation prompts privately for both dedicated passwords. They are short-lived child-process environment values, never command arguments/JVM properties, never application configuration, and are cleared in finally. Do not pass passwords in command line or save them in the repository. No stored credentials or `.env` are read. Run commands **one at a time**; inspect completion and Maven exit before advancing. Do not paste all write steps into an unattended loop.

## 4. Read-only guarded empty-target preflight

```powershell
& .\tools\v12-manual\Invoke-V12ManualAcceptance.ps1 -Operation PREFLIGHT @v12Approval
```

Expected `MANUAL_V12_PREFLIGHT_EMPTY_ISOLATED_PASS`, 1 operation test / 0 failures/errors and exit0. Confirms both identities, grants, schema visibility, charset and zero tables/views/triggers/routines/events. Does not authorize writes or prove historical freshness by itself.

## 5. Install exactly V1–V11 — explicitly authorized write

```powershell
& .\tools\v12-manual\Invoke-V12ManualAcceptance.ps1 -Operation INSTALL_V11 @v12Approval
```

Expected `MANUAL_V12_INSTALL11_VERIFIED_PASS`, exit0; exactly11 successful migrations and complete V11 installed verification. Rechecks empty schema and both credentials first. Source-bound durable attempt journal is created before the first migration. No baseline, repair, clean, outOfOrder, schema creation or automatic retry. One Flyway history and one explicit ResourceProvider.

## 6. Read-only V11 verification

```powershell
& .\tools\v12-manual\Invoke-V12ManualAcceptance.ps1 -Operation VERIFY_V11 @v12Approval
```

Expected `MANUAL_V12_VERIFY11_PASS`, exit0. Full V11 objects/history/checksums/definer verification plus completed local install journal and exact history seal. The tool cannot adopt an existing application/partially installed schema by inventing history or a marker.

## 7. Forward V12 — separate explicit write operation

```powershell
& .\tools\v12-manual\Invoke-V12ManualAcceptance.ps1 -Operation UPGRADE_V12 @v12Approval
```

Expected `MANUAL_V12_UPGRADE12_VERIFIED_PASS`, exit0; exactly one migration, full V12 verification, identical V1–V11 history prefix. Begins a one-shot source/target-bound journal before DDL. Callback checks the exact migration connection's schema, UUID and UTC before each migration. Incorrect V11/history or missing completed journal => STOP before migration.

## 8. Read-only V12 verification

```powershell
& .\tools\v12-manual\Invoke-V12ManualAcceptance.ps1 -Operation VERIFY_V12 @v12Approval
```

Expected `MANUAL_V12_VERIFY12_PASS`, exit0. Checks full V12 model (CHECKs, trigger bodies/ACTION_ORDER, original constraints), history and completed upgrade journal.

## 9. Execute actual acceptance — fixtures/write authorization required

```powershell
& .\tools\v12-manual\Invoke-V12ManualAcceptance.ps1 -Operation ACCEPT @v12Approval
```

This runs **V12ManualMysqlAcceptanceTest**, inheriting the same24 actual JDBC/JPA assertions as the Docker suite, with a real shared EMF/transaction manager and production adapters inside the sandbox only. It performs no migration or provisioning. Requires verified V12 installation, matching completed journal and a new one-shot acceptance marker. Stops after first failed case; no fixture reset or retry. No application runtime is started.

Full success requires **`Tests run: 24, Failures: 0, Errors: 0, Skipped: 0`** for that class, Maven exit0, and `MANUAL_V12_ACCEPT24_COMPLETED_CHECK_SUREFIRE_COUNTS`. A1-test operation, skipped suite, setup failure or partial execution is not24/24 acceptance.

Coverage inventory/expected results: the24-case table in [V12_MYSQL_ACCEPTANCE.md](V12_MYSQL_ACCEPTANCE.md) applies unchanged: history/CHECK/trigger order, ranked guards, unranked NULL rating evidence, WIN/GROUP DRAW, official/frozen identity, fair-play, immutable receipts, exact retry/conflict, qualification/Winner/Loser/bronze, physical rollback, uncertain acknowledgment and independent-transaction concurrency.

SCHEDULE/START SQL fixture prerequisites do **not** prove production Court arbitration or booking availability. The missing-policy negative test remains. No Match/Result/Court beans are enabled in the normal application.

## Failure evidence, partial DDL and cleanup

Manual tooling now builds through the actual `sporthub-api/pom.xml` into a unique fresh `.audit-local/v12-manual-builds/<run-id>/` per operation, with incremental compilation disabled. It does not reuse IDE-written `target/test-classes`, clean/delete an existing output or touch the running backend's classes. The normal project build default remains `target`. Each operation's Surefire reports are under its fresh directory; stdout records the resolved build paths. A failed diagnostic problem-stub class from an IDE build must not be used as evidence of SQL failure.

The wrapper invokes `mvn.cmd` through a process handle and records the native numeric exit in `.log.exit`; it does not depend on PowerShell `$LASTEXITCODE` scope. Standard output and standard error are kept separately as `.log` and `.log.stderr`; retain both. Any nonzero/unknown native exit stops without a success marker. The wrapper never infers success from a missing exit code or an unrelated green test.

Any nonzero exit: **STOP, do not rerun that write or proceed to the next step**. Sanitized phase, exception type/SQLState are in `.audit-local/v12-manual-execution/<timestamp>-<operation>.log` plus `.exit`. Surefire reports live in `sporthub-api/target/surefire-reports/`. Keep the logs and local journal. Do not collect environment/connection passwords or enable raw debug logging.

One-shot markers live under `.audit-local/v12-manual-attempts/<server-uuid>_sporthub_dev_v12_manual_sandbox/`, bound to port/principals/source seal. A `.attempt` without matching `.done` means incomplete/uncertain: verification may inspect read-only, but write retry is forbidden even after JVM restart. Do not edit/delete markers to bypass this boundary. MySQL DDL is not transactionally rollbackable in full. A separate DBA/owner decision is required to retire/recreate a disposable sandbox on a new isolated server identity; this tool never drops schema/data/accounts or clears history. Preserve evidence before any separately authorized cleanup.

No teardown deletes manual sandbox data; only the test-owned EMF/connections are closed. Do not apply manual cleanup to an application schema. A future owner-database V12 rollout requires successful real acceptance, separate exact-target/backup/partial-DDL recovery review and runtime readiness. ID3/Season1/its Matches remain out of scope. Normal auto-V11 remains exactly V1–V11 and the V12 production rollout switch remains blocked.
