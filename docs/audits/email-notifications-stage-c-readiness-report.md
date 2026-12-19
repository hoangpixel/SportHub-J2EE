# Email Notifications — Phase 2.5 Stage C1: Password Reset Migration Readiness

**C1 DONE; C2 execution BLOCKED BEFORE DDL.** Latest result is **section 18 (18/11/2026): all five owner-supplied manual rehearsal files reviewed; 51 metadata records, 3,741 leaf comparisons / 0 mismatches; manual rehearsal package PASS with provenance/coverage limits. Automated input-adapter transport remains unproven.** Section 15's owner direct-run probe PASS with attributed diagnostic 3141 remains valid at its stated evidence level. Section 16's separate automated console discovery failure is retained. Earlier sections are historical results, not current session state. Branch `feat/email-notifications`. No Password Reset DDL, MySQL fixture DML, runtime startup, Gmail or feature activation occurred. Stage A/B1/B2 `restoreVerified=true` still means empty core schema round-trip only.

## 1. Scope, files and source of truth

Only intended execution target: **localhost:3306/sporthub_j2ee_email_testing**, UUID **24841f12-98af-11f1-b17e-047c16aa0506**, MySQL **8.0.46**. No changes to source J2EE, Rank Seasons, Email restore or other databases. No `.env`/secret access, datasource changes, main/seeders, commit/push/merge. All **11 tracked deletions** remain, including the two historical Rank/History migrations. No file was restored.

Reviewed full migration, its README/preflight, User/PasswordResetChallenge/PasswordResetRateBucket mappings, service locking/state/rate-limit implementation, migration/H2/HTTP test source, current Support/Rank mappings, original DBML reset definitions, Stage A full metadata and Stage B1/B2 receipts. Historical comments saying the migration still targets Rank testing describe the earlier revision; the current canonical runbook below supersedes them.

| File added/updated in C1 | Purpose |
|---|---|
| `docs/database/migrations/20261116_password_reset.sql` | Update the single canonical, previously unexecuted Email migration; exact guards and one-shot lifecycle |
| `docs/database/migrations/20261116_password_reset_README.md` | Current execution/stop/recovery/postcheck runbook; retained key rotation/retention notes |
| `docs/database/migrations/20261116_password_reset_preflight_readonly.sql` | Full Email-only live inventory/exact counts/fingerprint/writer signals |
| `docs/database/migrations/20261116_password_reset_postcheck_readonly.sql` — new | Prepared post-migration full metadata, 26 exact counts and SHOW CREATE; **not run** |
| `docs/database/migrations/20261116_password_reset_email_review.diff` — new | Actual non-executable pre-C1 → reviewed SQL diff |
| `docs/database/migrations/20261116_password_reset_email_provenance.json` — new | Old/new hashes, unchanged business-DDL attestations and evidence provenance |
| `sporthub-api/src/test/java/com/sporthub/service/PasswordResetMigrationTest.java` | Add static target/guard/destructive-operation/one-shot contract test; retain H2 DDL test |
| `README.md`, `docs/plans/email-password-reset-mysql-acceptance-plan.md`, `docs/audits/email-notifications-phase2-5-report.md` | Update current status and supersede historical guard/ack/rerun instructions |
| This report and `docs/audits/evidence/email-stage-c1-readiness-20261117.json` — new | Actual C1 results and C2 approval boundary |
| `.audit-local/email-stage-c1-20261117/` — new, ignored | Non-executable old snapshot, generators/verifiers, SQL SELECT queries, CSV, native UI logs, Maven log |

No application implementation, Entity, DBML, Support/Rank migration, datasource, real environment file or accepted backup/restore artifact was changed.

## 2. Original migration analysis

Original file: **12,057 bytes**, SHA-256 **EBABD941A0E2F72FA0FE8B1BE14AF59CD68693929E826BCD45E402F0687D7FD5**. It was read in full and **not executed**.

- Both the outer PREPARE/EXECUTE gate and the procedure's inner gate allowed only `sporthub_j2ee_testing`. That is the protected Rank Seasons database, so this revision could not be used for Email acceptance.
- It required an acknowledgment, FK checks, MySQL 8 with enforced CHECK support, signed BIGINT users PK, nullable VARCHAR(255) password hash and InnoDB. It used an advisory lock and rejected some active sessions/transactions and partial states.
- It did not pin UUID/port/exact server version, enforce UNIQUE checks/strict mode, attest the whole core definition, or establish idle-session ownership. Sleep alone was implicitly tolerated. `DROP PROCEDURE IF EXISTS` preceded helper creation and advisory-lock acquisition; cleanup also used DROP after CALL. These operations conflict with this stage's no-DROP artifact requirement.
- It could return ALREADY_APPLIED after checking comments, columns and required key/CHECK names. This did **not** establish exact CHECK expressions, complete index/key composition or absence of extras. It could automatically continue a compatible version-column-only partial state. These operational behaviors are replaced by strict first-run-only refusal; Password Reset DDL semantics are retained.
- Multiple DDL statements are not one transaction. MySQL CREATE PROCEDURE/ALTER/CREATE TABLE can implicitly commit; see the [official implicit-commit reference](https://dev.mysql.com/doc/refman/8.0/en/implicit-commit.html). No whole-script ROLLBACK is promised.

### 2.1 Business schema: preserved exactly apart from whitespace

Automated comparison extracted all three business DDL statements before/after, normalized only whitespace, and found **exact equality**. No added OTP/rate/reset rule or Support/Rank alignment is hidden in this review.

| Object | Exact definition/contract |
|---|---|
| `users.credential_version` | Signed BIGINT NOT NULL DEFAULT 0, enforced `ck_users_credential_version CHECK(credential_version>=0)`; no UPDATE/backfill/password/provider changes |
| Challenge `id`, `user_id` | Signed BIGINT NOT NULL; id AUTO_INCREMENT PK; user_id UNIQUE `uk_password_reset_user`; `fk_password_reset_user` → same-schema users.id, DELETE/UPDATE RESTRICT |
| Challenge required strings | nonce VARCHAR(36), email_mac VARCHAR(64), state VARCHAR(12), all NOT NULL; no explicit SQL defaults |
| Challenge nullable strings | otp_mac, grant_hash VARCHAR(64) NULL, implicit/default NULL |
| Challenge required timestamps | expires_at, created_at DATETIME(6) NOT NULL; no SQL clock/default substitution |
| Challenge nullable timestamps | grant_expires_at, consumed_at, revoked_at DATETIME(6) NULL |
| Challenge counters/version | attempts INT NOT NULL, credential_version BIGINT NOT NULL; no explicit SQL defaults |
| Challenge index/CHECK | `idx_password_reset_expiry(expires_at)`; full `ck_password_reset_values` below |
| Rate bucket | bucket_key VARCHAR(64) NOT NULL PK; window_start DATETIME(6) NOT NULL; next_request_at DATETIME(6) NULL; request_count/verify_count/reset_count INT NOT NULL, no explicit defaults |
| Rate index/CHECK | `idx_password_reset_rate_window(window_start)`; enforced `ck_password_reset_rate_values` requires all three counters >=0 |
| New tables | InnoDB, table comment `SportHub password reset v1`; inherit verified utf8mb4/utf8mb4_0900_ai_ci; 14 + 6 columns, no extra business objects |

Challenge CHECK preserves attempts BETWEEN 0 AND 5, credential_version>=0, expires_at>created_at, the five states PENDING/SENT/VERIFIED/CONSUMED/REVOKED; PENDING/SENT require otp_mac and no grant_hash; VERIFIED requires no otp_mac and non-NULL grant_hash/grant_expires_at; CONSUMED/REVOKED require both proof hashes NULL. It does not add new rules for consumed/revoked timestamps, grant ordering or string case. MySQL collation/three-valued CHECK behavior must be exercised natively rather than inferred from H2; no silent constraint strengthening here.

JPA compatibility by source: Long/long → signed BIGINT, identity strategy → AUTO_INCREMENT; Instant fields → DATETIME(6); field lengths/nullability, @ManyToOne user FK, unique user and expiry/window indexes match. User has `bigint default 0`; bucket @Id implies non-null PK. Current app before migration is expected to fail validate because the column and two tables are absent. **After migration live Hibernate validate is still NOT RUN**, regardless of feature flag. SQL CHECK/index details require separate metadata/native testing; Hibernate validate alone cannot prove them.

## 3. Artifact decision, provenance and guard design

**Edit the original canonical migration**, rather than leave the wrong-target SQL active beside a derived migration. Evidence shows no prior Email apply; current Email objects are absent. This does not claim the old revision was never used anywhere else. Any external historical use must retain its own archived bytes; do not use this exact-target acceptance artifact as a general upgrade script.

Canonical reviewed execution artifact:

```text
docs/database/migrations/20261116_password_reset.sql
20,392 bytes; UTF-8/LF
SHA-256 0761B60FB988DAF3E8CAF53B2D947B3C96A3DD75759F13489EF3BB647FA00B45
```

[Diff](../database/migrations/20261116_password_reset_email_review.diff), SHA-256 **9BAC53B2D20DD705786BB8197C6EA5F19B7087623575BCC771D8D2B7EA000507**, and [provenance JSON](../database/migrations/20261116_password_reset_email_provenance.json) identify the exact old/new revision and hashes of the three unchanged business statements. The old local snapshot is `.sql.txt`, not a second runnable `.sql`. Old target/DROP lines in the **deleted side of the diff** are historical text, not allowed execution branches.

Guards before helper creation and again under the Email advisory lock check:

- Exact Email schema/UUID/3306/MySQL 8.0.46, schema charset/collation; no Rank target or multi-database allowlist.
- FK/UNIQUE=1, strict mode, NO_ENGINE_SUBSTITUTION, autocommit=1; fresh operator without BEGIN/prior transaction. PROCESS/SHOW DATABASES visibility and metadata-lock instrumentation must be available; denied/missing checks stop rather than being bypassed.
- Operator ID matches the same live connection; one idle Workbench helper must be separately identified. Every other target session is rejected; helper Sleep is allowed only after external socket ownership verification. Other target transactions and physical target metadata locks from any other connection reject, including cross-schema access with another default DB. An unrelated database's transaction is not itself an Email writer.
- Pristine 24-table/220-column/47-FK inventory, no credential_version/reset tables/views/events/triggers; all 24 exact counts=0. Core columns/defaults/nulls/extra/generated/engine/collation/comments/identity counters, complete indexes/PK/UNIQUE, FK endpoints/actions/MATCH option and full CHECK expressions/enforcement are pinned by an ordered metadata fingerprint.
- Outer helper count=0; inner exactly one named INVOKER helper. Acknowledgment and pinned B2 evidence hash attest reviewed checks; neither proves backup, local ownership or continuous writer exclusion on its own.

Fingerprint uses binary ordering and `JSON_ARRAYAGG ... OVER (... ROWS BETWEEN UNBOUNDED PRECEDING AND UNBOUNDED FOLLOWING)` over metadata tokens before SHA-256; it avoids unordered JSON aggregates and GROUP_CONCAT truncation. This window syntax is documented in the [official MySQL JSON window-function reference](https://dev.mysql.com/blog-archive/json-specific-window-functions-in-mysql-8-0/). Both positive and negative guard expressions were evaluated using SELECT on the actual server; **CREATE PROCEDURE/CALL and native DDL were not executed/compiled** in C1.

**No DROP or cleanup DDL:** one `SQL SECURITY INVOKER` helper is deliberately retained, not a receipt or an endpoint. CALL uses an Email-specific advisory lock, rechecks full gates and RESIGNALs on error after releasing its lock. Advisory locking is cooperative; owner assurance that applications/writers stay stopped remains mandatory. The guard and the write cannot be made atomic against an uncooperative writer by this script.

**First run:** one helper CREATE, one ALTER users, two CREATE TABLE; CALL result `APPLIED_PASSWORD_RESET_EMAIL_V1` requires actual postcheck evidence. **Rerun:** outer pristine gate rejects before helper/business DDL; direct repeat CALL rejects inside. **Partial:** any helper-only, version-only, one-table or unknown state also refuses automatic recovery. No ALREADY_APPLIED claim, automatic adoption, marker forgery or partial repair. See recovery in section 6.

## 4. Live MySQL read-only preflight and evidence

Used authenticated Workbench via the [computer-use skill](C:/Users/mhoang/.codex/plugins/cache/openai-bundled/computer-use/26.1111.21308/skills/computer-use/SKILL.md); no credential file/secret access. Fresh query tab, **one SELECT** returns 51 evidence rows (context + 24 definitions + 24 exact counts + fingerprint + readiness health). No application startup.

**Snapshot: 2026-11-17 09:26:46.853905 UTC = 16:26:46.853905 UTC+07.** Server identity, MySQL version, target, charset and collation all match. Full comparison to Stage A: **3,677 leaf comparisons, 0 mismatch**. Every physical FK remains inside Email target. All **24 exact COUNT(*)=0**; evidence includes each table/count, not TABLE_ROWS estimates.

| Metric | Expected | Actual before migration |
|---|---:|---:|
| Base tables / columns / FK | 24 / 220 / 47 | 24 / 220 / 47 |
| PK / UNIQUE / nonunique indexes | 24 / 16 / 40 | 24 / 16 / 40 |
| CHECK / ENFORCED CHECK / identity | 2 / 2 / 22 | 2 / 2 / 22 |
| Views / routines / events / triggers | 0 / 0 / 0 / 0 | 0 / 0 / 0 / 0 |
| Cross-schema FK / reset or seed tables | 0 / 0 | 0 / 0 |
| users.credential_version / challenges / rate buckets | 0 / 0 / 0 | 0 / 0 / 0 |
| Foreign target metadata locks / other target transactions | 0 / 0 | 0 / 0 |
| FK / UNIQUE checks / autocommit / strict | 1 / 1 / 1 / enabled | Match |

Canonical source schema digest remains **75ABC62BF2F01997714B5A7948D8D371BA532909DB3966B66DCD641DA1808B8C**, matching Stage A/B2. Separate native ordered-token fingerprint: **9BAA44B932DFCAD71C4F2A25CEBDFD13000DD05CCC67CC12A25D3369EC6FF115**. The different values reflect different serialization algorithms; they are not interchangeable checksums.

Only two target sessions: ID **9**, localhost port **63390**, operator Query; ID **8**, port **63389**, Sleep helper. Read-only OS socket/process mapping confirms both to **MySQLWorkbench PID 15752**, loopback ::1:3306. No SQL query text or command-line/environment credentials were selected. Session ownership is established by this additional evidence, **not inferred from Sleep**. Fresh C2 ownership and renewed owner writer/DDL-stop assurance are still required; this snapshot does not prove writers remain stopped indefinitely.

### 4.1 Native guard expression checks, without executing the migration

At **16:31:40.458779 UTC+07**, first draft returned 0 for its positive SELECT evaluation. A separate 34-predicate read-only diagnostic at 16:32:51 found 33 PASS and one refusal: the draft included the operator's own transient InnoDB read transaction created by exact counts. Excluding only CONNECTION_ID() from the *other-transaction* check corrected that self-refusal; autocommit/fresh-no-BEGIN/operator verification and checks on all other sessions/locks remain required. The rejected draft is retained locally as evidence, not presented as a passing test.

At **09:34:29.687889 UTC / 16:34:29.687889 UTC+07**, corrected SELECT-only evaluation returned:

| Case | Expected | Actual |
|---|---:|---:|
| Outer expression with literalized reviewed acknowledgments/operator/helper IDs | 1 | 1 |
| Outer expression without session acknowledgment | 0 | 0 |
| Inner expression while helper has not been created | 0 | 0 |

Literals were used for evaluation only; **no safety acknowledgment was assigned to the session**, no PREPARE/CALL/GET_LOCK/helper/migration was run. Full-definition fingerprint and exact zero counts were re-evaluated in the passing positive case. Four live C1 SELECT statements total; **0 SQL errors, 0 reported SQL warnings**. This is metadata/expression readiness, not native constraint/DDL/stop-on-error acceptance.

Evidence: [email-stage-c1-readiness-20261117.json](evidence/email-stage-c1-readiness-20261117.json), SHA-256 **3E785E9A755E9500FB33B547B6153F6BF87C72D8A0419F321B48894E417E011F**. Includes full definitions/counts, comparisons, guard results, artifact provenance, backup integrity, test results and exact 11 deletions. Local CSV: 75,834 bytes, SHA-256 **3A9958A33DD8129928BB4C73327B63A1E29B2AFB22E2B89FCA453DE80C37E43A**. Existing Stage A/B1/B2 receipts and artifacts were not rewritten.

## 5. Backup and data preservation before DDL

Stage B2 resume receipt hash still **B514C91A111E60C0978DBC75A6325DCF522A134A1CA887BC03E62AD15D595E69** and restoreVerified=true for its actual schema-only rehearsal. Rehashed existing files without executing/importing/exporting them:

| Artifact | SHA-256 | C1 integrity |
|---|---|---|
| Raw `C:\DB_Backups\email-stage-b-20261116\sporthub_j2ee_email_testing.structure.raw.sql` | A540C374054DE8A8AAFFC044311A95561BEC4D5A3E52097EED83C52D2F84F0AF | PASS |
| Reviewed B2 restore body | 6EF593686B4E42A9E9EC230F36B9E4D8DFDDB8D57B59B6AB56E02260D0EEF281 | PASS |
| Full guarded B2 execution artifact | 4769AE245E106113B85354DEDFBE44CE4D600E0954EAC1692FCBA945D526E742 | PASS |

The verified backup remains an applicable **empty-core** recovery reference only while C2 fresh full definitions/digest and every exact row count match this zero-row source. C1 confirms that condition at its snapshots. No user password hashes/providers/data were selected, copied or individually digested. Empty counts cannot prove preservation of real data, credential values or account behavior.

Immediately before C2, capture fresh metadata and all 24 counts in a new timestamped evidence/log, recheck the backup/receipt bytes, and renew the stopped-writer window. If any row/data/definition/identity counter changed, **STOP before helper creation**; the current artifact refuses nonempty/drifted core. A new structure+data backup, privacy-preserving preservation digests and a separately approved isolated restore plan would then be necessary. Do not obtain/export live users or overwrite an existing backup/accepted restore to satisfy this gate.

After C2, compare all original core objects and existing user-column projection, allowing only the approved column/CHECK. Both reset tables and all core tables must remain empty. Real-data preservation using synthetic owned fixtures is a separate acceptance scope (section 7), never a claim derived from schema-only restore.

## 6. Proposed Stage C2 execution and recovery

1. Recheck exact server/schema/version, canonical SQL hash, Stage A/B2 evidence, pristine metadata/full fingerprint/24 zero counts, no helper and no unknown sessions/transactions/target locks. Identify current operator/helper ports/PID; do not reuse historical IDs solely because the numbers match. Owner keeps all other source writers/DDL/ddl-auto stopped.
2. With a fresh autocommit connection and no explicit transaction, prove Workbench stop-on-first-error using **prepared invalid-JSON SELECT → sentinel**, preserving deliberate error and absent-sentinel evidence. Continue-on-error and automatic reconnect must be off. A plain CAST or menu label alone is insufficient. No C1 probe or DDL was executed.
3. Only after approval/checks, set the four non-secret session-only operator/helper/restore-evidence/ack variables exactly as the current README specifies. Verify checks remain enabled/strict. No USE/CREATE DATABASE, schema or permission changes are needed.
4. Execute the exact canonical artifact once: outer guard, one retained INVOKER procedure CREATE, CALL; inside CALL one ALTER users and two CREATE TABLE. The helper is explicitly qualified to Email; its business statements resolve inside that procedure's Email schema. No other database writes, Support/Rank delta, business DML or destructive cleanup is included.
5. Save native statement log, start/end timestamps, connection IDs, warnings/errors and CALL result. Postcheck [prepared read-only SQL](../database/migrations/20261116_password_reset_postcheck_readonly.sql), including complete users/reset/helper SHOW CREATE; expect **26 tables / 241 columns / 48 FK / 26 PK / 17 UNIQUE / 42 nonunique indexes / 5 ENFORCED CHECK / 23 identity / 1 routine**, every FK parent inside Email, no view/event/trigger, **26 exact zero counts**. Compare complete definitions and original-core projections, not just aggregate counts.
6. Stop after reporting the actual C2 DDL/postcheck outcome. No whole-script rerun, fixtures, runtime, Gmail or activation is included. Controlled rerun refusal is the design; any later rejection probe must be explicitly scoped and cannot repair partial DDL.

**Recovery:** no atomic rollback across helper/ALTER/CREATE. If outer gate fails, do not create helper. If helper is created but CALL/inner gate fails, preserve helper and log. If ALTER or one CREATE commits before an error/disconnect, preserve the exact partial state; inventory read-only and report each committed statement/unknown state. Do not reconnect-continue, rerun, DROP/recreate, cleanup helper, alter a marker, decrement credential versions, forward-repair or restore over Email/accepted restore. Review cause and obtain a separate recovery approval. Feature remains unactivated. A warning/mismatch requires review, not an automatic PASS or retry.

## 7. Native MySQL acceptance checklist — later approval required

| Scope | Verification | Permission / current result |
|---|---|---|
| Core/target metadata, absence checks and exact counts | Current C1 full inventory/Stage A comparison | SELECT-only **PASS** |
| Guard logic | Native positive/missing-ack/missing-helper expression evaluations | SELECT-only **PASS**, no migration execution |
| Post-DDL definitions | Version type/default/CHECK, full 20 reset columns, PK/UNIQUE/index/FK rules/CHECK expressions/ENFORCED/collation/identity, core preservation and zero counts | Read-only **NOT RUN**, needs approved C2 DDL first |
| First-run/helper/CALL/client stop | Fresh native compilation, actual CALL result/log, preamble/probe and controlled one-shot semantics | **NOT RUN**, C2 approval needed |
| Rerun / partial recovery | Post-apply guard should reject; full rerun must not be used as repair. No destructive partial-injection tests on accepted schema | Design/static checks only; any native rejection/recovery probe scoped separately |
| Hibernate validate | All 26 entity mappings, actual MySQLDialect, hbm2ddl.auto=validate, no schema generation, no DML | **NOT RUN**; dedicated seed-free runtime/harness approval |
| Native constraints | UNIQUE(user_id), duplicate bucket/id PK, null/type/length boundaries, FK orphan INSERT and referenced user DELETE/PK UPDATE RESTRICT, user/challenge negative version, attempts -1/6, expiry ordering, invalid state/proof combinations, negative rate counters | **NOT RUN**; separate native fixture DML approval |
| OTP/grant behavior | Just-before/exact/after 5-minute expiry; verify consumes OTP; resend invalidates old nonce/grant; five wrong attempts commit/revoke; grant expires/replay/cross-account/email binding rejection | **NOT RUN on MySQL**; fake clock/mail, isolated runtime/DML approval |
| Rate/concurrency | 60-second cooldown and hourly limits across IP/account/email; request/verify/reset caps; concurrent first bucket creation, verify and double reset, rollback on failed writes | **NOT RUN on MySQL**; real independent connections/transactions and owned fixtures |
| JWT / password changes | Existing fixture JWT rejected after version increments once; old password fails/new works; legacy no-cv valid only at version 0; authenticated filter and socket revalidation | **NOT RUN on MySQL**; runtime/DML approval, no token/secret logging |
| Google-only / linked account | NULL local hash gives generic response, no usable reset proof and no mail; linked Google+local can reset local hash without unlinking provider | **NOT RUN on MySQL**; owned synthetic accounts, fake mail |
| Data preservation | Record external fixture ownership manifest and pre-existing column projections/counts/digests; only owned fixture write-set changes; cleanup in FK order with after-digests | **NOT RUN**; no real accounts, no global purge or seed bookkeeping table |
| Gmail E2E / enable feature | Separate mailbox/SMTP approval and operational acceptance | **NOT RUN / outside C2** |

Dedicated native harness must opt in to exact Email server/schema/UUID and already-migrated metadata, disable all create/update/drop generation, use fake MailService and synthetic ephemeral test keys. **Do not redirect existing @DataJpaTest create-drop tests to MySQL.** Use plain Hibernate metadata + SessionFactory/SchemaValidator with all entity mappings and an owner-approved connection mechanism; no Spring Boot main, component scanning or Dotenv bootstrap. `AdminSeeder`, `DatabaseSeeder`, `TimeSlotSeeder` are CommandLineRunner writers and must not run. Native runtime fixture services commit independent transactions, so test rollback alone is insufficient; explicit owned write-set cleanup needs approval and evidence. Keep logs free of hashes, OTP/grants/JWTs or raw account data. This harness is planned, not claimed implemented.

## 8. Support/Rank historical drift, tests and remaining limitations

- **Support:** `support_conversations.version BIGINT NULL DEFAULT NULL` vs historical NOT NULL DEFAULT 0. Current `@Version Long` has no explicit non-null/default mapping, so this is **not an established blocker for Hibernate validate** and there are no rows now. Legacy NULL version rows may still break optimistic-locking expectations; an owner-approved data-aware Support alignment remains separate. No delta/backfill performed.
- **Rank:** INT counters/rating have no DB defaults, tier no DEFAULT IRON, created_at nullable/no current-time default, nonnegative rating CHECK absent; FK names differ from fresh historical CREATE but endpoints/actions/index coverage match. Java fields/initializers/timestamps supply current ORM values and current JPA declares no such CHECK/defaults. Treat historical alignment as **optional owner decision**, not a Password Reset migration prerequisite. Native data-integrity policy is not proved by validate.
- Any optional delta before this pinned migration changes the fingerprint and must stop/review the artifact; do not silently regenerate a passing fingerprint to accommodate it. No Huy/Đạt module or Rank/Elo/History rule changed. The two deleted historical Rank/History migrations remain a reproducibility risk; reviewed core baseline covers this acceptance target, not a complete source-rebuild migration chain.

Actual C1 test command, from `sporthub-api`:

```powershell
mvn -o "-Dmaven.repo.local=../.audit-local/maven-repository" "-Dtest=PasswordResetMigrationTest" test
```

**PASS: 2 tests, 0 failures/errors/skipped**, completed **16:34:42 UTC+07**, 18.774s. One static guard/target/no-destructive-operation test plus existing canonical DDL/constraints/preservation test in **H2 memory only**. No Spring context/main/Dotenv/MySQL/SMTP. Maven compile/testCompile reported up to date; this is a targeted test result, **not fresh clean verify or full regression**. Native procedure compilation/DDL/constraint/concurrency, whole-app live validate, HTTP OTP/JWT/Gmail, backend full regression and frontend were **NOT RUN in C1**. No previous test totals are republished as new results.

Remaining conditions: Stage C2 approval, renewed owner writer-stop assurance, immediate fresh gates and client stop/reconnect proof. Native CREATE/CALL execution and post-DDL full acceptance remain unverified. Later runtime/DML harness/cleanup and Gmail/activation approvals remain separate. C1 has no unresolved core-schema drift; Phase 2.5 overall remains **PARTIAL** until the required later acceptance is demonstrated.

## 9. Single approval gate — Stage C2 DDL + read-only postcheck only

**Requested scope; not authorized by C1:**

- **Only** localhost:3306/**sporthub_j2ee_email_testing**, UUID **24841f12-98af-11f1-b17e-047c16aa0506**, MySQL 8.0.46. No CREATE DATABASE.
- Recheck prior backup/restore hashes/evidence, artifact hash **0761B60FB988DAF3E8CAF53B2D947B3C96A3DD75759F13489EF3BB647FA00B45**, full pristine core/zero counts, server/session ownership, stopped-writer window and metadata visibility. Owner confirms no other writer/DDL/ddl-auto will access Email during execution.
- Permit the session-only stop-on-first-error probe/acknowledgments and execution **once** of the complete canonical artifact: **1 retained INVOKER helper CREATE + 1 ALTER users (column/CHECK) + 2 CREATE TABLE**, with guarded CALL/advisory lock; no DROP, DML or Support/Rank changes.
- Permit read-only full postchecks/log/evidence and core preservation comparison with the exact expected totals in section 6; do not equate metadata PASS to native constraint behavior PASS.
- **Mandatory stop/recovery:** any UUID/hash/schema/data/session/writer/strict/check/client gate failure stops before writing. Any error/warning needing review, disconnect, partial DDL or definition/count mismatch stops and preserves state/logs. No auto-reconnect-continue, rerun, DROP/recreate, cleanup, forward fix or restore without a separate recovery review/approval.
- **Excluded:** native fixture DML/cleanup, runtime/Hibernate harness, Password Reset feature activation, Gmail E2E, Support/Rank deltas, changes to source/Rank/restore databases, Stage D/Phase 3, commit/push/merge.

**Await a new explicit Stage C2 approval for this exact artifact/write set, then recheck the gates. Stop after C1 handoff.**

## 10. Stage C2 conditional execution approval — actual preflight and stop before DDL

**Migration status: BLOCKED BEFORE DDL.** Owner provided conditional C2 approval and explicitly confirmed that all Email backend/migration/seeder writers were stopped and would remain stopped throughout this execution window. Approval section **3.10** requires **“Không cho phép auto-reconnect/continue-on-error”** and requires stopping before DDL if any gate is unmet. Stop-on-first-error was demonstrated; **auto-reconnect-disabled was not demonstrated** for the current client. No ACK or migration execution followed. This is an unmet condition of the owner's approval, not a request to repeat an approval already granted and not an automatic-review rejection.

### 10.1 Artifact, backup and fresh operator — verified

- Canonical migration is unchanged: **20,392 bytes**, SHA-256 **0761B60FB988DAF3E8CAF53B2D947B3C96A3DD75759F13489EF3BB647FA00B45**. No regeneration, patch, guard bypass, individual business DDL or alternate execution artifact.
- Rehashed raw backup, reviewed B2 body, full B2 execution artifact, B2 resume receipt and C1 evidence; all **6/6 expected hashes/lengths match before and after C2 checks**. Existing backup/receipts were not overwritten or rerun. B2 `restoreVerified=true` remains historical empty-core proof only.
- Closed the prior owned Workbench connection normally and opened the existing owner-authorized local connection anew; no KILL/service/account action or credential dialog automation. Workbench restored old query buffers, but none was executed. Used new SELECT/probe tabs only.
- Fresh operator **40**, localhost port **51132**; fresh idle helper **39**, port **51131**. Both mapped read-only via OS TCP/process metadata to **MySQLWorkbench PID 15752**, loopback **::1:3306**. Old IDs 9/8 were not reused. Current installed Workbench is **8.0.47**; this client version is distinct from the verified MySQL server **8.0.46**.

### 10.2 Live core preflight and final preservation — PASS, read-only only

| Evidence timestamp | UTC | UTC+07 |
|---|---|---|
| Fresh full preflight | 2026-11-17 10:11:24.053225 | 17:11:24.053225 |
| Stop-on-first-error probe | 2026-11-17 10:14:58.781791 | 17:14:58.781791 |
| Final full source/ACK check | 2026-11-17 10:18:24.767163 | 17:18:24.767163 |

Both complete live snapshots match Stage A with **3,677 leaf comparisons each, 0 mismatch**; direct before/after full definitions and exact counts are identical. Both use operator 40 and correct UUID **24841f12-98af-11f1-b17e-047c16aa0506**, port 3306, selected schema **sporthub_j2ee_email_testing**, server 8.0.46, utf8mb4/utf8mb4_0900_ai_ci. FK/UNIQUE=1, autocommit=1, strict mode and NO_ENGINE_SUBSTITUTION present; PROCESS/SHOW DATABASES visibility and metadata-lock instrumentation available. No unknown target session, other target transaction or foreign target metadata lock at either snapshot. Owner assurance remains a separate operational gate, not inferred from Sleep.

| Metric | Before | Final | Post-migration expected, **not attained/not run** |
|---|---:|---:|---:|
| Tables | 24 | 24 | 26 |
| Columns | 220 | 220 | 241 |
| FK | 47 | 47 | 48 |
| PK | 24 | 24 | 26 |
| UNIQUE | 16 | 16 | 17 |
| Nonunique indexes | 40 | 40 | 42 |
| ENFORCED CHECK | 2 | 2 | 5 |
| Identity | 22 | 22 | 23 |
| Helper procedures | 0 | 0 | 1 |
| Views/events/triggers/cross-schema FK | 0 | 0 | 0 |

All **47 physical FK parents remain inside Email**. `users.credential_version`, both reset tables and helper remain absent. No unexpected schema drift or partial DDL. Source canonical digest is unchanged:

```text
75ABC62BF2F01997714B5A7948D8D371BA532909DB3966B66DCD641DA1808B8C
```

Native ordered metadata fingerprint remains **9BAA44B932DFCAD71C4F2A25CEBDFD13000DD05CCC67CC12A25D3369EC6FF115**. The final SELECT also confirms **ackAbsent, operatorPinAbsent, helperPinAbsent, restoreEvidenceVarAbsent all true**. No safety acknowledgment was assigned.

Every value below is a real COUNT(*), at both timestamps. There cannot be “26 zero counts” because two tables were not created; missing tables are not reported as empty tables.

| Existing table | Before | Final |
|---|---:|---:|
| court_prices | 0 | 0 |
| court_schedules | 0 | 0 |
| courts | 0 | 0 |
| match_participants | 0 | 0 |
| matches | 0 | 0 |
| permissions | 0 | 0 |
| role_permissions | 0 | 0 |
| roles | 0 | 0 |
| sports | 0 | 0 |
| support_contact_grants | 0 | 0 |
| support_conversation_events | 0 | 0 |
| support_conversations | 0 | 0 |
| support_messages | 0 | 0 |
| teams | 0 | 0 |
| time_slots | 0 | 0 |
| tournament_rounds | 0 | 0 |
| tournament_teams | 0 | 0 |
| tournaments | 0 | 0 |
| user_auth_providers | 0 | 0 |
| user_profiles | 0 | 0 |
| user_roles | 0 | 0 |
| user_sport_ranks | 0 | 0 |
| users | 0 | 0 |
| venues | 0 | 0 |

### 10.3 Native stop probe and remaining client blocker

Probe on the fresh connection executed four statements: BEFORE SELECT (reports connection 40/time), SET a **probe-only** SQL string, PREPARE the invalid-JSON SELECT, EXECUTE it. EXECUTE reported the deliberate **3141** error. The following `C2_SENTINEL_MUST_NOT_RUN` SELECT is absent from native action records/results: **stop-on-first-error PASS**. This probe used no migration ACK, helper, table write or advisory lock.

Inspected SQL Editor and SQL Execution preferences read-only. “Continue SQL script execution on errors” was unchecked; new connections use autocommit. SQL Editor exposes keepalive/read/connect timeout settings. The inspected settings do **not** establish that automatic reconnect is disabled. Preferences were cancelled without applying changes.

Reviewed [upstream Workbench SQL editor source](https://github.com/mysql/mysql-workbench/blob/8.0/backend/wbprivate/sqlide/wb_sql_editor_form.cpp): `ensure_valid_dbc_connection` can create a replacement connection when invalid/autocommit is enabled; keepalive/notification paths also include reconnect behavior. This is a reason to require explicit proof; **upstream branch code is not an attestation of the installed 8.0.47 binary or evidence that a reconnect occurred in this run**. No disconnect was injected, no server/process was stopped, and no reconnect/resume was attempted. A stable connection ID during the probes does not prove reconnect is disabled.

The installed native `mysql.exe` help confirms `--skip-reconnect` is available and `--force` means continue after errors. Only offline CLI help was inspected. **No CLI database login, credential/login-path lookup, alternate operator or migration execution was attempted.** A separately verified batch-client execution arrangement is a possible way to satisfy the existing condition; a keepalive timeout change alone would not prove it.

| Native SQL scope | Unexpected errors | Deliberate probe errors | Reported warnings |
|---|---:|---:|---:|
| Two full read-only snapshots | 0 | 0 | 0 |
| Stop-on-error probe | 0 | **1 (3141)** | 0 |
| Password Reset migration / CALL | **NOT RUN** | — | **NOT RUN** |

Native Action Output contains **6 records total**: first snapshot, four probe statements, final snapshot. None is CREATE/ALTER/DROP/TRUNCATE/CALL/business DML; sentinel did not execute. No migration failure or partial DDL is hidden behind the intentional probe error.

### 10.4 Actual write results, evidence and files

| Approved write, conditional on all gates | Actual |
|---|---|
| CREATE INVOKER helper | **NOT EXECUTED; absent** |
| ALTER users / credential_version / CHECK | **NOT EXECUTED; absent** |
| CREATE password_reset_challenges | **NOT EXECUTED; absent** |
| CREATE password_reset_rate_buckets | **NOT EXECUTED; absent** |
| Guard execution/advisory lock/CALL migration | **NOT EXECUTED; no CALL result/apply receipt** |
| Migration ACK/pins | **Not assigned; NULL in final read-only evidence** |

New [C2 blocked-preflight evidence](evidence/email-stage-c2-preflight-blocked-20261117.json), SHA-256 **F8C8128E8138C015266D63B06371756454C432872D5667BDAD945BAC8D35D39F**, contains full before/final definitions, exact counts, hash rechecks, source preservation, six native action records, actual write statuses and blocker. New local ignored directory `.audit-local/email-stage-c2-20261117/` includes CSVs, query/probe text, UI captures, comparison/verifier results, native `execution-log.json`, integrity evidence and offline client help. Old evidence/backup/receipts remain byte-identical.

C2 changes: this report/status references in root README, acceptance plan, Phase 2.5 audit and migration README; new C2 evidence/local files. **Documentation correction:** C1 README's retained-notes extraction accidentally included a duplicate historical runbook with the old ACK/rerun/recovery instructions. Removed that duplicate block while keeping the actual HMAC rotation/retention notes; preserved the pre-correction README locally. The approved SQL artifact/hash, business semantics and all runtime/config/DBML files remain unchanged.

No post-migration SHOW CREATE/26-table comparison is claimed. The prepared postcheck references absent reset tables and was **not executed**. Native constraint DML, runtime/Hibernate validation, fixture cleanup, backend/frontend regression, Gmail/OTP and feature activation remain **NOT RUN in C2**. Existing C1 H2 results were not rerun or promoted to native acceptance. No changes to any source/Rank Seasons/restore database, `.env`, datasource, or the **11 tracked deletions**; no commit/push/merge.

### 10.5 Next gate — resolve client proof, then resume C2 only

The conditional migration approval exists; **do not execute until its no-auto-reconnect condition is demonstrably satisfied**. Provide either verifiable no-reconnect configuration for the execution client, or review an execution arrangement using the installed native client with `--skip-reconnect`, no `--force` and a secure owner-controlled authentication mechanism. Do not send a password/secret; do not export Workbench credentials or copy them into scripts/logs. Any proposed alternate client must account for the canonical script's same-session ACKs, owned operator/idle-helper IDs and complete-file execution, rather than bypassing those guards.

Before resuming, renew the owner stopped-writer window, identify fresh sessions/socket ownership, rehash the unchanged canonical artifact/backup/receipts, rerun full pristine metadata/count/fingerprint gates and prove stop-on-first-error in that actual client/session. If a gate still cannot be established, stop again before DDL. No artifact edits, schema repair, new database, native fixture/runtime testing or Gmail scope is authorized by this follow-up gate. There is no partial schema to recover or migration to rerun from this attempt.

**C2 remains BLOCKED, not DONE/PARTIAL-APPLIED. Stop after this handoff; do not advance to Stage D or Phase 3.**

## 11. CLI no-auto-reconnect readiness — owner-run handoff, no migration

**Overall BLOCKED; offline CLI capability PASS.** Latest owner scope is **READ-ONLY CLIENT READINESS ONLY**, superseding any assumption that the earlier conditional DDL approval authorizes execution in this turn. No CREATE/ALTER/CALL/migration ACK, fixture, runtime, Gmail, Stage A/B rerun or modification of the approved artifact.

### 11.1 Actual local checks

- Branch remains `feat/email-notifications`; all **11 tracked deletions** preserved. Canonical SHA-256 still **0761B60FB988DAF3E8CAF53B2D947B3C96A3DD75759F13489EF3BB647FA00B45**. No SQL guard or runbook execution model was changed to force acceptance.
- Installed `C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe`: file version 8.0.46.0; native `--version`: **8.0.46 for Win64 on x86_64**.
- Isolated offline `--help` invocation with `--no-defaults --skip-reconnect --batch --raw --verbose --show-warnings` succeeded and reported **reconnect FALSE / force FALSE**. It lists DELIMITER support and `--execute` (which disables force/history). This establishes supported options/configuration, not an actual SQL stop test. [Official client options](https://dev.mysql.com/doc/refman/8.0/en/mysql-command-options.html).
- Initial attempts to use `--no-login-paths` produced **unknown option** errors on the installed client; these are offline argument errors, not SQL errors or authentication failures. That option is not used in the prepared commands. `--no-defaults` by itself can still read the encrypted login file, so subsequent offline/native attempts set **MYSQL_TEST_LOGIN_FILE to a new nonexistent task path**, and clear MYSQL_PWD in the task child environment without reading its old value. No existing login-path/cache/env credential is opened by the agent. [Official option-file rules](https://dev.mysql.com/doc/refman/8.0/en/option-file-options.html).
- Direct `.ps1` invocation was denied by local execution policy. No policy was changed and no execution-policy bypass flag used. Normal explicit PowerShell commands performed the offline check/native launch. Owner instructions use pasted commands in a native task console rather than requiring script-file policy changes.

### 11.2 Authorized authentication attempt and cancellation

Owner explicitly authorized **root / localhost:3306 / `mysql.exe --password`**, only with the owner entering the password directly into a native prompt. Launched visible native client **PID 1932** with no password value in arguments and only read-only metadata plus a controlled 3141 probe in `--execute`. No migration text was included. Standard output/error destinations were new ignored files; no transcript, credential cache lookup or agent password entry.

Owner reported **“Không thấy prompt an toàn; dừng và gửi lệnh tự chạy.”** Stopped only this owned pending mysql **client**, after checking PID/process name/creation time against its launch receipt. This was cancellation of an unproven authentication attempt, **not a disconnect test**, SQL KILL, MySQL server stop/restart or backend action. Both output files are **0 bytes**; the launcher exit receipt has no usable native success code and must not be treated as 0/PASS.

Therefore:

| Check | Actual result in this round |
|---|---|
| Installed CLI/no-reconnect/force option parsing | **PASS offline** |
| CLI root authentication | **NOT PROVEN — owner handoff required** |
| CLI SELECT server UUID/schema/current full metadata | **NOT PROVEN / no SQL results captured** |
| CLI 3141 and sentinel stop behavior | **NOT RUN OR NOT EVIDENCED**, not PASS |
| CLI DELIMITER SELECT parser test | Prepared, **NOT RUN** |
| Combined helper/operator migration guard | Source analysis only, **NOT TESTED LIVE** |
| Deliberate disconnect/reconnect test | **NOT ATTEMPTED**, forbidden by scope |
| Migration ACK / DDL / CALL / business DML | **None** |

The Workbench 3141 PASS and 24-table schema snapshot in section 10 remain historical; they are **not** CLI test results or a refreshed Email inventory for this turn. No current-schema PASS is claimed.

### 11.3 Secure owner-run commands and requested evidence

[Owner-run instructions](email-cli-owner-readonly-instructions.md) contain exact PowerShell commands to run in the owner's own native console, first identity-only and then a separately authenticated full read-only run. Password is entered at the native prompt only, never as an argument, environment value, file, chat message or transcript. Stderr stays on the owner's console; SQL metadata goes to a new local result file using `--result-file`.

Prepared **read-only** file: `docs/database/client-readiness/20261117_email_cli_readonly.sql`, **14,698 bytes**, SHA-256 **E07D6FAFE2C4E62D865E641409BD9E89164524FC0ADBB9EFDD3ADD50F3D34DEC**. It is not a migration: DELIMITER $$ / SELECT marker / DELIMITER ;, full canonical preflight SELECT, connection/ACK-absent SELECT, probe-only SET/PREPARE/EXECUTE invalid-JSON SELECT, sentinel. No CREATE/ALTER/CALL/GET_LOCK/business DML or migration ACK assignment.

Expected owner evidence: verified UUID/version/target, complete current definitions/counts/fingerprint, `CLI_DELIMITER_OK`, connection ID and ACK absent; one native **3141** error, nonzero exit (normally 1), and no sentinel execution/output. Preserve any earlier error; no silent retry. Stop if identity differs, a password prompt is unsafe, the client exits 0 or sentinel runs. Return reviewed metadata/result file and error/exit code only, never credentials. Native `--batch`/`--execute` avoid history files. A no-reconnect flag does not require deliberately breaking a live connection to test it.

[CLI readiness evidence](evidence/email-cli-readiness-20261117.json), SHA-256 **23D15AE44E95E729140E4054355BF897EA848A6F65021394481E2A53CD2CD6CB**, records offline checks, native launch/cancellation, empty logs and unverified outcomes. New `.audit-local/email-cli-readiness-20261117/` preserves attempt receipts/logs and helper code; old C1/C2/backup evidence untouched. No new automated backend/frontend tests; none needed to claim CLI SQL execution that did not occur.

### 11.4 Canonical SQL compatibility and session constraints

**No canonical SQL edit appears necessary in principle**, but the CLI workflow needs live verification and owner approval. MySQL CLI recognizes DELIMITER and sends an entire stored-program definition together; internal semicolons are not separate client statements while $$ is active. Reset to `;` precedes the CALL. This is documented in [Defining Stored Programs](https://dev.mysql.com/doc/refman/8.0/en/stored-programs-defining.html); the prepared SELECT-only test can exercise delimiter parsing without creating a routine. Neither documentation nor that parser test compiles/executes this migration's procedure.

- SQL guards check IDs, same username, helper Sleep, DB NULL/exact Email and absence of extra sessions/transactions/physical locks. They do **not** inspect executable name or require a Workbench process. Thus an owned idle CLI root helper can satisfy the SQL predicates; the existing runbook describes a Workbench helper and must be explicitly updated/reviewed for the approved CLI workflow rather than silently relabeled.
- Keeping both Workbench Email sessions **plus** CLI operator gives two other target sessions; only one may be the helper, so the guard rejects. Do not move sessions to another default DB just to hide them, KILL them, or relax SQL. Proposed clean topology after approval: close the owned Workbench connection normally, preserve buffers/logs, then use **two owned CLI processes**: an idle root helper on Email and a batch root operator. Unknown/unowned sessions still block. Verify ports/PIDs/MySQL IDs afresh; do not reuse 39/40 or a probe's old ID.
- Helper performs only identity SELECT and then stays idle, same user and NULL/Email DB; no transaction/metadata locks. It must remain alive through guarded CALL. Operator owns exactly one connection for the execution window: fresh full preflight → externally verified IDs/ownership and writer window → approved session preamble/ACKs → entire unchanged canonical file → read-only postcheck. Never set ACKs in one `mysql -e` process and run the file in another: session variables disappear and IDs differ.
- A successful stop-on-error **batch probe exits** at the intentional error. Do not reconnect and continue migration from that failed process. Use a separately identified fresh execution process, recheck every gate, then proceed only after final approval. No deliberate error should precede migration in that process.
- Future execution should feed the complete original file through one controlled batch input stream after the preflight/approval gate, preserving DELIMITER/newlines and verifying the approved bytes. Do not split procedure statements, use `--force`, automatic retries, `--init-command` ACK replay, multiple independent `-e` invocations, or a SOURCE wrapper whose error handling has not been verified. The input controller/owner procedure must be reviewable before execution approval; it has not been implemented or executed here.
- Existing advisory lock and inner guard remain intact; CLI changes do not make DDL atomic. Keep original partial-DDL recovery policy. A changed topology or unverified client is a gate failure, not permission to repair the SQL.

### 11.5 Remaining gate and conditional execution plan

**Current action: owner runs only the supplied read-only instructions and returns reviewed results. Overall remains BLOCKED.** Then verify native stop/error/DELIMITER behavior and fresh source state. No permission to execute migration is inferred from this readiness turn.

For a later **final C2 execution approval**, present the verified batch invocation and input controller/owner-run procedure, exact two-CLI session/ownership model, secure direct password entry, and unchanged canonical hash **0761B60FB988DAF3E8CAF53B2D947B3C96A3DD75759F13489EF3BB647FA00B45** on localhost:3306/Email/UUID **24841f12-98af-11f1-b17e-047c16aa0506**, MySQL 8.0.46. Renew writer/ddl-auto-stop assurance; recheck backup/restore evidence and full pristine 24/220/47 baseline fingerprint/24 zero counts/no reset objects, settings/privileges/locks/sessions in the actual execution window. A runner must hold the same operator connection while its metadata/ownership results are reviewed before any ACK or canonical bytes are sent.

Only after that approval and gates could the authorized write set be one retained helper + ALTER users + two CREATE TABLE, followed by the full read-only 26-table postcheck. On any error/disconnect/unknown state stop; no reconnect/resume/rerun, cleanup or forward fix. No fixture/runtime/Gmail/Stage D/Phase 3. **No new migration diff/hash is proposed because the canonical artifact was not changed; CLI topology and execution readiness are still unproven. Stop after this handoff.**

## 12. Owner CLI result review — full file verified, execution still BLOCKED

**Client readiness PARTIAL; Stage C2 execution BLOCKED BEFORE DDL.** Owner ran read-only CLI manually with direct native password entry and supplied the result path. Agent read/analyzed the **entire** file and performed only a read-only Windows socket ownership lookup; no new database connection/query, migration ACK, DDL/CALL or process/session shutdown occurred in this review. No native password/credential was requested, read or stored.

### 12.1 Input provenance and separate attempts

Reviewed `.audit-local/email-cli-owner-20261117T140844776/readonly-results-retry.txt`: **90,922 bytes, UTF-8, 196 split lines**, SHA-256 **3D8FBAE9D18FFAC6F7C03F5946446993EEA44FC3B9D0F62FC9FCA78691CE5E40**. Its directory contains only this result and `exit-code.txt`; **no stderr file** was supplied. Both files were preserved unchanged.

`exit-code.txt` contains **7**, corresponding to the first attempt that owner reports failed on unsupported `--result-file`. It is **not** a retry exit receipt. In this conversation owner provided a PowerShell transcript explicitly printing **Probe exit code: 1** and this retry result path; retain that as **owner-provided console evidence**, separately from the old file. Owner also reports identity exit 0 and CLI 8.0.46/reconnect FALSE/force FALSE. Those invocation/identity facts are not an extra native identity receipt embedded in the stdout file; the metadata itself independently verifies server version/UUID/schema.

**Instruction correction:** the earlier `--result-file` recommendation was incorrect for this client. Updated [owner instructions](email-cli-owner-readonly-instructions.md) save stdout using `Out-File -Encoding utf8`, immediately capture LASTEXITCODE to a new `probe-exit-code.txt`, leave stderr/native password prompt visible, and request the actual diagnostic line associated with that attempt. No execution-policy change, password logging or old-file overwrite is needed. Do not reconstruct the missing stderr from an expected error string.

### 12.2 Full metadata and canonical comparison — PASS

Parsed all **51 result rows**: context, fingerprint, health, **24 complete table definitions**, **24 exact COUNT(*) rows**. This is a full semantic comparison, not just the owner's filtered excerpt or fingerprint string. Compared names/table type/engine/comment/collation/identity counter; complete columns/ordinal/types/lengths/precision/null/default/extra/generated/charset/collation/comments; full PK/UNIQUE/regular index names/key order/visibility/prefix/expression; every FK endpoint/actions/parent schema and complete CHECK expressions/enforcement.

**3,691 leaf comparisons, 0 mismatch** including schema/health/session/log checks. Every core definition matches Stage A and every count is zero. Source canonical schema digest remains **75ABC62BF2F01997714B5A7948D8D371BA532909DB3966B66DCD641DA1808B8C**. Native ordered-token fingerprint is exactly **9BAA44B932DFCAD71C4F2A25CEBDFD13000DD05CCC67CC12A25D3369EC6FF115**. These two digest algorithms remain distinct.

| Check | Actual |
|---|---|
| Source snapshot UTC / UTC+07 | **2026-11-17 14:11:42.732504 / 21:11:42.732504** |
| Subsequent CLI identity/ACK SELECT | **14:11:43.168402 UTC / 21:11:43.168402 UTC+07**, same session **48** |
| UUID / port / schema / server | 24841f12-98af-11f1-b17e-047c16aa0506 / 3306 / sporthub_j2ee_email_testing / 8.0.46 |
| Schema charset/collation | utf8mb4 / utf8mb4_0900_ai_ci |
| Tables / columns / FK | **24 / 220 / 47** |
| PK / UNIQUE / nonunique indexes | **24 / 16 / 40** |
| CHECK / ENFORCED CHECK / identity | **2 / 2 / 22** |
| All 24 exact row counts | **0 each**; complete named inventory in evidence |
| Views / routines / triggers / events / cross-schema FK | **0 each**; all **47 physical parent schemas = Email** |
| users.credential_version / both reset tables / helper | **Absent** |
| FK / UNIQUE / autocommit / strict / NO_ENGINE_SUBSTITUTION | 1 / 1 / 1 / enabled / enabled |
| PROCESS/SHOW DATABASES visibility / metadata lock instrumentation | Available/enabled |
| Other target transactions / foreign target metadata locks | **0 / 0** at supplied snapshot |
| Migration ACK absent | **1**, independently present in actual CLI SELECT result |

This is a verified **owner-run snapshot**, not continuously current state. No user/password/provider row data was selected. Empty-schema comparison does not demonstrate real-data preservation, Password Reset constraints/runtime or a migration apply.

### 12.3 DELIMITER, native statement sequence, sentinel and missing stderr

Parsed all six verbose native statement blocks and matched each, normalizing only whitespace/trailing terminators, to the prepared read-only SQL:

1. DELIMITER SELECT marker, with actual result **CLI_DELIMITER_OK**.
2. Full 51-row metadata SELECT.
3. CLI identity/ACK-absent SELECT, session 48.
4. Probe-only SET containing the invalid-JSON SELECT.
5. PREPARE cli_readonly_probe.
6. EXECUTE cli_readonly_probe, followed by end of supplied stdout.

**Sentinel evidence PASS in the complete stdout:** zero occurrences of `CLI_SENTINEL_MUST_NOT_RUN`, no SELECT echo and no result. In this verbose record the execution sequence stops at EXECUTE, before the sentinel; the full file corroborates the owner's filtered result. No CREATE/ALTER/CALL/business DML appears among the executed/echoed statements. DELIMITER parsing is demonstrated by SELECT only, not procedure compilation.

**Actual SQL error 3141 remains UNVERIFIED.** The stdout contains no `ERROR 3141` or other native ERROR line; the subsequent user transcript repeats exit code 1/path/filtered stdout but also contains no actual stderr diagnostic. The statement should produce 3141 under the intended probe, but expected behavior is an inference, not a captured error result. Exit 1 plus no sentinel supports termination before the sentinel; it does not independently establish whether the cause was that exact SQL error versus another failure. Therefore **do not declare complete native 3141 stop-on-first-error acceptance PASS yet**. Native stderr (or a clearly attributed actual console diagnostic) is still needed; do not reuse Workbench's old 3141 proof as CLI proof. No probe was rerun by agent.

**Warnings are not zero:** full stdout records **two warning 1287 lines** deprecating `INFORMATION_SCHEMA.PROCESSLIST`. These are known metadata compatibility warnings, not data drift or a native constraint failure. Disclose and obtain owner acceptance of this specific known warning in any final gate; unexpected warnings still require a stop/review. Do not change the frozen canonical SQL to suppress them or quietly report zero warnings. Exact native SQL error count cannot be independently audited without stderr.

### 12.4 Sessions 8, 9, 48 — guard rejects this topology

| Session in supplied MySQL snapshot | Host/port | State | Interpretation |
|---|---|---|---|
| 8 | localhost:56535 | root, Email, Sleep | Idle snapshot; ownership requires external proof, not Sleep alone |
| 9 | localhost:56536 | root, Email, Sleep | A second other target session; cannot both be the one permitted helper |
| 48 | localhost:59060 | root, Email, Query | The actual owner-run CLI SELECT/probe operator; not a reusable future operator ID |

At **14:17:19.9463916 UTC / 21:17:19.9463916 UTC+07**, read-only OS lookup found ports **56535/56536** owned by **MySQLWorkbench PID 15392**, ::1:3306. No established socket for **59060** was found then, consistent with the owner-reported CLI exit. This identifies the **current matching ports/process**, not a new MySQL PROCESSLIST or proof that historical IDs cannot be reused. Do not equate these sessions to earlier phase sessions merely because IDs are again 8/9; the ports/PID differ from older evidence.

For operator 48 the canonical guard permits only one other helper. Choosing helper 8 leaves 9 disallowed; choosing 9 leaves 8 disallowed. Thus **the supplied three-session topology does not satisfy the execution guard**, even though metadata/transactions/locks are otherwise clear. No KILL, close, schema-label change or permission change was performed. Do not hide one session by selecting another schema just to bypass the inventory rule.

Proposed topology after explicit owner agreement: normally close the owned Workbench connection (both sessions), preserving buffers/logs; open **two owner-authenticated CLI root processes**, one independently identified idle helper with NULL/Email DB and one fresh batch operator on Email. Recheck MySQL IDs plus OS ports/PIDs, same username, helper Sleep, no target transaction/foreign lock/extra session. Source SQL does not require the helper's executable to be Workbench; the approved runbook workflow must nonetheless be explicitly reviewed for this CLI helper. No canonical SQL/guard change is proposed. A validated same-connection input procedure remains required; do not set ACKs in one CLI process and execute migration in another.

### 12.5 Evidence, limitations and conditional final gate

New [owner CLI review evidence](evidence/email-cli-owner-review-20261117.json), SHA-256 **431FA75E3E3A9D03DA119441AA6128A8A12C764B2629F3DA536D89EF3E3A34A8**, contains full definitions/counts/comparison, all six verbose statements, exact warnings, separate exit provenance, socket lookup, preserved owner-file hashes and remaining gaps. New ignored `.audit-local/email-cli-review-20261117/` contains verifier, full comparison and socket evidence. Both owner files and old receipts/backups are unchanged. Files updated: this report and corrected owner instructions; new evidence JSON. No Maven/frontend/runtime/native constraint tests rerun for this file/evidence audit.

**Not ready to request unconditional Stage C2 execution approval.** Remaining items:

- Obtain actual retry stderr diagnostic attributable to session 48/path/exit 1, if retained; otherwise owner may choose a newly logged **read-only** probe with secure native prompt and correct separate exit receipt. Do not fabricate/rewrite `exit-code.txt=7`. No automatic rerun here.
- Review/approve exact two-CLI operator/helper setup and a concrete same-connection batch input procedure/controller that exposes fresh metadata/ownership before any ACK/file bytes are sent. The probe process has already ended; no continuation from it.
- Renew owner writer/ddl-auto/seeder-stop window and all original backup/hash/server/version/settings/visibility/metadata/24 zero-count/fingerprint/no-reset-object/session/lock gates at execution time. Accept specifically warning **1287**; no blanket warning waiver.

Only then present the **final execution approval gate** for unchanged canonical hash **0761B60FB988DAF3E8CAF53B2D947B3C96A3DD75759F13489EF3BB647FA00B45**, exact localhost:3306/**sporthub_j2ee_email_testing**, UUID **24841f12-98af-11f1-b17e-047c16aa0506**, MySQL **8.0.46**: one complete guarded execution, one retained INVOKER helper + ALTER users + two CREATE TABLE, then full read-only 26-table postcheck. Stop/preserve state on any error/disconnect/mismatch; no reconnect/resume/rerun/cleanup/forward fix. No fixture, runtime, Gmail, other database or Stage D/Phase 3 scope. **This turn does not grant or exercise that execution permission.**

Canonical artifact remains byte-identical, no migration ACK assigned, no database change by agent. Branch unchanged; **11 tracked deletions** preserved; no commit/push/merge. **Stop after readiness handoff.**

## 13. Final-blocker readiness: minimal native probe and offline input controller

**PARTIAL readiness; execution remains BLOCKED.** Owner accepts the two known **1287 deprecation warnings in metadata reads only**. This does not waive new warnings/errors or warnings in migration execution. Current task authorizes preparation/offline tests and owner-run read-only probes, **not migration execution or ACK assignment**.

### 13.1 Minimal 3141 proof — prepared, actual result pending

Added [minimal SQL probe](../database/client-readiness/20261117_cli_3141_probe.sql), **468 bytes**, SHA-256 **BCDE3C66B12E249F134145E5108F92BA19B401C3E419312BF10197F84904BDBC**. It executes only identity SELECT, probe-local SET/PREPARE/EXECUTE invalid JSON and sentinel. No business table data, DDL, CALL, GET_LOCK or migration variable assignment.

Added [owner-run PowerShell block](../database/client-readiness/Invoke-OwnerCli3141Probe.ps1), SHA-256 **37FB25D19DEB0FAF5BE447BD789C8BD7981628B92862CA74D7F1C3024D529908**. At owner's request the **concrete complete commands were also supplied inline in chat** for manual paste into a native PowerShell console. Do not invoke a blocked .ps1 file, change Execution Policy, use Bypass or enter a password anywhere except mysql's native prompt.

The process inherits console stdin (not read or redirected by wrapper), uses `--password` without value and no-defaults/no-reconnect/no-force, with nonexistent child login-file path and MYSQL_PWD cleared. It drains stdout asynchronously and mirrors native stderr character-by-character to avoid hiding a prompt lacking a newline. It persists **only filtered numeric ERROR/warning diagnostic lines**, stdout and corresponding PID/timestamp/exit/probe-hash receipt, never password input or a transcript. Each run uses a new `.audit-local/cli-3141-<UTC>/`; old exit-7/exit-1 logs stay immutable.

Required actual result: exact server UUID/Email/version in identity SELECT, native `ERROR 3141`, nonzero exit (normally 1), no sentinel echo/result and matching receipt/probe checksum. Empty diagnostic, other error, interruption or no safe prompt is not PASS. Inherited-console authentication/mirroring has **not** been tested live by agent; owner must cancel if no safe prompt. Windows process stream behavior follows [Microsoft ProcessStartInfo documentation](https://learn.microsoft.com/en-us/dotnet/api/system.diagnostics.processstartinfo?view=netframework-4.8.1); documentation/syntax checking does not prove this exact native handoff succeeds on the owner's terminal.

**No new native result directory was available at evidence packaging. Actual SQL 3141 remains PENDING, not PASS.** No probe was launched by agent in this turn and no old missing stderr was reconstructed. PowerShell 5.1 AST syntax check passed without executing the native process.

### 13.2 Two-session procedure and offline controller — implemented scope

New [session/input procedure](../database/client-readiness/email-c2-cli-session-procedure.md) specifies:

1. Owner saves buffers/logs and normally closes owned Workbench connection when preparing the final window; no KILL, unknown-session close or hiding DB labels.
2. Two separately authenticated CLI root processes, one helper idle on NULL/Email DB and one persistent batch operator on Email. Secure native password entry; no stored credential access. Fresh MySQL IDs must map to current OS ports/PIDs/start times, not old IDs 8/9/48.
3. Full read-only preflight plus connection fence in the operator; process/input stays open while owner reviews full metadata, ownership, backup/restore hashes and stopped-writer window. No ACK before final authorization. Helper stays Sleep with no transaction/target metadata locks; extra target sessions still block.
4. After a future explicit execution approval and fresh gates only: same operator process receives the four approved preamble statements, then the complete unchanged canonical bytes exactly once; wait for native CALL/diagnostics before read-only postcheck. No independent `-e` processes per stage, ACK via init-command, unverified SOURCE wrapper, script splitting or auto-reconnect/resend.

Implemented `sporthub-api/scripts/email-c2-input-controller.cjs` as an **offline controller core**, not a native-process/MySQL adapter. It has **no process spawning, sockets, authentication, live send or execution switch**. Its state gates permit only the pinned read-only preflight until review, then assemble a proposed ACK/canonical batch **in memory under an offline simulation approval**. This is not assignment of ACKs to MySQL and not an apply receipt.

Controller pins/rechecks canonical SHA, exact preflight hash, full definitions recomputed digest, native fingerprint/counts, identity/settings/visibility/locks/absence checks, two-session topology/current OS ownership, backup evidence/writer assurance, native client/probe proof, fresh same-ID fence and owner scope. It refuses reconnect/reattach, duplicate staging, changed operator, stale/malformed evidence or schema drift. Every failure is terminal STOPPED. Only metadata warning 1287 is permitted under the owner's acceptance; migration warnings/errors still stop. Canonical DELIMITER/guards/whitespace remain byte-identical.

**Boundary still requiring live verification:** a same-connection native input adapter must implement and demonstrate a read-only two-fence hold/release handshake and secure native password entry before any execution approval becomes READY. The offline core does not establish native stdin framing, authentication, continuous output drain or long-lived child-process behavior. No such live adapter is claimed implemented or tested here. The proposed procedure makes this gap explicit; do not wire an unreviewed transport directly to its staged buffers.

### 13.3 Offline test evidence

```powershell
node --test sporthub-api/scripts/email-c2-input-controller.test.cjs
```

**Final result: 22 tests PASS, 0 fail, 0 skipped.** Tests cover hash tampering, no ACK/DDL before gate, exact whole canonical/DELIMITER preservation, one-shot staging, extra Workbench session, operator switch, wrong UUID, stale metadata, nonempty core, changed/forged definitions, missing backup/writer/visibility proof, helper not idle, pre-existing ACK, disconnect/no-resume, missing native 3141 proof, metadata-only 1287 policy, arbitrary preflight SQL, wrong approval and malformed proof terminal behavior.

Fixtures explicitly use synthetic session/PID/port/time values with an in-memory copy of previously reviewed metadata. No MySQL process/connection/query/ACK/DDL/CALL, fixture DML or fake APPLIED result. These tests do **not** upgrade the owner's old stderr gap or establish live topology. Intermediate development test failures were corrected (updated pinned-preflight fixtures and an overbroad test regex that matched `CHARACTER SET`); all intermediate/final logs are retained, with final pass/fail totals distinguished in evidence. No Maven/backend/frontend/runtime/Gmail/native constraint tests were rerun.

New [controller readiness evidence](evidence/email-c2-controller-readiness-20261117.json), SHA-256 **72859553E24CA68195DA0AA2CE5F795A2F617A0C826172154D96D87C2AD5DD80**, records file hashes, test history/final totals, pending native proof, offline-only boundary and preserved 11 deletions. Final TAP hash **0AE371CC85BF5424D6CC237DDBC2965C780CE3EE4AF5529789D3739008A8AEC2**. Controller core SHA-256 **0687C3AF0D34E985246D3182F05164F9C09FDCC2FB12EE52FB55BBDBCA94EA1B**; test source SHA-256 **FB26994CD415E4C8D5CC92D08518EA65C5BF6DA7A41B4FDBFBB657FBA1D5F62A**. No new current-schema PASS: this turn used offline metadata fixtures only.

### 13.4 One conditional approval gate — not yet READY

**Do not request/exercise C2 execution until** actual native 3141/exit/sentinel evidence is reviewed, a reviewed native same-connection adapter demonstrates the read-only two-fence hold on the two owned CLI processes, and original immediate pre-write gates are fresh. Owner keeps writers/ddl-auto/seeders stopped; verify exact server UUID/version/schema/settings/visibility, owned sessions/ports/PIDs, no unknown transactions/target locks, applicable backup/restore receipt/hashes, full pristine baseline/fingerprint/24 zero counts/no reset objects. Metadata 1287 acceptance is limited to metadata reads; new or migration warnings/errors stop for review.

The final execution approval must name exact reviewed live-adapter/controller hashes and command arguments, **localhost:3306/sporthub_j2ee_email_testing**, UUID **24841f12-98af-11f1-b17e-047c16aa0506**, MySQL **8.0.46**, and unchanged canonical **0761B60FB988DAF3E8CAF53B2D947B3C96A3DD75759F13489EF3BB647FA00B45**. Proposed write set remains only **one retained INVOKER helper + ALTER users + two CREATE TABLE**, complete guarded file once, then full read-only 26-table postcheck. No auto-reconnect, rerun, repair, cleanup, restore, fixture/runtime/Gmail/other-database or Stage D/Phase 3 scope. Stop/preserve logs/state on any error/disconnect/partial DDL/mismatch. **Current status remains BLOCKED; no ACK or migration execution in this readiness turn.**

## 14. Automated native CLI probe attempt — cancelled, no native PASS

**BLOCKED — safe native password prompt unavailable.** Owner authorized automated **read-only native probe ONLY**, with direct owner password entry and an explicit stop condition if no safe visible prompt. Re-read section 13 and both complete probe files before launch. No SQL edit, authentication bypass, fallback credential source or scope expansion.

### 14.1 Reviewed inputs and visible-console launch

- Branch remained `feat/email-notifications`; **11 tracked deletions** preserved.
- SQL probe SHA-256 **BCDE3C66B12E249F134145E5108F92BA19B401C3E419312BF10197F84904BDBC** and wrapper SHA-256 **37FB25D19DEB0FAF5BE447BD789C8BD7981628B92862CA74D7F1C3024D529908** matched reviewed bytes. Full SQL contains only identity SELECT, the probe-local SET/PREPARE/EXECUTE and sentinel; no migration ACK, DDL/DML or CALL.
- Canonical migration SHA-256 remains **0761B60FB988DAF3E8CAF53B2D947B3C96A3DD75759F13489EF3BB647FA00B45**; it was neither modified nor run.
- At **2026-11-17 14:46:20.7612531 UTC / 21:46:20.7612531 UTC+07**, launched a normal visible native PowerShell, **PID 17876**, with title `SportHub C2 - READ-ONLY CLI 3141 - owner password only`. Reviewed commands were delivered inline with `-NoProfile -NoExit -EncodedCommand`; encoding is only command delivery, contains no credential value, and is not an execution-policy override. No .ps1 invocation, policy change or Bypass flag.
- Wrapper created `.audit-local/cli-3141-20261117T144621118/` and native **mysql.exe PID 17488**, parent 17876. Read-only process metadata verified that relationship; no command-line/input content was inspected. An initial unprivileged CIM read was denied; a reviewed read-only escalation obtained only names/parent/child IDs.
- Invocation uses root, localhost:3306, exact Email schema, `--no-defaults --skip-reconnect --batch --raw --verbose --show-warnings --password` without a value, no `--force`; child login-file path is nonexistent and MYSQL_PWD is overridden empty without reading its value. No GUI terminal/password automation, `.env`, credential-cache or login-path access. Console stdin/password input was never captured or supplied by agent.

Owner initially reported seeing the prompt, then explicitly reported that it was **not visible**. The later report controls the visibility gate. A process/window launch is not proof that the owner can safely authenticate. No credential material from the conversation was copied into commands, scripts, logs or evidence. Current command tools do not provide a private input channel into this console that also satisfies the owner's no-command/script/tool-history credential requirement.

### 14.2 Cancellation and actual three-file evidence

Stopped only the owned pending **mysql client PID 17488**, after checking executable/parent again, to end the unsafe waiting attempt. No SQL KILL, MySQL service/server stop, backend stop or disconnect fault test. The initial Stop-Process cmdlet raised a **NullReferenceException** without stopping the client; the equivalent .NET Process API then completed this local client cancellation. This operational cmdlet error is not a SQL error or 3141 evidence. Parent PowerShell was left at its normal console; no other process/session was terminated.

| Actual file / value | Result |
|---|---|
| stdout.txt | **0 bytes**, no identity or SQL statement/result |
| native-diagnostics.txt | **0 bytes**, no native 3141 or other diagnostic |
| receipt.json | **404 bytes**, mysql PID **17488** |
| StartedAtUtc | **2026-11-17T14:46:21.3415656Z** (21:46:21.3415656 UTC+07) |
| FinishedAtUtc | **2026-11-17T14:53:18.4304825Z** (21:53:18.4304825 UTC+07) |
| exitCode | **-1**, local cancellation, not expected SQL probe exit 1 |
| sql3141Present | **false** |
| sentinelAbsent | **true**, vacuous with empty stdout; **not** stop-on-error PASS |
| Receipt probe hash | Matches exact approved minimal SQL |

The three files belong to the launched/cancelled attempt; PID, timestamp window and hashes correlate. Both empty-file hashes are **E3B0C44298FC1C149AFBF4C8996FB92427AE41E4649B934CA495991B7852B855**. Receipt SHA-256 is **7A1F8C50A32E70772346F6910EEFAEEC38C53E3B787119E9AD5FDF52B2CF618D**.

Automated verifier read all three files and correctly **did not pass**: identity missing, expected SQL exit missing, native 3141 missing, four approved SQL echoes missing, receipt flags not a successful probe. Server UUID/version/schema and actual SELECT execution are **UNPROVEN for this attempt**; no native SQL error/warning total is inferred from an empty diagnostic file. In particular do not reinterpret forced exit -1 or missing sentinel as successful 3141 rejection. No authentication success, schema preservation, apply result or database receipt was fabricated.

### 14.3 Evidence, separate blocker and stop

New [automated-probe evidence](evidence/email-cli-auto-probe-20261117.json), SHA-256 **8CF421FE09B8C72A6C40B64AED6DC555B737A6BE91B3FE73C2555038607701A7**, contains launch/child/receipt/hash correlation, cancellation record, actual verifier failures, empty native outputs, preserved owner-file hashes and remaining scope limits. Local `.audit-local/cli-3141-auto-launch-20261117T144620613/` contains launch/ownership/cancellation/verifier artifacts. New `.audit-local/cli-3141-20261117T144621118/` contains the three actual files. Old exit-7/exit-1 evidence and previous receipts/backups were not overwritten. No automatic retry or new authentication method was attempted after the failed visibility gate.

Updated file: this report. New evidence JSON/local artifacts only; the reviewed SQL, wrapper, canonical migration, datasource, `.env`, Entities/DBML and controller sources are unchanged in this turn. No new Maven/frontend/offline-controller run: existing **22 PASS are historical offline tests**, not a live transport test.

**Two-CLI/same-connection blocker remains separate and unresolved.** No helper/operator rehearsal or live input adapter was implemented/exercised in this probe-only turn. No migration ACK, CREATE/ALTER/DROP/CALL or business DML was sent. No Rank Seasons/source/restore database changed, no KILL/session manipulation, no commit/push/merge and all 11 deletions preserved.

**Execution gate NOT READY.** A genuinely visible owner-native authentication channel and actual 3141/exit/sentinel evidence are still required; then the owned two-CLI topology/live same-connection read-only hold/fence protocol and all fresh original C2 gates must be verified before requesting final migration approval. This attempt grants no waiver for prompt/credential handling or migration guards. **Stop after this blocked handoff; no Stage C2 migration, Stage D or Phase 3.**

## 15. Owner direct-run probe verified; two-session rehearsal prepared — 18/11/2026

**3141 probe PASS with explicitly attributed evidence; overall C2 execution still BLOCKED.** Read the entire new owner evidence directory `.audit-local/cli-3141-direct-20261117T150556238`. No new native MySQL process/query, password input, connection shutdown or migration was performed by agent during this verification.

### 15.1 Exact files, SQL and native sequence

| Owner artifact | Bytes | SHA-256 |
|---|---:|---|
| stdout.txt | 684 | BD52E4C00CD3DA183F4C73414627AB94BBF473B44682AAE088156D8241C1A0A6 |
| exit-code.txt | 1 | 6B86B273FF34FCE19D6B804EFF5A3F5747ADA4EAA22F1D49C01E52DDB7875B4B |

The exit file actually contains **1**; this is a different directory/attempt from old exit 7 and the cancelled exit -1. Files were preserved byte-for-byte. Probe source hash matches **BCDE3C66B12E249F134145E5108F92BA19B401C3E419312BF10197F84904BDBC**. The verifier parsed every verbose block and compared it, normalizing whitespace/trailing terminators only, against that source:

1. Identity SELECT with actual result marker **CLI_3141_BEFORE**.
2. Probe-local SET @cli_3141_probe containing the approved invalid-JSON SELECT.
3. PREPARE cli_3141_probe.
4. **EXECUTE cli_3141_probe**, last echoed statement, then end of file.

Actual identity: connection **133**, UUID **24841f12-98af-11f1-b17e-047c16aa0506**, MySQL **8.0.46**, schema **sporthub_j2ee_email_testing**. Query timestamp **2026-11-17 15:06:00.848108 UTC = 22:06:00.848108 UTC+07**. This is the prior evening's query, reviewed on 18/11; not a fresh live execution-window snapshot and not a reusable session ID.

`CLI_3141_SENTINEL_MUST_NOT_RUN` has **zero occurrences in the full stdout**, with no sentinel SELECT echo/result. All four echoed statements match the approved read-only/probe-only scope; no migration ACK, business DDL/DML or CALL. No unexpected extra statement/result was found.

### 15.2 Diagnostic provenance — owner transcript, never fabricated stderr

The owner supplies the actual native console diagnostic in the current request:

```text
ERROR 3141 (22032) at line 7
Invalid JSON text in argument 1 to function cast_as_json
```

Source is **owner-provided Windows PowerShell transcript**, corroborated by native stdout ending at the exact approved EXECUTE and the persisted nonzero exit 1. This resolves the prior evidence gap at the explicitly attributed owner-transcript level. It is **not** tool-captured stderr. No `native-diagnostics.txt`, stderr file or native diagnostic receipt was created to impersonate one; full stderr completeness and any additional console diagnostics are not independently verified. No OS PID/port, invocation argument receipt or wrapper timestamp is invented for these two files.

Conclusion: **PASS owner-run identity + exact scope/sequence + attributed actual 3141 + native exit 1 + absent sentinel**. It is not a full metadata refresh, schema/data-preservation check, procedure compilation, migration acceptance or proof of a live input controller. The old cancelled automated attempt remains BLOCKED/failed acceptance in its own evidence; it was not rewritten as successful.

New [direct-probe review evidence](evidence/email-cli-owner-direct-probe-review-20261118.json) records the full input hashes, exact four statements, identity, exit and explicit diagnostic source/limits. The local verifier is `.audit-local/cli-3141-owner-direct-review-20261118/verify.cjs`. It was executed successfully against both entire files, not just selected lines.

### 15.3 Read-only continuation of two-CLI/same-connection design

Updated [session/input procedure section 6](../database/client-readiness/email-c2-cli-session-procedure.md#6-prepared-two-fence-read-only-rehearsal-no-ack-or-migration) with a concrete owner-console rehearsal: two separately authenticated CLI processes, isolated login-file handling/no password value, no `--execute` so the process remains open, no reconnect/force, one helper identity SELECT then idle, operator fence A + full read-only preflight, human review/hold, then fence B in the **same process**. Each console receives SQL SELECT text only; no probe that would deliberately exit the held connection, no ACK, migration or unverified SOURCE.

Added three independently reviewable SELECT-only artifacts:

- `docs/database/client-readiness/20261118_helper_identity_readonly.sql`
- `docs/database/client-readiness/20261118_operator_fence_a_readonly.sql`
- `docs/database/client-readiness/20261118_operator_fence_b_readonly.sql`

Offline scope checks PASS for all three: only identity/fence/processlist SELECT, no SET/DDL/DML/CALL or SQL query-text INFO retrieval. Both operator fences read ACK absence without assigning it. This is a source/scope check, not native SQL execution or a live rehearsal result.

Required live evidence remains: owner normally saves buffers/closes owned Workbench connection; two owned root CLI processes authenticated at native prompts; helper distinct/idle and operator same ID/UUID/schema/version before and after review; MySQL processlist local ports matched to OS PID/process/start-time ownership; no third target session, transaction or foreign target lock; full fresh core definitions/counts/fingerprint/settings. Do not reuse 133 or earlier 8/9/48. No KILL, hide-by-default-schema switch, credential retrieval or process closure was performed by agent in this turn.

**No live consoles or authenticated transport were started here:** automated prompt delivery previously failed, so readiness cannot be promoted by repeating it or reading a secret. The prepared native-console procedure requires the owner's genuinely visible authenticated consoles. Even a successful owner-operated console hold would prove that console model only; an automated stdin adapter needs its own read-only two-fence acceptance. Existing offline core's 22 PASS are historical, not live-transport evidence; no unnecessary Maven/frontend/native-constraint reruns.

### 15.4 Final approval status

**3141 blocker resolved with source qualification; two-CLI/same-connection blocker still open. Final execution gate NOT READY.** Next readiness evidence must show actual helper/operator identity, current OS mapping and same-ID two-fence hold with full current preflight. An execution procedure/adapter must be reviewed and authenticated read-only before any ACK/canonical bytes are sent.

After that, renew all original C2 writer-stop/backup/hash/server/settings/metadata/zero-count/lock gates and present one explicit final execution approval for exact localhost:3306/Email/UUID/version, reviewed transport hashes/arguments and unchanged canonical SHA-256 **0761B60FB988DAF3E8CAF53B2D947B3C96A3DD75759F13489EF3BB647FA00B45**. Proposed writes remain one retained INVOKER helper + ALTER users + two CREATE TABLE, complete guarded file once, then full read-only postcheck. The known 1287 acceptance is metadata-only; errors/new or migration warnings still stop for review. No fixture/runtime/Gmail/other DB/Stage D/Phase 3 scope.

No migration ACK, CREATE/ALTER/CALL, database change, secret read or canonical modification in this turn. Branch remains `feat/email-notifications`, all **11 tracked deletions** remain, no commit/push/merge. **Stop before migration; do not treat this probe PASS as execution permission.**

## 16. Live two-CLI preparation stopped before authentication — 18/11/2026

**BLOCKED. No live two-CLI rehearsal PASS.** Read section 15, procedure section 6, all three SELECT-only files and the entire canonical read-only preflight. Branch verified as `feat/email-notifications`; all 11 tracked deletions and existing changes preserved. The prior owner-run 3141 result remains separately attributed; it is not evidence of new live sessions.

### 16.1 Source and checksum checks

| Artifact | SELECT statements | SHA-256 |
|---|---:|---|
| 20261118_helper_identity_readonly.sql | 1 | A24D9E76B717809F7CA4A1D57A5D92C38F612E2F6AA70B9E800B32DA87F29AE5 |
| 20261118_operator_fence_a_readonly.sql | 2 | DDCA6A957E73A7D998D6387465659FFA98B8087576A902F407BFB3615608EBE0 |
| 20261118_operator_fence_b_readonly.sql | 2 | 7AED5C1CB4FC593E554B0C4939CBD5F57C2CC9BBEE56BB42974A4D16EC1422BB |

Full source review and supplementary offline statement/effect checks PASS. No SET/DDL/DML/CALL, ACK assignment, SELECT INTO file, advisory-lock acquisition, query-text INFO retrieval or SQL client command in these three files. ACK is read for absence only. Canonical preflight SHA remains **6A5964622890BEAA632251E88943D36D80D7B1AB9D024D1ED6A1525D06288388**; canonical migration remains **0761B60FB988DAF3E8CAF53B2D947B3C96A3DD75759F13489EF3BB647FA00B45**. Neither SQL artifact was modified or executed. Offline scope checks are not native MySQL results.

### 16.2 Actual visible-console attempt and stop condition

Computer Use window inventory returned Workbench (window **196832**) and other desktop apps. Workbench process metadata subsequently identified **PID 16188**, session 1. No buffers, credentials or SQL query text were read. Asked owner to save buffers/confirm normal connection closure; no confirmation was received before the console visibility blocker stopped this attempt. No connection/application was closed. Workbench being open does not establish the actual server sessions.

At **2026-11-18T01:59:46.2281190Z / 08:59:46.2281190 UTC+07**, `Start-Process` requested a **Normal/visible** PowerShell with `-NoProfile -NoExit` and a title-only startup command. Returned **PID 21524**, title **SportHub C2 READ-ONLY HELPER 20261118**. Read-only OS metadata confirmed the PowerShell process/session 1, HWND **786522** and title. However, **two subsequent Computer Use window inventories did not return that console**. It was not safe to construct a guessed Computer Use target from the OS handle, type blind commands, or assert that a native prompt could be observed/used. The cause is unverified; no claim that the owner cannot see the OS window.

**Stopped before launching mysql.exe.** No second console, authentication attempt, password entry, hidden retry, alternate credential source, terminal UI typing or SQL was performed. The PowerShell was left idle; it was not terminated. No SQL KILL, service stop, schema switch, disconnect test or permission change. This is a console-targetability blocker before the native-password visibility gate, not a MySQL authentication error or migration failure.

### 16.3 Live evidence and approval status

| Required live result | Actual status this turn |
|---|---|
| Helper/operator native identities | NOT RUN |
| Fence A, full current preflight, review hold, fence B | NOT RUN |
| Same operator CONNECTION_ID/PID/port across hold | UNPROVEN |
| MySQL sessions mapped to OS sockets/ownership | NOT RUN |
| Current server UUID/version/schema/full metadata/fingerprint | UNKNOWN; no new DB query |
| Current transactions/metadata locks and writer gate | UNKNOWN |
| SQL errors/warnings | Not applicable: no SQL sent; not a native PASS |
| Database changes/ACK/migration | NONE sent by this attempt |
| Final C2 execution approval gate | NOT READY |

New [launch-readiness evidence](evidence/email-c2-two-cli-launch-readiness-20261118.json) records actual source hashes, launch/process observations, failed discovery and explicit unverified gates. No stdout/diagnostic/apply receipt was fabricated. No prior backup/evidence/log was overwritten. Historical schema PASS/zero counts/restore proof were not promoted to current live PASS.

Updated [procedure section 7](../database/client-readiness/email-c2-cli-session-procedure.md#7-live-launch-follow-up-and-exact-manual-fallback-18112026) gives the precise fallback: owner opens two usable native consoles using section 6's reviewed command; enters passwords directly; helper identity then idle; operator A plus full SELECT preflight; pause and review/OS mapping; B in the same open client; save complete SELECT-only results in a new directory. No source wrapper, ACK or migration. Do not close Workbench without saving/owner confirmation; the earlier async question is not permission to proceed with an otherwise blocked automatic test.

Files changed in this turn: this report, the session procedure, and the new evidence JSON. No application/SQL/controller/.env/datasource changes, no unrelated regression rerun, no commit/push/merge. All 11 deletions retained. **BLOCKED; stop here.** Rehearsal evidence must be reviewed before presenting any final migration execution gate. Stage C2 execution, native fixture tests, Gmail, Stage D and Phase 3 remain outside this turn.

## 17. Owner-run manual two-CLI rehearsal review — 18/11/2026

**Manual-console hold PASS at the explicitly owner-reported evidence level; full-output review PENDING; automated adapter/C2 execution BLOCKED.** This review accepts the owner's results as an attributed report of an actual run. It does not create native logs or elevate the summary to a tool-observed full-metadata comparison. No new MySQL connection, SQL, process launch/termination, credential access or session manipulation occurred in this review.

### 17.1 Reported results and consistency checks

| Condition | Owner-provided result | Review |
|---|---|---|
| Helper identity/OS mapping | ID **12**, local port **57680**, PID **10588**, mysql.exe | Distinct from operator; PASS owner-reported |
| Operator identity/OS mapping | ID **13**, local port **54798**, PID **24724**, mysql.exe | Distinct from helper; PASS owner-reported |
| Fence A | **2026-11-18 02:20:04.070281 UTC**, ID 13 | 09:20:04.070281 UTC+07; exact timestamp from owner follow-up |
| Fence B | **2026-11-18 02:25:52.019511 UTC**, ID 13 | 09:25:52.019511 UTC+07; **347.949230 seconds**, approximately 5m48s hold |
| Helper at A/B | **Sleep** | PASS owner-reported |
| Migration ACK | absent = **1**, no assignment reported | PASS owner-reported; no ACK sent by agent |
| Target identity | UUID **24841f12-98af-11f1-b17e-047c16aa0506**, Email schema, **8.0.46** | Matches expected values |
| Core metrics | **24 tables / 220 columns / 47 FK** | Matches baseline summary |
| Exact counts | All **24** tables COUNT(*) = **0** | PASS owner-reported; individual count output not supplied |
| Native fingerprint | **9BAA44B932DFCAD71C4F2A25CEBDFD13000DD05CCC67CC12A25D3369EC6FF115** | Matches pinned baseline/controller |
| Locks/transactions/reset objects | No foreign schema locks, no other target transaction, no reset objects | PASS owner-reported |

This establishes the reported **owner-run manual console rehearsal** result. It does **not** establish an automated input-controller transport test: human paste into a held native console does not test adapter stdin framing, concurrent stdout/stderr draining, review/release control or no-relaunch behavior. The earlier automatic console-discovery failure remains a separate result; manual success resolves owner access to a usable native console, not agent access to that transport.

### 17.2 Evidence provenance and missing output

Listed recent/rehearsal-named `.audit-local` directories; no new matching manual rehearsal directory was found. Owner subsequently confirmed that full output had **not been saved to files**, supplied microsecond timestamps/ACK absence at both fences, and requested capture instructions. The owner mentions earlier ChatGPT output, but complete output blocks are not available to this review; no access to another transcript is assumed. **No repeat of the completed manual run is requested.** Prepared `.audit-local/email-c2-manual-rehearsal-20261118/README-capture.md` only: save existing console scrollback as `helper-identity.txt`, `fence-a.txt`, `full-preflight.txt`, `fence-b.txt`, `os-ownership.txt`, with complete headers/rows/JSON and optional provenance notes. No native-output placeholders were generated. If a block is lost, retain the limitation rather than infer it or silently rerun SQL.

Still unverified independently for this particular run: full statement sequence; before/after UUID/schema/version/PID/port continuity; root usernames and exact absence of a third target session; process start times; all 24 individual counts; complete table definitions/PK/UNIQUE/index/CHECK/identity; health/settings/visibility/instrumentation; warning/error totals and actual CLI flag receipt. The matching reported fingerprint supports consistency but is not a substitute for receiving/parsing the output. No new **3,691 comparisons / 0 mismatch** claim is made: that count belongs to an earlier review.

New [owner-manual review evidence](evidence/email-c2-owner-manual-rehearsal-review-20261118.json) stores only the owner's reported values, local integrity checks, derived **347.949230-second** interval (initial whole-second summary rounded to approximately 348) and explicit verification limits. It is a **review record, not native stdout/stderr, a migration receipt or an apply result**. Old probe/launch/backup/evidence files remain unchanged.

Owner's later response confirming saved buffers and allowing normal closure of their Workbench connection is now recorded. No agent closure occurred. That permission is not evidence of current MySQL topology and does not waive fresh ownership checks.

### 17.3 Remaining blockers and narrow next test

1. **Output-review blocker:** obtain the saved output path and compare full metadata/counts/PROCESSLIST/OS mapping offline, with checksums and actual diagnostic provenance. Manual continuity is already accepted at the owner-reported level; do not repeat the manual experiment or native 3141 probe merely to produce another summary.
2. **Automatic transport blocker:** source inspection confirms `email-c2-input-controller.cjs` remains offline-only. No production/live adapter was found in the reviewed controller/procedure. A small SELECT-only adapter needs review and one real input-transport rehearsal; its safe native owner-authentication mechanism must be usable with that transport. Do not inject credentials, attach through an unreviewed mechanism or assume manual input tested an automated adapter.
3. **Future execution gates:** renew server/hash/backup/restore/current full-schema/24-zero-count/session/settings/locks and owner writer-stop checks immediately before any future write, and obtain final approval for the exact execution transport. Historical IDs **12/13** are not constants to insert into the migration. The reported **348-second hold exceeds the existing controller's 120-second metadata freshness window**: valid continuity evidence, but unsuitable as an immediate execution snapshot. No timestamp/TTL change or automatic refresh/reconnect is authorized by this review.

Updated [procedure section 8](../database/client-readiness/email-c2-cli-session-procedure.md#8-owner-reported-manual-pass-and-remaining-adapter-acceptance) contains the acceptance checklist and proposed next test: pin existing SELECT sources; one native owner-authenticated operator; fresh ownership/helper validation; adapter emits A/full SELECT preflight; **real review hold with B not queued**; release B through the same process; retain input/state/output/PID/port evidence. Read-only allowlist must reject ACK/canonical/DDL/CALL. Use offline fakes for disconnect/error recovery; no live KILL/disconnect fault. Reuse prior 3141 proof and saved manual results. Any new adapter session still needs its own current metadata; that is session validation rather than repeating completed manual work.

### 17.4 Integrity, scope and stop

Local SHA-256 rechecks PASS: canonical migration **0761B60FB988DAF3E8CAF53B2D947B3C96A3DD75759F13489EF3BB647FA00B45**, full preflight **6A5964622890BEAA632251E88943D36D80D7B1AB9D024D1ED6A1525D06288388**, controller **0687C3AF0D34E985246D3182F05164F9C09FDCC2FB12EE52FB55BBDBCA94EA1B** and all three SELECT-file hashes match section 16. Controller source inspected; not modified/executed. No new live test or unrelated regression run is claimed.

Changed files: this report, session procedure, new owner-manual review evidence, and the ignored local capture guide (instructions only). Branch `feat/email-notifications`; 11 tracked deletions preserved. No SQL/ACK/migration, secrets, database modification, datasource change, commit/push/merge. **Final migration approval gate NOT READY. Stop before migration.** Next action is output verification and a separately reviewed read-only adapter test; not Stage C2 execution, fixture testing, Gmail, Stage D or Phase 3.

### 17.5 Actual helper.txt received and fully checked

Owner added `.audit-local/email-c2-manual-rehearsal-20261118/helper.txt`. Read all **705 bytes**, UTF-8; SHA-256 **DB4D591558C335F57A18474D466C8CDFAF6A561F3911443646838D5AC5743B2E**. A new offline verifier (`verify-helper.cjs`) compared the entire file, normalizing whitespace only, with the expected identity input echo, verbose SELECT echo, complete header and exactly one result row. Verification PASS at **2026-11-18T02:36:48.659Z**; local `helper-verification.json` records the real parsed values/hash. These are verification artifacts, not fabricated native logs.

Actual file values: helper **12**, UUID **24841f12-98af-11f1-b17e-047c16aa0506**, **8.0.46**, **sporthub_j2ee_email_testing**, query timestamp **2026-11-18 02:18:14.935245 UTC / 09:18:14.935245 UTC+07**. The SELECT uses alias `helper_id` as in procedure section 2 rather than the prepared file's `connection_id`; same CONNECTION_ID() expression/semantics, no data change. No extra statement beyond the expected identity SELECT text, no ACK assignment/DDL/DML/CALL. Two textual copies are input and verbose echo, not evidence of two executions. File capture/modification time is distinct from the SQL timestamp.

**PASS helper identity from owner-copied console output**, not agent-captured native stdout. This file does not contain PROCESSLIST, root username, Sleep state, OS port/PID mapping, operator fences, complete preflight or diagnostics completeness. Those remain owner-reported/unverified from files. Only `helper.txt` and the capture guide existed in the capture directory before adding the verifier artifacts. Next requested existing-result files: `fence-a.txt`, `full-preflight.txt`, `fence-b.txt`, `os-ownership.txt`. No need to rename/recreate helper.txt or rerun SQL.

Updated review evidence/checklist with this limited promotion. **No database query or migration; C2 remains BLOCKED before DDL.**

## 18. Five-file owner-supplied manual rehearsal package reviewed — 18/11/2026

**PASS for offline consistency/full-definition review of the supplied manual rehearsal package; C2 execution remains BLOCKED.** Read README-EVIDENCE.md and all five primary TXT files in `.audit-local/email-c2-manual-rehearsal-20261118/` in full. The README explicitly attributes them to owner conversation-pasted console output/an uploaded text file, with selections/whitespace copied from chat; they are **not Codex/native logging or cryptographically authenticated session capture**. No other ChatGPT history was assumed accessible. File hashes identify the reviewed bytes; they do not authenticate the original session or SQL execution.

### 18.1 Input inventory preserved

| File | Bytes | SHA-256 |
|---|---:|---|
| README-EVIDENCE.md | 2,073 | 471B07161CB614192766BD4AF608CC2A19A315488932AA69CB932EC72554B258 |
| helper.txt | 705 | DB4D591558C335F57A18474D466C8CDFAF6A561F3911443646838D5AC5743B2E |
| fence-a.txt | 1,369 | 3D8550BC9465A2F54836744511F86A88A60CE9C5240B49AFAB2135F47FADF93A |
| preflight.txt | 76,208 | A11E5BB9FF0D56862643E108925DFCE3B74BE86E41299152495D78409BA35695 |
| fence-b.txt | 1,369 | 65CCF933C27546085FD9327BC08D47BC747C495D4E20200FFC0C0953409127DA |
| ports.txt | 545 | 66F3E929F7BE1EBF1CD8FB9C1DF2E28E95400AA8BD77ABBFF02388D704AE0BBB |

Used the named primary `helper.txt`/`ports.txt`; did not replace them with `helper copy.txt`/`ports copy.txt`, rename/delete copies, or modify any supplied input. New comparison ran entirely in memory via Node, exit **0**, without writing generated evidence, native logs, receipts or database files. Existing review JSON/helper-verification artifacts describe earlier partial review and were left unchanged; **this section is the newer status**. Only this audit and the session-procedure checklist were updated in this review.

### 18.2 What each file supports

| File | Verified content | Boundary |
|---|---|---|
| helper.txt | One complete identity result: ID **12**, expected UUID/8.0.46/Email; **02:18:14.935245 UTC**; compatible helper_id alias | Identity only; owner-copied input/verbose echo, not PID/port/idle/flag receipt |
| fence-a.txt | ID **13**, **02:20:04.070281 UTC**, ACK absent **1**; exactly root IDs 12/13 selecting Email; helper Sleep **110**, ports 57680/54798 | Copied snapshot, not continuous monitoring |
| preflight.txt | **51 unique parseable records**: context/fingerprint/health + 24 definitions + 24 counts; operator **13**, timestamp **02:22:47.488435 UTC**; same root sessions/ports, helper Sleep **273** | Starts mid-SQL echo; cannot compare complete original SQL input or certify complete statement/diagnostic history |
| fence-b.txt | ID **13**, **02:25:52.019511 UTC**, ACK absent **1**; same root IDs/ports; helper Sleep **458** | Same supplied ID/port across hold supports manual continuity, not an automated release protocol |
| ports.txt | Read-only Get-NetTCPConnection/Get-Process command text and mapping **57680 → mysql PID 10588**, **54798 → mysql PID 24724** | One undated OS observation; no process start times, binary path/version or independently timestamped before/after OS snapshots |

Both fence verbose SELECT echoes match their reviewed SQL files after whitespace/terminal-semicolon normalization. No ACK assignment or write statement is visible in those echoes. Preflight's only non-payload lines are its truncated SQL tail, delimiter and result header. **No claim that its original full SQL was verified, no claim of native transcript authenticity, and no inference that no other command ever ran.** No ERROR/warning diagnostic lines appear in the supplied five files; full stderr/diagnostic completeness is unavailable, so this is **not a certified zero-error/zero-warning execution receipt**. Existing 1287 acceptance stays metadata-only.

### 18.3 Complete payload comparison with Stage A

Parsed all 51 payloads and rejected duplicate kind/object keys. Compared complete normalized table/column/index/FK/CHECK definitions and per-table counts to Stage A `liveDefinitions`/verification inventory; checked every FK parent schema before accepting it. Checked context/health, all three session snapshots, identities, fence echoes, OS mapping and timing. **3,741 leaf comparisons / 0 mismatches**, including **3,613 table-definition/physical-FK-parent comparisons**. This is a newly executed offline comparison of these files, not reuse of the earlier 3,691 count or a new MySQL test.

Recomputed totals directly from the supplied definitions also agree:

- **24 InnoDB tables / 220 columns / 47 FK / 24 PK / 16 UNIQUE / 40 nonunique indexes / 2 ENFORCED CHECK / 22 identity columns**.
- All **24 exact COUNT(*) payloads = 0**, with exactly the same table names as Stage A. All FK parents belong to `sporthub_j2ee_email_testing`.
- UUID **24841f12-98af-11f1-b17e-047c16aa0506**, port **3306**, version **8.0.46**, Email database, utf8mb4/utf8mb4_0900_ai_ci match.
- FK/UNIQUE checks **1**, strict mode true, autocommit **1**, expected SQL mode including NO_ENGINE_SUBSTITUTION; process/metadata visibility and MDL instrumentation enabled; foreign target locks/other target transactions **0** at the supplied preflight snapshot.
- No reset tables, credential_version, helper routine, advisory-lock owner, seed table, views/events/triggers or cross-schema FK in the supplied context/health; exactly the two root Email sessions in A/preflight/B.

Independently recomputed normalized definition digest: **75ABC62BF2F01997714B5A7948D8D371BA532909DB3966B66DCD641DA1808B8C**, matching Stage A. Supplied native ordered-token fingerprint: **9BAA44B932DFCAD71C4F2A25CEBDFD13000DD05CCC67CC12A25D3369EC6FF115**, matching its pinned baseline. These are different algorithms: the former was recalculated offline from all table definitions; the latter was compared from the supplied payload, **not freshly calculated by MySQL in this review**.

### 18.4 Manual hold accepted; exact remaining blockers

The recorded order is helper identity → A → preflight → B. Operator ID **13**, helper ID **12** and HOST ports stay consistent. Hold is **347.949230 seconds**; helper Sleep counters **110 → 273 → 458** are consistent with idle progression. Together with the owner OS mapping this is **PASS for owner-run manual two-CLI rehearsal at the explicitly supplied-output evidence level**. It is not proof of an automated input adapter, a current live connection, continuous OS monitoring, no auto-reconnect flag receipt or complete diagnostics.

**Resolved:** missing manual files/full metadata comparison. No further request to redo manual rehearsal or the accepted native 3141 probe. Remaining provenance/coverage limits should remain explicit, not be retroactively filled with generated output.

**BLOCKED before migration:**

1. **Live adapter acceptance:** existing controller remains offline-only. A reviewed SELECT-only adapter still needs actual safe native owner authentication, one process/connection, concurrent output handling, a genuine hold with B not prequeued, separate release into the same input stream and captured process/session/diagnostic evidence. Manual paste does not test this code. The proposed narrow test is in procedure section 8; it was not implemented or run here.
2. **Immediate execution gates and approval:** before any future write, revalidate actual server/schema/current IDs/ownership/settings/full schema/zero counts/locks/transactions, approved backup/restore hashes and renewed owner writer-stop assurance, then obtain final approval naming the exact reviewed transport. Historical IDs/PIDs cannot be treated as live identifiers. At B the full preflight was already **184.531076 seconds old**, exceeding the existing controller's **120-second** freshness window. This does not fail the manual hold; it does prevent using that historical snapshot as an execution gate. No TTL/timestamp/SQL guard change is proposed.

### 18.5 Scope and stop

Rechecked canonical migration **0761B60FB988DAF3E8CAF53B2D947B3C96A3DD75759F13489EF3BB647FA00B45**, preflight **6A5964622890BEAA632251E88943D36D80D7B1AB9D024D1ED6A1525D06288388** and offline controller **0687C3AF0D34E985246D3182F05164F9C09FDCC2FB12EE52FB55BBDBCA94EA1B**: unchanged. Branch `feat/email-notifications`, **11 tracked deletions** preserved. No database connection/query, migration/DDL/DML/CALL/ACK, secret access, input-evidence generation/modification, datasource change, process/session operation, commit/push/merge or unrelated regression run. Checklist updated in procedure sections 8–9. **Stage C2 execution BLOCKED; no final execution approval gate is ready. Stop before migration.**
