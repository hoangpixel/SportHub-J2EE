# P0 migration rehearsal and runtime configuration

Starting point: `feat/booking-baseline-20261129` at `cc55937`. The repository contained V1-V4;
references to V1-V6 in the earlier baseline audit were inaccurate. This change adds V5 and V6.
The schema diff is in [p0-migration-schema-diff.md](p0-migration-schema-diff.md).

## Versioned changes

- V5 extends V4 Booking and adds Payment, Voucher, VoucherUsage and Review, foreign keys,
  occupancy index and uniqueness of a payment per booking. It widens booking codes to 50,
  validates status/type before ENUM conversion and recovers an absent booking timestamp only
  from existing detail timestamps or updated_at. Unknown statuses, unrecoverable timestamps
  and duplicate payments stop the migration. No fabricated financial data or current-time backfill.
- V6 adds nullable registration review/snapshot metadata and the TeamMember/roster tables.
  It does not invent a captain, approve an existing registration, or manufacture a rank snapshot.
  These schema dependencies are required to validate the checkpointed application, but do not
  mean Tournament/Rank policies have been implemented.
- V1-V4 are unchanged, including their bytes/checksums. No Flyway repair or clean is needed on
  a valid V4 installation. Standard upgrades run V5-V6. A clean installation runs V1-V6.

## Profiles and guards

| Mode | Hibernate | Flyway | SQL init / Liquibase | Seed / mock |
| --- | --- | --- | --- | --- |
| default `dev` | validate | off | never / off | off |
| `runtime` (combine with prod/production where appropriate) | validate | off | never / off | off |
| explicit `migrate` | validate | on, clean/baseline-on-migrate/create-schemas off | never / off | off |
| ordinary tests | isolated H2 create-drop | off | never / off | test-owned fixtures only |
| owned MySQL workflow tests | validate | off during HTTP tests | never / off | seed off, mock explicitly isolated |

`migrate` additionally requires `MIGRATION_ENABLED=true`, an exact `MIGRATION_SCHEMA` and
`MIGRATION_SERVER_UUID`. SharedDatabaseSafetyConfig checks the declared target and
FreshE2eGuard checks the live JDBC URL/catalog, server UUID, strict mode, foreign_key_checks
and unique_checks before Flyway can create history or execute DDL. Flyway must use JPA's
datasource; hidden datasource overrides are rejected. Production profiles still require the
existing separate `PRODUCTION_MIGRATIONS_ENABLED=true` deployment opt-in, mapped to
`app.migration.production-enabled` by the base configuration.

The migration profile is an explicit write mode, not a bypass for update/create-drop or SQL init.
Keep normal serving in runtime/dev mode. Any dev seeding requires its own opt-in and the
existing dev-only/live-target guard; the P0 commands below never enable seed or demo accounts.
Do not run the user's locally modified application.properties against a group database to test P0.
The committed profiles contain no credentials. Retain private .env/config outside Git.

## Rehearse without touching the configured source

Prerequisites: Java 21, Maven/dependencies, local MySQL and credentials already used for this
repository. The script reads DB_URL/DB_USERNAME/DB_PASSWORD from environment, .env or the
private local configuration without logging values. The source connection is read-only with a
consistent transaction. All destinations are new random `sporthub_j2ee_test_*` schemas on the
verified local server; existing schemas are never reset or dropped.

From repository root:

```powershell
.\scripts\Invoke-MigrationRehearsal.ps1 -Run -BuildDirectory target/p0-build
```

Override `-MavenRepository` if the normal user cache is elsewhere. The output directory stays
inside sporthub-api, separate from IDE target/classes. This also avoids the previous wrapper
startup problem by using the installed Maven.

The script executes `MigrationPrepareMysqlTest` with explicit opt-ins. It:

1. Builds a V4 reference using only published V1-V4.
2. Creates a clean schema with V1-V6 and reruns migrate/validate with nothing pending.
3. Copies all source table definitions and rows to a new schema. It inserts data before adding
   foreign keys and then restores each FK with checks enabled; it never disables FK checks.
4. Compares all original-column values by primary key using row counts and SHA-256. Unknown
   tables, incompatible types, missing mandatory values or existing history refuse legacy adoption.
5. For the specifically verified no-history clone, aligns missing V1-V4 tables/columns/indexes/FKs,
   verifies original data again, then explicitly baselines that clone at 4 and runs V5-V6.
   This is an offline adoption rehearsal; the application still refuses automatic baseline.
6. Verifies the source's table definitions and data fingerprints are unchanged.

The source observed in this session had 18 tables and no history. Do not generalize this into
permission to baseline another database: inspect its schema and history first. A database already
managed by Flyway must retain that history and use normal incremental migration, not adoption.
The helper cannot target the configured source or arbitrary preexisting destinations.

Private evidence under ignored `sporthub-api/target/p0` includes source/V4/fresh/clone schema
definitions, source-copy fingerprints, and `fresh-session.json` / `clone-session.json`. There is
no source data dump in Git. The cloned database itself contains private source data; keep it local.

## Application and workflow acceptance

From sporthub-api, run this once per label `fresh` and `clone`:

```powershell
$label='fresh' # repeat with clone
mvn -o "-Dmaven.repo.local=$env:USERPROFILE\.m2\repository" `
  '-Dsporthub.build.directory=target/p0-mysql-acceptance' test '-Dspring.config.import=' `
  '-Dtest=J2eeBookingMysqlIntegrationTest,MigrationStartupMysqlTest' `
  '-Dsporthub.mysql-test.run=true' "-Dsporthub.mysql-test.session=target/p0/$label-session.json"
```

This starts the real app with Hibernate validate, executes HTTP Booking -> Voucher -> mock
Payment -> completion -> Review, tests races/refunds/quota, reads a preexisting booking through
the API on the clone, rejects a second payment at the database unique key and rejects an orphan
review at its FK. A second context restarts the app with the actual migrate profile, identity guard,
Flyway history validation and JPA validation, with no migration pending.

Full backend regression plus migration rejection/preservation cases:

```powershell
mvn -o "-Dmaven.repo.local=$env:USERPROFILE\.m2\repository" `
  '-Dsporthub.build.directory=target/p0-verify' clean verify '-Dspring.config.import=' `
  '-Dsporthub.migration.rehearsal=true'
```

Three isolated MySQL safety cases cover unknown status, missing historic timestamp and preserving
amounts/IDs/booking details when recovering a known timestamp. These create additional new
schemas and leave failed cases intact for inspection. MySQL DDL is not transactional: do not
blindly run repair or remove failed history. Diagnose the exact data, correct a copy and rehearse
again. Schema cleanup is deliberate manual work outside this script.

P0 does not add quote/revision/idempotency redesign, PayOS, review editing or Rank providers.
Never use Flyway clean, baseline-on-migrate, ddl-auto=update or edits to V1-V4 as a shortcut.
