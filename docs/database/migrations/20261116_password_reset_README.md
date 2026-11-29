# Password Reset v1 — Email-only controlled migration

**Stage C1: PREPARED / NOT EXECUTED.** Current runbook supersedes the pre-C1 target and automatic-rerun instructions. Stage C2 requires a new explicit approval; do not execute this file merely because it has been reviewed.

**C2 update 17/11/2026:** conditional execution approval was received, but the attempt stopped **before DDL** because auto-reconnect-disabled was not established for the current Workbench client. Full core preflight/preservation and stop-on-first-error probe passed; helper/version/reset tables remain absent and no migration acknowledgment was set. See [actual C2 evidence and next client gate](../../audits/email-notifications-stage-c-readiness-report.md#10-stage-c2-conditional-execution-approval--actual-preflight-and-stop-before-ddl). The canonical SQL/checksum below is unchanged. Do not treat existing conditional approval as satisfying the missing client condition.

## One canonical artifact

Use only [20261116_password_reset.sql](20261116_password_reset.sql), SHA-256 **0761B60FB988DAF3E8CAF53B2D947B3C96A3DD75759F13489EF3BB647FA00B45**, 20,392 bytes, UTF-8/LF. Exact target **localhost:3306/sporthub_j2ee_email_testing**, UUID **24841f12-98af-11f1-b17e-047c16aa0506**, MySQL **8.0.46**. No allowlist or production execution. The canonical file was unexecuted in the approved Email scope; no second runnable SQL migration was created. [Provenance](20261116_password_reset_email_provenance.json) and [non-executable diff](20261116_password_reset_email_review.diff) preserve the pre-C1 revision hash and changes. Historical audit text remains historical, not an instruction to run the old target.

The three business DDL statements are unchanged apart from whitespace:

- users.credential_version BIGINT NOT NULL DEFAULT 0, enforced nonnegative CHECK; existing user/hash/provider values are not updated. JWT without cv remains usable only at current version 0.
- password_reset_challenges: 14 columns, signed BIGINT identity PK, UNIQUE(user_id), expiry index, RESTRICT/RESTRICT FK users.id, enforced attempts/version/expiry/state-proof CHECK. One latest challenge per user; no plaintext OTP or grant.
- password_reset_rate_buckets: 6 columns, VARCHAR(64) HMAC primary key, window index, nonnegative counters CHECK; no raw email/IP.

Both tables inherit the verified utf8mb4/utf8mb4_0900_ai_ci schema. SQL defaults for reset fields are NULL/absent as before, except users version=0. Required values are supplied by the application. JPA uses Long/long, Instant -> DATETIME(6), and VARCHAR state, matching these definitions. Current app validate is expected to fail before this migration because the new mapping objects are absent. A successful post-migration Hibernate validate has not been demonstrated.

## Preflight and approval boundary

1. Keep main/seeders/ddl-auto writers stopped. Never use .env or shared secrets as evidence. Use the owner-authenticated Workbench connection, and verify localhost:3306 and UUID independently. No datasource changes. This artifact is deliberately scoped to the known Workbench operator plus one separately identified idle helper connection; not a general-purpose deployment script.
2. Run [SELECT-only preflight](20261116_password_reset_preflight_readonly.sql). Verify 24 core tables/220 columns/47 FK, full Stage A definitions, all 24 exact counts=0, correct charset/collation, no reset column/tables/helper or other objects, privileges and metadata-lock visibility. Canonical Stage A schema digest: 75ABC62BF2F01997714B5A7948D8D371BA532909DB3966B66DCD641DA1808B8C. The separate native ordered-JSON fingerprint is 9BAA44B932DFCAD71C4F2A25CEBDFD13000DD05CCC67CC12A25D3369EC6FF115; these are different algorithms, not interchangeable hashes.
3. Recheck Stage B raw/body/full hashes and B2 resume evidence hash B514C91A111E60C0978DBC75A6325DCF522A134A1CA887BC03E62AD15D595E69. restoreVerified=true covers only empty core structure. That backup remains applicable only if fresh full definitions and every exact count still match the empty baseline. Any data or drift means STOP and obtain a separately approved data-aware backup/restore plan; do not read or export real account data automatically. Do not alter the accepted restore database.
4. Identify both operator and helper via fresh PROCESSLIST ID/USER/HOST/DB/COMMAND/TIME/STATE and OS socket/process ownership, without INFO/query text or credentials. An unknown Sleep session is not proof of safety. Owner must renew the stopped-writer assurance and keep the window closed to all other writers/DDL, including sessions with another default DB. Check target physical metadata locks and other target transactions. Advisory locks do not block applications that ignore them.
5. Require a fresh autocommit operator without BEGIN or a prior transaction. The operator's own COUNT queries may appear as a transient read transaction, so only that connection is excluded from the other-transaction gate. Keep FK/UNIQUE=1, strict mode, NO_ENGINE_SUBSTITUTION, metadata-lock instrumentation and PROCESS/SHOW DATABASES visibility. Do not grant privileges or change server instrumentation automatically if a check fails.
6. **Obtain Stage C2 approval for the exact artifact/hash and write set below.** Current C1 SELECT-only guard evaluations are not that approval. Recheck all gates immediately before writing.

## Stage C2 execution, only after approval

Disable client continue-on-error and automatic reconnect. Prove stop-on-first-error using a prepared invalid-JSON SELECT followed by a sentinel SELECT: record the deliberate error and absence of the sentinel. A plain CAST result alone is insufficient. No DDL may precede a successful client probe. Record the fresh operator/helper IDs; do not copy IDs 9/8 from the C1 snapshot without renewed ownership verification.

After the approved gates and actual evidence checks, set these session-only acknowledgments in that same connection (replace the two numeric placeholders with the newly verified IDs):

```sql
SET @sporthub_password_reset_operator_id=<VERIFIED_OPERATOR_ID>;
SET @sporthub_password_reset_helper_id=<VERIFIED_IDLE_WORKBENCH_HELPER_ID>;
SET @sporthub_password_reset_restore_evidence='B514C91A111E60C0978DBC75A6325DCF522A134A1CA887BC03E62AD15D595E69';
SET @sporthub_password_reset_ack='C2_APPROVED_EMAIL_EMPTY_CORE_BACKUP_RESTORE_WRITERS_STOPPED';
```

The placeholders intentionally make this block non-runnable until reviewed. Acknowledgments attest manual checks; they do not grant approval, verify files, freeze writers, or establish socket ownership by themselves.

Execute the complete canonical artifact once, in order, with all guards intact. Outer gate fails via PREPARE/EXECUTE invalid JSON before helper creation. It verifies exact target/server/version/settings, current core fingerprint/zero counts, no helper/reset objects and writer signals. Then exactly one CREATE PROCEDURE adds sporthub_password_reset_email_v1 with SQL SECURITY INVOKER. CALL acquires the Email-specific advisory lock and recomputes those same gates, accounting for exactly that one helper, before the three business DDL statements. Exception handler releases the lock and RESIGNALs. No DROP, TRUNCATE, business DML, FK/UNIQUE disable, CREATE DATABASE, Support or Rank delta is present.

The helper is **retained intentionally**, is not an apply receipt, and cannot be used to bypass the prerequisite checks. Its creation/definition and the CALL result must be recorded separately. Native stored-procedure CREATE/CALL syntax and behavior remain unverified until C2; SELECT evaluation and H2 tests do not prove them.

## Postcheck, rerun and partial DDL

Run [read-only postcheck](20261116_password_reset_postcheck_readonly.sql). Expect 26 tables, 241 columns, 48 FK, 26 PK, 17 UNIQUE, 42 nonunique indexes, 5 ENFORCED CHECK, 23 identity and one retained INVOKER helper; 0 views/events/triggers/cross-schema FK and 26 exact zero counts. Compare full definitions, ordinal/type/precision/null/default/extra/charset/collation, full index keys/actions/CHECK clauses and enforcement, not just counts or comments. Project users back to its original five columns and remove only its newly approved CHECK/version column for core-definition comparison; all other core definitions and zero counts must remain identical. The postcheck's whole-schema fingerprint will change; do not compare it to the pre-migration fingerprint as if no DDL occurred.

Require APPLIED_PASSWORD_RESET_EMAIL_V1 from the actual CALL plus successful postchecks before recording an apply result. No database receipt table or fabricated marker is used.

**Rerun is controlled refusal, not automatic idempotent success.** The full artifact fails its outer pristine-core gate before any new helper/business DDL. A direct repeat CALL fails its inner pristine gate. Do not execute the full artifact again as a repair. If approved later, an isolated evaluation of the guard or an expressly approved rejection probe can demonstrate this behavior without new table writes. No ALREADY_APPLIED response is claimed.

Each CREATE/ALTER commits independently; a helper can remain after its CALL fails. Stop on any SQL error/warning requiring review, disconnect, drift or partial state. Inventory exactly what committed using metadata and the native log. Preserve helper/column/tables and evidence; no blind rerun, cleanup, DROP/recreate, down script, credential-version decrement, marker forgery or forward fix. A partial version-only state also refuses automatic recovery. Forward recovery, new backup or restore needs a new owner-reviewed plan/approval. Keep feature disabled. The accepted empty restore schema is never overwritten.

## Acceptance after separate fixture/runtime approval

Native MySQL constraints and concurrency, OTP/grant expiration/replay/rate limiting, Google-only handling and JWT revocation require fixture DML/runtime approval. Do not repoint H2 create-drop tests to MySQL. Build a dedicated opt-in exact-target harness with schema creation disabled, fake mail, a synthetic in-memory test secret and owned fixture IDs/write-set. Validate JPA through a plain Hibernate SessionFactory/SchemaValidator harness containing all entity mappings, not Spring Boot main or component scanning; AdminSeeder, DatabaseSeeder and TimeSlotSeeder must never run. Cleanup only proven fixture-owned rows, compare outside-fixture counts/digests, and do not log hashes/OTP/grants/JWTs. These tests are NOT RUN in C1/C2 DDL-only scope. Gmail, feature activation and Phase 3 need separate approval.

## Existing key/runtime notes (unchanged)

HMAC key phải là secret riêng Base64 của ít nhất 32 bytes CSPRNG, chung cho mọi instance, không tái dùng JWT/Gmail key. Owner tự lưu `PASSWORD_RESET_HMAC_SECRET` qua secret manager hoặc file local ignored; không paste vào chat/Git/log. Bật `PASSWORD_RESET_ENABLED=true` sau schema/key ready. Key rotation làm OTP và destination binding của grants cũ không còn verify được, đồng thời đổi rate-key namespace. Cần kế hoạch rotation/rate-window riêng, không xóa buckets tùy tiện khi writer đang chạy.

Bucket rows không tự purge trong Phase 2. Cần retention/housekeeping được review (chỉ rows hết window, khóa/coordination tương thích) và volume monitoring trước triển khai lớn; không xóa active counters để lách giới hạn.
