# Venue staff and base court operations (J2EE)

## Scope

These endpoints provide venue staff assignment and **configured court status**.
They do not implement booking submission, booking decisions, check-in, use sessions,
payment, booking/match conflict checks, or booking persistence. Existing booking
code is unchanged. They are not a complete port of NET's CourtOperationsController.

In particular, `AVAILABLE` means the court is enabled in configuration, **not** that
it is unoccupied. Do not use this response to approve a booking or allow check-in.
Person 3 must add occupancy/conflict checks before using this status-changing
endpoint as a full live-operations workflow. The endpoint currently changes only
the configured status and does not protect existing bookings from maintenance
or unavailable-status changes.

## Endpoints

All paths are relative to `/api` and require existing JWT authentication.

| Method | Path | Permission and scope |
| --- | --- | --- |
| GET | `/venue-people?role=STAFF&keyword=...` | `UPDATE_OWN_VENUE`; OWNER or ADMIN. Only ADMIN may search OWNER. Active accounts, max 50, username/full-name search. |
| GET | `/owner/venues/{venueId}/staff` | `UPDATE_OWN_VENUE`; venue OWNER or ADMIN. Includes revoked assignments. |
| PUT | `/owner/venues/{venueId}/staff/{userId}` | Same management scope; active venue and active STAFF account required. No body. Repeated PUT preserves the original assignment time while already active. |
| DELETE | `/owner/venues/{venueId}/staff/{userId}` | Same management scope. Revokes without deleting history. No body. |
| GET | `/staff/venues` | `VIEW_VENUES` and STAFF role; active assignments of the current active account only, ordered by venue name. |
| GET | `/operations/courts?venueId=...&sportId=...&keyword=...&status=...` | `VIEW_COURTS`; ADMIN sees all, OWNER sees owned venues, STAFF sees actively assigned venues. Ordered by court name. Filters status after applying inactive-venue status. |
| PUT | `/operations/courts/{id}/status` | `OPERATE_COURTS` plus the same venue scope. Body `{"status":"AVAILABLE"}`, `UNAVAILABLE`, or `MAINTENANCE`. Inactive venue/court cannot be reactivated here. |

Mutations return 204. Invalid input returns 400, unauthorized scope returns 403,
missing resources return 404, and inactive venue/court conflicts return 409 through
the existing error handler. Existing JWT failures continue to return 401.

## Response contracts

- Person: `id`, `username`, `fullName` (nullable).
- Staff assignment: `userId`, `username`, `fullName` (nullable), `isActive`,
  `assignedAt`, `revokedAt` (nullable), `canOperate`. `canOperate` requires an
  active assignment and active STAFF account; executing status changes additionally
  requires the caller's `OPERATE_COURTS` permission.
- Assigned venue: `id`, `name`, `address`, `city`, `district`, `ward`, `status`.
- Operations court: `id`, `name`, `venueId`, `venueName`, `sportId`,
  `configuredStatus`, `status`. `status` becomes `INACTIVE` for an inactive venue;
  otherwise it equals `configuredStatus`. No fabricated booking/session data or
  `IN_USE`/`RESERVED`/overdue values are returned.
- Assignment timestamps are UTC. Reactivation refreshes `assignedAt`, clears
  `revokedAt`, and reuses the same `(venueId, userId)` row.

## Schema and permissions

- `docs/database/venue-staff-assignments.sql` is an additive MySQL/InnoDB script.
  It adds only the assignment table, primary key, index and foreign keys; no
  booking/session table is changed. Apply it to the intended schema after normal
  review/backup when database changes are approved.
- The project still uses its existing `ddl-auto=update`. No global schema or
  engine setting has been changed and no production migration is auto-run by this
  patch. The SQL is available for deployments that apply DDL explicitly.
- `OPERATE_COURTS` is added to the permission catalog and new OWNER/STAFF defaults.
  Existing customized role grants are intentionally preserved: the current seeder
  only applies defaults to roles with no grants. An administrator must grant
  `OPERATE_COURTS` through the existing access-control API/UI for existing roles.
  ADMIN retains all permissions under the existing convention. Reauthenticate if
  needed after role/permission updates.
- Assignment writes serialize on the venue row, not on a booking or reservation.
  Ownership and staff-account eligibility are checked before persisting. Revoked
  assignments remain available for audit.
- Status writes update only `status` and `updatedAt`, and recheck active venue/court
  state in the update statement, without overwriting other court fields.
- Frontend staff/operations tabs remain a separate integration task; this patch
  adds backend contracts without replacing the existing frontend placeholders.

## Verification

Run from `sporthub-api`:

```powershell
mvn '-Dtest=VenueStaffOperationsTest' test
mvn '-Dtest=VenueStaffOperationsTest,CourtServiceTest,VenueServiceTest,CourtCatalogRepositoryTest,ManagedTimeSlotControllerTest' test
mvn '-Dtest=VenueStaffOperationsTest,CourtServiceTest,VenueServiceTest,CourtCatalogRepositoryTest,ManagedTimeSlotControllerTest,CourtScheduleServiceTest,CourtPriceServiceTest,AvailabilityServiceTest' test
```

`VenueStaffOperationsTest` uses the existing H2 test dependency by default and
real Spring Data repositories, persistence, transactions and method-security
proxies. It also exercises HTTP contracts with MockMvc. Test transactions roll
back fixtures; the default H2 test schema is disposable. The default DDL setting
is `create-only` (never drop tables), and schema-generation errors halt startup.

For MySQL, use a **new, empty, isolated test database**. Never point this suite at
the application schema: its fixtures use fixed test usernames and role names.
Override these environment variables before the same focused test command:

```text
STAFF_TEST_DB_URL=jdbc:mysql://127.0.0.1:3306/<isolated_test_database>?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Ho_Chi_Minh
STAFF_TEST_DB_USERNAME=<test_database_user>
STAFF_TEST_DB_PASSWORD=<test_database_password>
STAFF_TEST_DB_DRIVER=com.mysql.cj.jdbc.Driver
STAFF_TEST_DB_DIALECT=org.hibernate.dialect.MySQLDialect
STAFF_TEST_DB_DDL=create-only
```

`create-only` creates tables without dropping existing tables. Use only a new test
database; for a prepared compatible test schema, use `validate` instead. Cleanup
of isolated MySQL schemas is left to the developer, not performed automatically.

## Files in this change

Backend files are relative to `sporthub-api/src/main/java/com/sporthub`:

- `controller/VenueStaffController.java`
- `controller/CourtOperationsController.java`
- `entity/VenueStaffAssignment.java`
- `entity/VenueStaffAssignmentId.java`
- `dto/response/VenuePersonResponse.java`
- `dto/response/VenueStaffResponse.java`
- `dto/response/StaffVenueResponse.java`
- `dto/response/OperationsCourtResponse.java`
- `repository/VenueStaffAssignmentRepository.java`
- `repository/UserRepository.java` (additive people query)
- `repository/VenueRepository.java` (additive ownership/staff-write queries)
- `repository/CourtRepository.java` (additive scoped operations queries/update)
- `constant/Permissions.java`
- `seeder/PermissionSeeder.java`

Other files:

- `sporthub-api/src/test/java/com/sporthub/controller/VenueStaffOperationsTest.java`
- `docs/database/venue-staff-assignments.sql`
- `docs/venue-staff-operations.md`

Pre-existing Venue/Court migration edits and frontend edits are preserved; this
change does not edit booking controllers, booking services or booking entities.

## Results (November 20, 2026)

- `mvn -q -DskipTests compile`: passed.
- Expanded focused regression command above: 68 tests, no failures, errors or skips.
  This includes 15 new staff/operations tests and 53 existing relevant tests.
- MySQL server: 8.0.46. The 15 new tests passed against MySQL, first with generated
  schema in an isolated database and then with the supplied assignment SQL applied
  to an isolated copy of empty prerequisite tables, using Hibernate `validate`.
- The assignment table was verified as InnoDB, with one composite primary key,
  two foreign keys, and zero assignment fixture rows remaining after rollback.
- The application database was not migrated or populated by these verification
  runs. The existing `ddl-auto=update` property remains unchanged.
- Isolated schemas retained for inspection (no automatic cleanup):
  `sporthub_staff_ops_test_20261120_08ffeb2a` and
  `sporthub_staff_ops_test_20261120_08ffeb2a_sql`.
- Logs and summaries are under `sporthub-api/target/staff-operations-*`.
- No frontend files changed, so no frontend build/test was run for this API-only
  change. Full application startup/JWT HTTP integration against the live database
  was not tested; method authorization and HTTP response contracts were tested
  with real persistence and MockMvc.
