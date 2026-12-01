# Runtime SQL inventory and execution authority

## New isolated V12 startup test (explicit opt-in only)

The repository now contains exact reviewed V1–V12 runtime sources. Existing modes below retain their original execution scope: auto-V11 selects only11, accepted-ten remains validation-only, and default guarded startup cannot see V12. Repository presence is not rollout approval.

`LOCAL_V12_STARTUP_TEST=true` / `sporthub.development.v12-startup-test=true` is a separate dev-only fresh-test mode restricted to **sporthub_dev_v12_startup_test**, non-root/scoped credentials and verified UTC/MySQL prerequisites. It rejects existing partial/V11 application schemas, installs and verifies V1–V11 then V12 through the same Boot Flyway instance, and only validates a complete12-version restart. Seeders and Workflow/Match/Result/Court writers remain OFF. Do not combine with DB_AUTO_MIGRATE_V11 or the legacy rollout operations.

Exact private-input PowerShell startup command and prerequisites: [V12_STARTUP_TEST.md](acceptance/V12_STARTUP_TEST.md). No live installation, startup or24-case MySQL acceptance was performed by this source-promotion task.

## Preferred simple local dev/test mode

Configure the existing ignored sporthub-api/.env once (or use private OS environment variables):

~~~properties
DB_AUTO_MIGRATE_V11=true
DB_URL=jdbc:mysql://localhost:3306/sporthub_dev_my_test?connectionTimeZone=%2B00%3A00&forceConnectionTimeZoneToSession=true
DB_USERNAME=<your-explicit-local-account>
DB_PASSWORD=<private-password>
DEMO_ACCOUNTS_ENABLED=false
~~~

Keep the application's existing private JWT_SECRET configured; it is still required by authentication. No real .env is included in source. Choose an already-created, dedicated local schema named sporthub_dev_<your-sandbox>; sporthub_dev_rank_v11_acceptance is supported, as are other sandbox names. The known owner schema sporthub_dev_hoang, demo/legacy schemas, nonlocal servers and non-dev/mixed/production profiles are rejected. Never point this flag at a teammate's or active shared database. The flag plus explicit URL asserts that the chosen database is your disposable/development target; code cannot infer ownership of arbitrary other sporthub_dev_* names.

Then from sporthub-api run only:

~~~text
mvn spring-boot:run
~~~

This single opt-in selects reviewed V1?V11 through the existing Flyway bean and DataSource. No eleven SHA inputs, server UUID/version/definer fields or per-run consent are required. Remove older sporthub.workflow.migrations.operation/lineage/consent configuration when selecting this mode; conflicting modes fail rather than taking precedence silently. Default startup and the older explicit modes remain unchanged when the flag is false/absent.

| Existing schema | Auto mode behavior |
| --- | --- |
| Existing schema with no tables/views/triggers/routines/events/history | Validate source/config/privileges/identity/UTC, then migrate1?11 |
| Exactly successful reviewed V1?V6 | Verify current V5/V6 schema and inventory, then migrate7?11 |
| Exactly successful reviewed V1?V10 | Verify complete installed V10, then migrate11 |
| Exactly successful reviewed V1?V11 | Verify complete installed V11 and Flyway validate; no migrate |
| Missing schema, partial/unknown/failed history, wrong checksum or incompatible installed metadata | Fail; never create database, baseline, repair, clean or retry |

The current implementation intentionally admits the four reviewed checkpoints above; intermediate1?5/7?9 histories stop for inspection. Source identity follows the existing reviewed raw/normalized policies and one history. The actual server identity/definer is read from the selected connection and bound to the migration callback for that run, not supplied as an approval tuple. It is not permission to switch targets during startup.

UTC: Connector/J8.3.0 supports the URL pair above. %2B00%3A00 decodes once to the explicit +00:00 offset; a literal '+' is unsafe form encoding. Duplicate options, serverTimezone aliases combined with connectionTimeZone, named/nonzero offsets with force, force=false, or unsafe options reject. The driver changes only its connection SESSION timezone, not global MySQL settings. Strict @@session.time_zone/identity checks run on each actual Flyway migration connection before SQL, including V11. No connection-init SQL or UTC bypass is added.

Privileges, complete metadata visibility, strict SQL/FK/UK, utf8mb4/utf8mb4_0900_ai_ci and existing trigger/binary-log prerequisites must already be valid. Existing data, definers and role grants are not repaired. Full installed verifiers and Flyway validate run before allowing Boot to continue. Seeders/demos, Workflow/Result V2 and Court/Booking readiness are not auto-enabled; demo-account opt-in is refused in this mode until a separate compatible runtime path is reviewed. Existing base seeders retain their independent unchanged behavior. Account/Rank creation may still fail closed on a Season-bearing schema without its existing approved Season-aware integration.

MySQL DDL can partly commit. Any migration/postflight failure stops without automatic retry; preserve evidence. A complete V11 restart is validation-only, and unsupported partial history never resumes blindly. Real MySQL installation/startup has not been verified by offline tests.

The sections below retain the historical stricter modes for compatibility; they are not required configuration for the single-switch dev mode.


## Source handoff

The official db/migration directory contains one current lineage, V1 through V11. V8, V9, V10 and V11 are byte-identical copies of reviewed candidates. Draft and historical SQL directories are not Flyway locations. Source presence is not evidence of database installation, MySQL acceptance or execution approval.

| Version | Official source | SHA256 (canonical LF for these four) |
| --- | --- | --- |
| V8 | V8__season_enrollment_workflow.sql | b2121ac10b673d9b01f411c08c1d02b5a07673df78d12edd5f7c80752fc402d2 |
| V9 | V9__registration_approval_workflow.sql | aa08a7e790ea90dd7f734f33d5aa27491dde16674ea7961733e765929700a051 |
| V10 | V10__tournament_start.sql | 96ef6e4d811974c5de0a58ea20447f32b737b4a529ef1d4a4b9fbb1cf13f1503 |
| V11 | V11__tournament_match_results.sql | 9650cc6acc06f60ad80a86f6f6069b2b77775b87160fff63552167eade3bfbf5 |

V1-V7 bytes and their established hash/line-ending policies are unchanged. The original RuntimeMigrationManifest still describes only the approved base V1-V7 subset. RuntimeMigrationSelection separately validates the complete physical eleven-file inventory, rejecting duplicate version aliases, unknown/missing sources and checksum drift before selecting resources.

## Current default startup

SafeFlywayConfiguration supplies the selected pinned ResourceProvider before Flyway initialization. Default selection exposes only V1-V7 SQL to Flyway, including on a fresh schema. It preserves previous execution targets: ordinary dev defaults to V6, explicit existing --spring.flyway.target=7 selects V7, and protected legacy paths keep V4/V5. Existing upgrade consent, target, privilege and installed-schema guards remain in force. No V8-V11 SQL reaches the default resolver.

Setting spring.flyway.target=8, 9, 10 or 11 alone fails. Unknown source files are rejected rather than silently excluded. Java migrations and classpath callbacks cannot extend this selected SQL inventory. There is still exactly one flyway_schema_history; no baseline, repair, clean, outOfOrder, second datasource or alternative version lineage is introduced.

A database already containing V8-V10 is rejected by unapproved/base startup. Such history must not be hidden by a lower Flyway target or interpreted as approved V7.

## Future accepted V1-V10 validation selection

This is NOT authorization or a command to run now. This mode has no V8-V10 migration execution path; the separately gated fresh-install mode below is not selected here. The future selection requires all of these explicit Spring properties from an owner-reviewed private operational configuration:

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

The desired future workflow is clone -> private local MySQL configuration -> backend startup -> ordered V1-V11 installation. It is NOT a normal-startup or acceptance claim. The explicit fresh-only gate below prepares installation code; no actual installation is authorized by this document. Separate gates remain:

1. Owner authorizes an isolated target and actual MySQL acceptance, including V10 triggers/progression and preserved V1-V7 history.
2. Validate actual candidate installation and record accepted target/schema/definer evidence. The earlier current-lineage harness is V1-V9 only and is not V10 acceptance.
3. Review a controlled execution path for fresh installs/upgrades and startup composition/seeders on the ten-version schema. The fresh-only gate below prepares only an isolated new-schema installation; it does not add upgrades or normal startup on V11.
4. Separately approve Workflow V2/Tournament START runtime composition; Match results, group draws, qualification consumption and Elo remain separate milestones.

Never point the default startup at an existing application/owner database to test these steps. No live schema installation or runtime readiness is claimed by this document.

## Explicit fresh-only V1?V11 installation gate (source preparation only)

This mode reuses the same Boot Flyway bean, guarded ResourceProvider and application DataSource. It is not an upgrade mode and does not install anything by merely cloning or starting normally. No target is approved or populated by these instructions. Actual MySQL execution needs separate owner authorization.

Required explicit properties (prefix `sporthub.workflow.migrations.` unless written in full):

- `operation=INSTALL_FRESH_V1_V11`
- `lineage=11`
- `consent=INSTALL_FRESH_V1_V11_ON_APPROVED_EMPTY_TARGET`
- `fresh-install-approved=true`
- `approved-schema`: exact newly provisioned empty developer schema
- `approved-server-uuid`, `approved-mysql-version`, `approved-server-port`: exact independently approved identity
- `migrator-definer`: exact `CURRENT_USER()` expected to create the triggers/view
- `approved-v1-sha256` through `approved-v11-sha256`: all eleven actual reviewed raw-byte hashes, in addition to existing source pin policies
- `spring.flyway.target=11`
- `spring.main.web-application-type=none`; lazy initialization must remain false

Only dev alone, a loopback datasource and `sporthub_dev_*` are accepted. The known existing owner schema `sporthub_dev_hoang` is explicitly forbidden even though it matches the naming pattern; protected legacy/owner/application names also reject. Schema-name matching is not consent. The actual datasource URL/catalog, server UUID, MySQL version/port, connection principal, roles, FK/unique checks, UTC session, strict SQL mode and utf8mb4/utf8mb4_0900_ai_ci must pass live read-only checks before execution.

All runtime flags must remain OFF, including default dev Membership flags (`sporthub.team.membership.enabled=false` and `sporthub.team.membership.rollout-approved=false`), Workflow V2, Tournament START/Result/registration and Rank Season. Demo-account switches must be false. `spring.sql.init.mode=never` and Hibernate `validate` remain required. No properties files or defaults are changed to enable this mode. Credentials remain private existing datasource configuration; this gate never discovers or prints them.

The account must have the existing schema DML/DDL/view/trigger permissions used by development verification, including UPDATE required by V3. It must additionally prove complete routine/event metadata visibility (schema ALL PRIVILEGES, or sufficient ALTER ROUTINE and EVENT rights). The existing explicit local root development policy is preserved; a non-root account with incomplete visibility is rejected. No grants/accounts/server settings are created or changed. With binary logging, trigger-creation prerequisites must already be satisfied.

Preflight rejects any tables/views (including Flyway history), triggers, routines or events; hidden metadata cannot be treated as proof of emptiness. Flyway must report precisely eleven pending migrations, zero applied rows and matching checksums. Exact approval/source/configuration/identity and emptiness are rechecked before the single migrate call. No baseline, outOfOrder, ignored history, SQL initialization, extra callbacks/Java migrations, separate history/datasource or automatic retry is permitted. The target must be reserved exclusively for this operation; this gate is not an arbitration protocol against unrelated concurrent manual DDL.

After migration the full V11 installed-schema verifier checks exact V1?V11 history, all inherited V5?V10 contracts and V11 objects/definers, then Flyway validate runs. No runtime Ready token is minted. Startup is deliberately aborted with `FRESH_V1_V11_INSTALLED_AND_VERIFIED_STOP_BEFORE_APPLICATION_STARTUP` before JPA/runtime initialization and CommandLineRunner seeders. This explicit marker is installation completion, not a running backend; Spring reports an intentional context-start failure. Normal startup/seeders on V11 remain a separate composition/approval task.

Failures emit a sanitized phase/version and STOP_WITHOUT_RETRY, without raw causes, JDBC URLs or credentials. MySQL DDL may be partially committed: preserve evidence and stop; never retry, clean, repair, baseline or reuse that schema automatically. A second strategy invocation is rejected, and a new process rejects the resulting nonempty schema. No real MySQL acceptance or installation is claimed by offline mocked tests.

## Explicit local V6 to V11 upgrade / normal restart

A separate opt-in exists only for `sporthub_dev_rank_v11_acceptance`. It reuses the existing Boot Flyway/DataSource and never runs in other profiles/schemas. No target/server values have been verified by source tests. This mode is separate from fresh-only (which still rejects existing objects) and accepted-ten (still validation-only).

Configure the following once in the developer's private OS/JVM operational settings. Spring automatically maps uppercase underscore environment names to these properties; do not put passwords in JVM arguments or chat. No actual .env or system setting was changed by this implementation.

| Spring property (prefix sporthub.workflow.migrations.) | One-time value |
| --- | --- |
| operation | UPGRADE_LOCAL_V6_V11 |
| lineage | 11 |
| consent | UPGRADE_VERIFIED_V6_TO_V11_ON_SPORT_HUB_DEV_RANK_V11_ACCEPTANCE |
| local-upgrade-approved | true |
| approved-schema | sporthub_dev_rank_v11_acceptance |
| approved-server-uuid | exact independently verified UUID |
| approved-server-port | exact approved local port |
| approved-mysql-version | exact independently verified MySQL8.0 patch |
| migrator-definer | exact original/current CURRENT_USER() |

For example the OS key for operation is SPORTHUB_WORKFLOW_MIGRATIONS_OPERATION; approved-server-uuid maps to SPORTHUB_WORKFLOW_MIGRATIONS_APPROVED_SERVER_UUID. Set these persistently once through the normal private Windows environment configuration. This is deliberate execution consent for this one schema, not a default or an approval inferred from its name. All V1?V11 source pins are checked every run; unlike fresh-only raw-artifact approval, this local mode uses the existing reviewed exact/normalized historical source policies and requires no repeated eleven-hash inputs. Any code/SQL source changes require review; unknown/duplicate/missing versions fail.

Keep the existing DB_URL/DB_USERNAME/DB_PASSWORD/JWT_SECRET conventions. Normal dev dotenv loading is preserved only for non-fresh operation; the effective DB_URL must explicitly identify this candidate at the approved loopback endpoint. No fallback to sporthub_dev_hoang. Wrong target/server fails before DDL. Do not configure spring.flyway.target to another version; this mode selects11. No application-properties defaults have been changed.

After the one-time safe setup, the command from sporthub-api remains `mvn spring-boot:run`. Do not execute now: separately verify/approve real server identity, exact successful V1?V6 and expected V5/V6 schema, metadata visibility/privileges/UTC/trigger prerequisites first. Current task performed no live migration/startup. Demo accounts, Season/V2, Tournament START/results and registration runtime must remain OFF; existing approved Membership/base Tournament capabilities can stay enabled only after the complete V11 installation is verified. Court arbitration remains blocked.

Only exact V1?V6 successful ordered/checksummed history can migrate; only exact V1?V11 fully verified history can take the validation-only restart path. Fresh/partial/V7?V10/unknown/failed histories reject. Preflight reuses V5/V6 metadata verifiers, enforces exact table/view/trigger inventory/definers and no routines/events, then exactly V7?V11 are pending. One migrate call executes5 migrations, full V11 schema/history verification and Flyway validate follow before normal Boot startup may continue. No history projections are supplied before authenticating the full lineage. Membership verification reuses the full V11 verifier; Tournament version() returns verified **base capability level7**, not fabricated seven-row history. Rank/account Season barriers are unchanged and can still block account initialization/demos on Season-bearing schemas.

A single private read-only BEFORE_EACH_MIGRATE callback is whitelisted only in this mode. With Flyway9.22.3 it verifies the actual migration Context connection (URL/catalog, server/port/principal, strict mode/FK/UK and literal UTC session) immediately before each V7?V11 SQL migration. It never SETs session state, creates bookings, changes results or performs DDL. Other callbacks are rejected; default/fresh/accepted-ten callback restrictions remain unchanged. The operator must already establish UTC/trigger conditions; the callback refuses non-UTC rather than fixing it.

Any failure or ambiguous outcome stops without retry, repair, clean, baseline, history writes or automatic recovery. Partial V7?V10 installation rejects on restart; preserve evidence and seek owner-directed remediation. A completed V11 restart only validates. Normal startup may still fail for an independent runtime prerequisite; schema installation is not activation or runtime/browser acceptance. The prior frozen fresh-only artifact predates this new source and must not be used as though it contained this path.


## Optional local V11 Tournament START composition

The later local workflow composition supports a separate, default-OFF Spring property: `sporthub.tournament.start.local-v11-enabled=true`. It requires the existing approved local auto-V11 + local Season/Registration setup, dev profile, exact localhost target/server and complete installed V1–V11 verification. It does not change migration selection or grant permission to install/repair anything. Historical rollout instructions above remain historical, separate operations.

For owner-controlled READ acceptance, from sporthub-api, append the opt-in to the existing startup configuration:

`mvn spring-boot:run "-Dspring-boot.run.arguments=--sporthub.tournament.start.local-v11-enabled=true"`

This property does not mint readiness by itself: the local START factory reuses the verified WorkflowRuntimeReady unit and full V11 schema/source/history/grant/identity checks. Historical V10 START readiness remains strict. Do not enable `sporthub.tournament.start.rollout-approved` or import the legacy exclusive workflow to use this local mode. No second DataSource, EntityManagerFactory or transaction manager is introduced; default startup still has no START writer.

Authenticated GET `/api/admin/tournaments/{id}/start-readiness` is an observation, not a command or approval token. Global capability and per-Tournament readiness must both pass; the actual START repeats the same locked preflight and version check. The response provides safe blockers, authoritative management version, official entrant/initial fixture counts and resolved options. It reports the first failed domain boundary; 401/403/503 remain failures.

Enabling this composition does not enable Match START, scheduling/Court writers, Results or Elo settlement. A separately owner-authorized POST Tournament START would persist only the immutable initial structure/receipt and CREATED Matches and set the Tournament ONGOING in one transaction. No command is sent at startup, on GET or on frontend mount/refresh. Real MySQL START/trigger acceptance and the first business POST remain separately authorized operations.

## Team-owned fresh V1–V13 development bootstrap

See [Vietnamese team setup](../TEAM_SETUP_J2EE.md). `DB_AUTO_MIGRATE_V13=true` selects exact V1–V12 from `db/migration` plus the single pinned V13 from `db/rank-terminal`. Default is OFF; V11/V12/production scopes remain unchanged. Only an explicitly configured loopback `sporthub_dev_*` schema with a non-root, schema-scoped principal is accepted. Empty installs1–13 once; exact complete13 verifies and validates without migrate. Partial history/drift rejects without repair, clean, baseline or retry. Full installed schema and actual UTC migration-session checks remain mandatory. Optional accounts-only demo seeding follows verification and does not create/reset Rank, enrollment, Season, Tournament or results. Bootstrap does not grant Workflow/Match/Result/Court capability.
