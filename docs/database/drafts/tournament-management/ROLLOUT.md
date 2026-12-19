# Tournament management V6 — source integrated, owner-controlled execution pending

## Reviewed runtime lineage

Runtime directory now contains exactly V1–V6. V1–V5 bytes/checksums are unchanged. V6__tournament_management.sql matches the adjacent reviewed copy. V6 SHA256 (UTF-8 LF): **3b94396caea4823d37d5123ba1623195bf7b98a381253c9815554c9f8961d06d**. The V6 source pin allows only CRLF/LF display differences, like Flyway's line-based checksum; other byte/content changes fail. Older source pins are unchanged.

V6 adds only tournament_management_state and tournament_management_commands, three RESTRICT FKs to existing signed BIGINT identities, primary/unique keys, enforced options/version/UUID/digest/JSON-object/reason CHECKs and two immutable command UPDATE/DELETE triggers. No existing rows are backfilled/reset. No Rank/Season/registration/roster/Match schema. Existing unmanaged Tournament rows remain read-only; newly created V6-managed tournaments can be edited/cancelled under the existing conservative lifecycle policy.

## Startup selection and approval

- Normal dev only: localhost/127.0.0.1, sporthub_dev_<name>, original credentials, shared datasource and existing transaction manager. No new profiles/environment names.
- Fresh empty schema: one standard Flyway migrate applies exactly V1–V6.
- Valid V1–V6: Flyway validate + complete Membership and Tournament verification, no migrate call.
- Existing V1–V5: stops before DDL unless the owner explicitly supplies the existing standard option **--spring.flyway.target=6**. An old DEV_V5_UPGRADE_APPROVED value alone cannot authorize V6.
- Existing V1–V4: also requires the previous Membership upgrade consent (sporthub.development.upgrade-v4-approved=true) in addition to target6; applies exactly V5 and V6. Not the intended path for the owner's already-V5 database.
- Protected owner schema/profile paths still target V4 or approved V5; V6 stays ABOVE_TARGET. The old exact-four executor remains strict; the legacy Membership manifest remains the exact-five subset. No second history, baseline, outOfOrder, clean or repair.

RuntimeMigrationManifest pins six reviewed sources. SafeFlywayConfiguration requires exact six-source inventory, versions and Flyway checksums. The dev upgrade checks current history, absence of colliding V6 tables/views/triggers, parent identity types, scoped privileges and existing Membership integrity before DDL. Postflight checks execution count/history/checksums and verifies both schemas before JPA/seeders can proceed. Ambiguous/partial failures stop without retry or cleanup.

TournamentSchemaVerifier compares current DATABASE/session integrity, exact six successful history rows/checksums, both tables/storage/columns/nullability/collations/precision, full unique keys (no prefix/expression), RESTRICT FKs, every enforced CHECK AST and both full audit trigger bodies/events/timings. It rejects missing, altered or additional scoped objects/constraints. Every Tournament create/edit/cancel repeats this read-only check before mutation; failure yields sanitized503. No cached readiness or marker-only success.

MySQL trigger metadata must be visible to the dev connection (TRIGGER privilege); the existing explicit local root workflow meets this. A restricted connection that cannot see required trigger definitions fails closed. Source tests do not prove actual MySQL privileges or dialect execution.

## Owner-only steps: localhost:3306/sporthub_dev_hoang

These commands were **not executed by Codex**. Do not use sporthub_demo_acceptance_2026 or another existing project schema.

1. Stop the old backend, review this change and take an owner-controlled backup/snapshot. In Workbench select only sporthub_dev_hoang. Inspect DATABASE(), VERSION(), @@port, CURRENT_USER(), @@foreign_key_checks, @@unique_checks and current history. Expect trusted successful V1–V5; no V6 or tournament_management_* objects. If partial/unexpected history or objects exist, STOP; no repair/reset.
2. Keep private credentials/JWT in the existing ignored .env. Confirm DB_URL points exactly to jdbc:mysql://localhost:3306/sporthub_dev_hoang with supported options. Do not paste secret values into commands/chat. No new credentials/profile are needed. The existing local root option remains dev-only.
3. From sporthub-api, for the approved upgrade only:

       .\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--spring.flyway.target=6 --app.demo-accounts.enabled=false"

   This is normal Boot startup: Flyway applies exactly V6, validates, verifies both schemas, then initializes JPA and existing idempotent base seeders. The CLI disables optional demo-account seeding for this run; it does not reset existing accounts. Base seeders can insert missing defaults under their existing contract. If any stage fails, preserve the log and STOP; do not re-run ambiguous DDL automatically, clean, repair or change SQL.
4. Read-only Workbench postflight: history exactly successful1–6, V1–V5 checksums unchanged, V6 checksum matching source, both tables/keys/FKs/CHECKs and tr_tournament_management_audit_no_update/no_delete present. Startup verifier must pass. No existing Tournament/Team/Membership/account/history rows should have been changed by V6. It adds empty sidecar tables only.
5. Later normal startup needs no target argument on a verified V1–V6 database. It validates and verifies without reapplying migrations. Demo accounts follow the owner's existing DEMO_ACCOUNTS_ENABLED setting and remain idempotent.
6. Start the frontend with the existing workflow. Log in as a current ACTIVE account with persisted MANAGE_TOURNAMENTS/effective approved ADMIN role. Open /admin/tournaments. Create via modal, select real Sport/dates/options, verify configured duration and server201; reload/detail/edit with version and preserved duration snapshot; cancel an activity-free UPCOMING tournament with a reason; reload shows CANCELLED/reason. Test403 with an unprivileged user and409 for stale versions/activity. Do not resend unknown writes automatically.
7. Preview unsaved/saved tournaments with sample3/capacity8 and other supported counts/options. It is explicitly hypothetical, estimates sequential duration/breaks and warns court availability is unverified. Confirm no tournament_rounds/matches are created. Refresh Team Membership views to confirm no regression.

## Boundaries

No live MySQL connection, migration, seeder, server or browser acceptance was performed during implementation. Offline H2 history fixtures and mocked metadata/Flyway boundaries are not MySQL DDL/rollback/concurrency proof. Real isolated MySQL and browser acceptance remain required. Registration, official fixtures, Match, Season and Elo runtime are unchanged/off. No V1–V5 SQL, secrets or sibling repository was modified.
