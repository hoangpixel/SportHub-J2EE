# Runtime SQL inventory and execution authority

## Source handoff

The official db/migration directory contains one current lineage, V1 through V10. V8, V9 and V10 are byte-identical copies of reviewed candidates. Draft and historical SQL directories are not Flyway locations. Source presence is not evidence of database installation, MySQL acceptance or execution approval.

| Version | Official source | SHA256 (canonical LF for these three) |
| --- | --- | --- |
| V8 | V8__season_enrollment_workflow.sql | b2121ac10b673d9b01f411c08c1d02b5a07673df78d12edd5f7c80752fc402d2 |
| V9 | V9__registration_approval_workflow.sql | aa08a7e790ea90dd7f734f33d5aa27491dde16674ea7961733e765929700a051 |
| V10 | V10__tournament_start.sql | 96ef6e4d811974c5de0a58ea20447f32b737b4a529ef1d4a4b9fbb1cf13f1503 |

V1-V7 bytes and their established hash/line-ending policies are unchanged. The original RuntimeMigrationManifest still describes only the approved base V1-V7 subset. RuntimeMigrationSelection separately validates the complete physical ten-file inventory, rejecting duplicate version aliases, unknown/missing sources and checksum drift before selecting resources.

## Current default startup

SafeFlywayConfiguration supplies the selected pinned ResourceProvider before Flyway initialization. Default selection exposes only V1-V7 SQL to Flyway, including on a fresh schema. It preserves previous execution targets: ordinary dev defaults to V6, explicit existing --spring.flyway.target=7 selects V7, and protected legacy paths keep V4/V5. Existing upgrade consent, target, privilege and installed-schema guards remain in force. No V8-V10 SQL reaches the default resolver.

Setting spring.flyway.target=8, 9 or 10 alone fails. Unknown source files are rejected rather than silently excluded. Java migrations and classpath callbacks cannot extend this selected SQL inventory. There is still exactly one flyway_schema_history; no baseline, repair, clean, outOfOrder, second datasource or alternative version lineage is introduced.

A database already containing V8-V10 is rejected by unapproved/base startup. Such history must not be hidden by a lower Flyway target or interpreted as approved V7.

## Future accepted V1-V10 validation selection

This is NOT authorization or a command to run now. No V8-V10 migration execution path is enabled by this source promotion. The future selection requires all of these explicit Spring properties from an owner-reviewed private operational configuration:

- sporthub.workflow.migrations.lineage=10
- sporthub.workflow.migrations.consent=VALIDATE_ACCEPTED_V1_V10
- sporthub.workflow.migrations.acceptance-approved=true
- sporthub.workflow.migrations.approved-schema (exact approved sporthub_dev_* schema)
- sporthub.workflow.migrations.approved-server-uuid
- sporthub.workflow.migrations.approved-mysql-version (exact accepted MySQL 8.0 patch version)
- sporthub.workflow.migrations.approved-v8-sha256
- sporthub.workflow.migrations.approved-v9-sha256
- sporthub.workflow.migrations.approved-v10-sha256
- sporthub.workflow.migrations.migrator-definer (exact accepted trigger definer)

All three hash values must match the table above. Missing or malformed approval/target/hash inputs reject in the customizer before connection. The existing localhost/127.0.0.1 sporthub_dev_* target restriction and protected-owner-schema exclusion still apply. Actual connection identity must match the approved server UUID/version and configured datasource.

This branch requires V1-V10 already installed successfully and fully verifies history/checksums, tables, keys, constraints, trigger bodies/order, view, grants and V10 definers BEFORE Flyway validate. It never calls migrate. Empty schemas, V1-V7 databases and partial/unknown/tampered installations fail; no automatic upgrade occurs. Approval declarations do not substitute for actual installed-schema evidence.

The selection does not import Workflow V2, enable Season or Tournament START, mint a runtime Ready token or change account/Rank behavior. Existing exclusive V2 composition and persistence-unit checks remain separate requirements. Legacy Membership/base startup verifiers still reject unsupported lineage; selecting ten alone is not sufficient to boot the complete application on ten.

## Pending acceptance and eventual teammate workflow

The desired future workflow is clone -> private local MySQL configuration -> backend startup -> ordered V1-V10 installation. It is NOT available or authorized yet. Separate gates remain:

1. Owner authorizes an isolated target and actual MySQL acceptance, including V10 triggers/progression and preserved V1-V7 history.
2. Validate actual candidate installation and record accepted target/schema/definer evidence. The earlier current-lineage harness is V1-V9 only and is not V10 acceptance.
3. Review a controlled execution path for fresh installs/upgrades and startup composition/seeders on the ten-version schema. This promotion deliberately has no such migrate branch.
4. Separately approve Workflow V2/Tournament START runtime composition; Match results, group draws, qualification consumption and Elo remain separate milestones.

Never point the default startup at an existing application/owner database to test these steps. No live schema installation or runtime readiness is claimed by this document.
