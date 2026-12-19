# Membership-only V5 — review candidate, NOT DEPLOYMENT APPROVAL

This is the exclusive **V1–V4 core → V5__team_membership.sql** lineage in the existing flyway_schema_history. There is no second history table, baseline, outOfOrder or ignored migration. The identical candidate is now published as sporthub-api/src/main/resources/db/migration/V5__team_membership.sql. Outside the explicit dev profile, ordinary Spring Boot Flyway startup is capped at target4; directory presence alone cannot apply V5. For fresh developer-owned databases, see ../../../LOCAL_DEVELOPMENT.md: dev selects V1–V5 after empty-schema/credential/target checks, and preserves explicit approval for existing V1–V4. No migration location changes or separate launcher are required.

## Candidate

V5__team_membership.READY-FOR-REVIEW.sql; SHA256 **03f858bf51add8f645370f9442f5e60150b4df230fa80191d7fa08734813b1e4** (raw bytes, UTF-8 LF). The reviewed execution inventory must publish these exact bytes as V5__team_membership.sql; the runtime manifest explicitly maps that script name to this candidate file. Changing line endings changes the source pin and must be reviewed, not bypassed.

2 tables, 1 ALTER, 5 triggers, 1 bounded metadata view = 9 MySQL-parser statements. Contains only Membership structures and references existing users/teams; no Season, Rank, Elo, tournament, roster or account changes. DATETIME(6), signed BIGINT identities, VARCHAR statuses and immutable command audit match current JPA entities. UNIQUE(team_id,user_id), globally unique command_id and unique member/new_version prevent duplicate identities/receipts. Checks enforce consent/generation/version and audit proof. Trigger initial/transition/no-delete and audit no-update/no-delete retain history. Writer handles current authorization/owner protection and atomic mutation+audit; DDL alone cannot prove legitimate caller or genuine commit.

The SQL SECURITY DEFINER view team_membership_schema_triggers exposes only metadata of the two Membership tables in the selected DATABASE(). This removes the old machine-specific schema literal; the runtime guard still verifies the actual selected database. MySQL requires TRIGGER permission to inspect information_schema.TRIGGERS, so runtime reads this bounded view and verifies its definition instead of receiving TRIGGER. The separately approved owner-target path requires a restricted migrator distinct from runtime. The default dev path for sporthub_dev_* instead uses one shared local account (including root), and its guarded verifier requires view definer=CURRENT_USER(); see LOCAL_DEVELOPMENT.md. The view returns no user/credential/row data. Its definition and definer are checked read-only at runtime. Reference: [MySQL 8.0 trigger metadata privileges](https://dev.mysql.com/doc/refman/8.0/en/information-schema-triggers-table.html), [view security](https://dev.mysql.com/doc/refman/8.0/en/create-view.html).

## Future ranking draft compatibility — mutually exclusive inventories

The old V5–V11 under ../rank-create-season remain unmodified SQL references, not an additional deployment queue. After adopting Membership V5, reissue ranking drafts before approval:

| Old draft | Future version | Required change |
|---|---|---|
| V5 rank_seasons | V6 | New reviewed version/manifest |
| V6 enrollments | V7 | New reviewed version/manifest |
| V7 lifecycle audit | V8 | New reviewed version/manifest |
| V8 terminal tables | V9 | New reviewed version/manifest |
| V9 Match provenance | V10 | New reviewed version/manifest |
| V10 roster snapshot | V11 | Remove team_members CREATE; reuse Membership composite identity, retain all roster constraints |
| V11 membership/registration audits | V12 | Remove membership ALTER/audit CREATE and five duplicate triggers; revise empty-table precondition to allow legitimate preexisting Membership data while still refusing unreviewed capture history; preserve registration/sport/roster requirements |

Do not run either old V10/V11 against this lineage or claim old hash pins still authorize revised drafts. Future acceptance harness, Season exact-history guard and manifests require their own coordinated review. No change to those paths is made here.

## Owner isolated-demo path — separate from portable dev

The following exact-target requirements continue to apply to the owner database. They are not requirements for a teammate's fresh sporthub_dev_* schema. Default dev refuses the owner schema and mixed profiles. No live execution was performed in either path.

## Later execution prerequisites — do not execute now

1. Owner reviews this lineage, candidate SQL/hash, metadata definer boundary and source changes. First use a separately approved isolated MySQL acceptance environment to prove DDL/metadata formats, all transitions, exact retry, real post-flush rollback, concurrency, UTC and startup. Offline tests do not approve deployment.
2. For development target, independently verify localhost:3306, sporthub_demo_acceptance_2026, MySQL8.0.46, server UUID24841f12-98af-11f1-b17e-047c16aa0506, utf8mb4/utf8mb4_0900_ai_ci, exact successful V1–V4 source/checksums, no pending Membership objects/history. No schema repair/backfill permitted. Stop if drift/populated colliding tables are found.
3. Use the existing Spring Boot Flyway strategy only after owner execution approval. Its one-use migration-consent must equal APPLY_MEMBERSHIP_V5_ON_SPORT_HUB_DEMO_ACCEPTANCE_2026, with migration-approved-schema=sporthub_demo_acceptance_2026, migration-approved-server-uuid=24841f12-98af-11f1-b17e-047c16aa0506, and approved-migration-sha256 equal the pin above; all keys use sporthub.team.membership. prefix. Membership enabled and rollout-approved must both remain false during migration. These settings select target5; default is target4. Strategy verifies exact existing V1–V4 history, source/checksums, target identity and restricted migrator privileges before the sole normal Flyway migrate call. After V5 it validates exact successful history1–5; no repeat, repair, clean, baseline or outOfOrder is supported. The paused standalone launcher is not part of this workflow. No execution settings have been enabled.
4. Restricted migration identity: schema-scoped CREATE, ALTER, INDEX, REFERENCES, SELECT, INSERT, UPDATE, TRIGGER, CREATE VIEW as required for DDL/history; no global grants/root. Retain definer privileges needed by triggers and view; runtime must never receive this identity. Check binary-log trigger-creation prerequisites separately; do not change global MySQL settings or grant SUPER to force the migration.
5. Runtime identity: SELECT on this schema for existing auth/read paths; table-scoped UPDATE on sports/users/teams to support locking, SELECT/INSERT/UPDATE team_members, SELECT/INSERT team_membership_audits, SELECT+SHOW VIEW team_membership_schema_triggers. No audit UPDATE, DELETE, DDL/TRIGGER, global privileges, role activation or grant option. Existing Team creation additionally needs table-scoped INSERT teams; existing account/bootstrap flows need separately reviewed minimal table-specific privileges, never schema-wide UPDATE that would include immutable audits. Runtime verifier rejects root and uninspectable role grants.
6. Read-only postflight must validate history1–5, exact constraints/triggers/view and source/checksums using the restricted runtime account. Preserve failure evidence; never clean/repair/retry ambiguous failures.

## Explicit runtime approval path (not activated)

The following names describe owner-supplied settings only; no live configuration was edited:

- Existing separately configured local-e2e owner-consent path; default dev rejects the owner schema. No prod/production profile.
- spring.jpa.hibernate.ddl-auto=validate; existing Flyway enabled and original core location unchanged.
- sporthub.team.membership.rollout-approved=true and sporthub.team.membership.approved-migration-sha256 equal exact candidate SHA256.
- sporthub.team.membership.migration-file: optional additional source check; the standard classpath V5 bytes are authoritative and hash-pinned.
- sporthub.team.membership.enabled=true to register the two extra entities and writer. With rollout-approved only and enabled=false, the V5 lineage can still validate read-only while endpoints remain503.
- Existing shared EMF JDBC timezone must already be UTC, explicitly reviewed for legacy LocalDateTime compatibility. Code refuses mismatch and never overrides timezone or legacy mappings.
- Keep Season enable/rollout flags false; no tournament/Match activation is provided. No property by itself certifies schema: missing/incorrect history, schema, privileges, view or mappings stops startup.

After this lineage is deployed, SafeFlywayConfiguration uses **validation only** for approved Membership runtime startup. The separate migration-consent path above is the only standard Boot path that can apply V5. Default old V1–V4 startup remains unchanged if no rollout approval is present. After V5 installation, starting without this explicit V5 validation path is deliberately rejected as migration inventory drift. Rollback is feature disablement with approved V5 validation retained, not deleting data/history or pretending V5 was never applied.

No credentials, demo passwords or connection secret values belong in this document. Existing dev seeders were not changed or executed; a backend startup may still invoke existing dev startup behavior and needs its own execution authorization. Owner-target ordinary startup must not install Membership; fresh sporthub_dev_* bootstrap follows the guarded default dev path above. A separately authorized migration-consent startup uses the existing Boot migration strategy and may continue into existing dev startup/seeders; owner execution approval must explicitly account for that behavior or require a separately reviewed Flyway-only Boot context. No such startup is authorized here.
