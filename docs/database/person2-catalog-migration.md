# Person 2: catalog schema migration and DTO projection

## Scope and rollout decision

This change covers only venues, courts, court_schedules, time_slots and
court_prices. It does not migrate booking, payment, voucher, review, match,
reservation locks or another contributor's persistence implementation.

The project currently has no Flyway/Liquibase baseline. Existing databases also
contain other contributors' tables, and Hibernate validates all mapped entities,
not just these five tables. Therefore application.properties deliberately retains
its existing ddl-auto=update default. No automatic migration or dependency was
added. Changing the shared default to validate without migrating the rest of the
project would risk breaking startup.

The optional schema-validate Spring profile sets ddl-auto=validate. Enable it
only after preparing the complete database, not merely these five tables. Do not
use create, create-drop or update to verify a production migration.

## SQL migration

File: docs/database/person2-catalog-20261120.sql

Requirements: MySQL 8.0, a selected database, existing users and sports tables with
compatible BIGINT primary keys, InnoDB, and privileges for CREATE/ALTER TABLE,
REFERENCES, CREATE/ALTER ROUTINE, EXECUTE, SELECT and UPDATE. The caller must also
be allowed to prepare statements inside the temporary helper procedures. The
script never converts a storage engine or disables foreign-key checks.

The migration:

- Creates missing catalog tables in dependency order, using the current entity
  column definitions. Does not recreate any existing table or remove extra columns.
- Adds missing optional columns. If a required column is absent from a populated
  table, stops and requires an explicit business-approved backfill. Does not
  invent owner IDs, relationships, prices or other required data.
- Preserves existing IDs and foreign references. Adds missing indexes, unique
  keys and foreign keys; recognizes equivalent existing keys instead of relying
  solely on Hibernate-generated names.
- Refuses duplicate court/day schedules, duplicate slot intervals and orphan
  references instead of deleting, merging or reassigning rows.
- Widens a shorter courts.name VARCHAR to 150 and legacy description VARCHAR or
  TINYTEXT columns to TEXT. Does not narrow longer address/name/text columns.
- Retains court_schedules.available for compatibility. Fills only NULL flags:
  available from is_active (TRUE only when both are unknown), then is_active from
  available. Existing non-NULL flag values are not overwritten. Does not reconcile
  conflicting non-NULL flags automatically; review these before rollout.
- Leaves missing optional business values NULL. An upgraded venue/court may still
  require explicit status, opening-hour or price configuration through management
  APIs before being available. It does not fabricate those values.
- Does not seed fictional courts or prices. The existing TimeSlotSeeder still
  seeds common hourly slots only when the catalog is empty at application startup.
- Removes its own helper routines after success. A second successful run is safe.

### Before applying to a real database

1. Stop application writers and take a complete, restorable database backup,
   including routines/triggers and tables referenced by other modules. Test the
   restore separately. Keep the original database unchanged until staging passes.
2. Rehearse on a restored staging copy. Review duplicates, orphan references,
   NULL required values, conflicting schedule flags, custom collations/types,
   triggers and foreign-key policies. This script is not a universal converter for
   arbitrary incompatible schemas; unexpected types or constraints need manual
   review. Preserve other contributors' constraints and business data.
3. Run with the intended database named explicitly. From the repository root,
   the MySQL client command below prompts for the password; do not place it in
   source code or command-line arguments:

~~~powershell
mysql.exe --user=root --password --database=<staging_database> --abort-source-on-error --execute="source docs/database/person2-catalog-20261120.sql"
~~~

Use forward slashes for the source path. Do not use --force: failures must stop
execution. MySQL DDL implicitly commits, so the entire file cannot be rolled back
as one transaction. Earlier successful DDL/backfill statements may remain after
an error. ALTER TABLE can also acquire metadata locks; schedule a maintenance
window and rehearse on realistically sized data.

4. Inspect the error and preserved rows if execution stops. Do not blindly delete
   duplicate rows, disable constraints, reset the database or use ddl-auto=update
   as a repair mechanism. Resolve required data explicitly with its owner.
5. A failed run can leave these helper routines behind. Only after confirming
   these are the routines created by this migration, remove them in the SAME
   staging database before retrying:

~~~sql
DROP PROCEDURE IF EXISTS p2_catalog_20261120_apply;
DROP PROCEDURE IF EXISTS p2_catalog_20261120_fk;
DROP PROCEDURE IF EXISTS p2_catalog_20261120_index;
DROP PROCEDURE IF EXISTS p2_catalog_20261120_column;
~~~

6. Re-run the SQL, validate schema, compare row counts/IDs/amounts and references
   against the backup, then exercise Venue/Court/Schedule/Price APIs. Promote only
   after all mapped modules validate. To opt into validation at application start:

~~~powershell
mvn.cmd spring-boot:run "-Dspring-boot.run.profiles=schema-validate"
~~~

Do not attempt a destructive reverse migration on live data. Restore the tested
backup into a separate database and coordinate any switchover if recovery is needed.
This change has NOT applied the SQL to the application database.

## CourtSummaryDto contract

Unchanged endpoints:

- GET /api/courts/summaries: Spring Page<CourtSummaryDto>, existing keyword,
  sportId, venueId, status, page, size, sortBy and direction parameters.
- GET /api/courts/{id}/summary: CourtSummaryDto; existing not-found exception path.

Unchanged JSON item: id (Long), name (String), venueId (Long), sportId (Long).
CourtRepository now uses JPQL SELECT new with an explicit count query for the
paged list and a constructor projection for detail. CourtService no longer maps
loaded entities into summary DTOs. Filtering, sort whitelist, pagination,
controller/security configuration and full CourtResponse endpoints are unchanged.

Person 3 should use id as courtId. Schedule, slot, price and base availability
contracts remain unchanged; summary is not a booking eligibility confirmation.

## Reproducible verification

From sporthub-api, the focused regression command is:

~~~powershell
mvn.cmd -o "-Dtest=CourtSummaryProjectionTest,CourtCatalogRepositoryTest,CourtServiceTest,CatalogPageRequestTest" test
~~~

CourtSummaryProjectionTest defaults to isolated H2. It checks all four DTO fields,
name/description filtering, sport/venue/status filters, sorting both directions,
page totals and empty pages, the existing missing-ID behavior, sort validation,
and zero Hibernate entity loads for list and detail projections.

For SQL verification, from the repository root:

~~~powershell
node sporthub-api/scripts/verify-person2-migration.mjs
~~~

Requirements: Node.js and mysql.exe on PATH (or MYSQL_CLI set to its absolute
path), with CREATE DATABASE privileges. Connection settings are DB_URL,
DB_USERNAME and DB_PASSWORD from the process environment or sporthub-api/.env;
process values take precedence. P2_SCHEMA_SOURCE can override the source database
whose empty prerequisite table structures are copied. No source rows are copied.

The script creates uniquely named sporthub_p2_test_* databases and retains them
for inspection. It never drops a database. It reads source table metadata but
never writes source tables. Failed runs can leave additional isolated schemas;
cleanup is a separate explicit decision. Results are saved to
sporthub-api/target/person2-migration-verification.json.

For projection tests against the fresh schema named in that report, set:

~~~powershell
$env:P2_TEST_DB_URL = 'jdbc:mysql://localhost:3306/<fresh_test_schema>?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Ho_Chi_Minh'
$env:P2_TEST_DB_USERNAME = '<test_user>'
$env:P2_TEST_DB_PASSWORD = '<test_password>'
$env:P2_TEST_DB_DRIVER = 'com.mysql.cj.jdbc.Driver'
$env:P2_TEST_DB_DIALECT = 'org.hibernate.dialect.MySQLDialect'
$env:P2_TEST_DB_DDL = 'validate'
mvn.cmd -o '-Dtest=CourtSummaryProjectionTest' test
~~~

Use only the isolated test schema, NEVER the application database. Fixtures are
transactionally rolled back. Remove these process-local P2_TEST_DB_* variables
when returning to default H2 tests. The validation context includes all mapped
entities: non-Person-2 tables are empty structure-only copies, while the five
catalog tables are created by the supplied SQL, not by Hibernate.

## Verified November 20, 2026

- Focused backend regression: 29 tests passed, no failures/errors/skips (H2/unit).
- MySQL 8.0.46 migration script: 8 checks passed: fresh table creation/FKs,
  successful idempotent rerun, legacy data preservation and inactive flags,
  duplicate slots, duplicate schedules, orphan references, missing required data,
  and missing prerequisite tables.
- MySQL projection suite: 4 tests passed with ddl-auto=validate against
  sporthub_p2_test_20261120_a3454e5c_fresh. Hibernate schema validation succeeded.
- Legacy preservation fixture: sporthub_p2_test_20261120_a3454e5c_legacy.
  Original IDs, references, descriptions, 400-character address, decimal amounts
  and disabled schedule survived migration and a second run unchanged.
- Evidence: sporthub-api/target/person2-migration-verification.json and
  sporthub-api/target/person2-projection-mysql.log. Retained schemas are listed
  in the JSON report; no application database migration/data write was performed.
- No frontend changes; frontend build/tests are not needed for these two items.
- This is NOT a claim that every booking flow or full-project MySQL integration
  has been verified. Those remain separate contributor/integration work.
