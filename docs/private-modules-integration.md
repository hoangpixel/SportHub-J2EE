# PRIVATE booking integration

Scope: Booking PRIVATE, mock Payment/refund, Voucher, Review and Owner/Admin Dashboard.
Target: develop. The repository README on main describes feature PRs into develop; the split starts at f0cc23a328944a746ac9b3183b12d107364048ab.
No Team/Registration/Roster implementation is included. Existing develop Team/Tournament/Match entities and placeholder pages remain unchanged.

## Dependencies and configuration

- Java 21, Maven, Node/npm, local MySQL and an installed Playwright/Edge browser for the one browser acceptance test.
- Existing MySQL, authentication and frontend dependencies are reused. Only H2 scope=test is added; package.json/package-lock.json stay at the develop versions.
- Normal datasource startup uses ddl-auto=validate. Automatic SQL initialization, migrations, seeds and mock payments are disabled by default.
- application-mysql-test.properties is an environment-only example: MYSQL_TEST_URL, MYSQL_TEST_USERNAME, MYSQL_TEST_PASSWORD, MYSQL_TEST_SCHEMA. Both MYSQL_TEST_ENABLED=true and MYSQL_TEST_MOCK_ENABLED=true must be explicit; a local matching sporthub_j2ee_test_* URL is required.
- Supply real runtime credentials/JWT keys only through private environment/configuration. Do not commit .env, credentials or generated browser session tokens. Test JWT keys are synthetic and test-scope only.
- MySQL test helper reads DB_URL/DB_USERNAME/DB_PASSWORD from environment or an ignored .env properties file. Optional MYSQL_TEST_CREDENTIALS_FILE points to an existing private properties file outside this worktree, read-only. No credentials are copied by the helper.

## Reproduce acceptance from a fresh checkout

Install existing frontend dependencies with npm ci in sporthub-user; this must not rewrite the lockfile.
In sporthub-api, first compile the test harness and generate the schema without connecting to a database:

~~~powershell
mvn test '-Dspring.config.import=' '-Dtest=J2eeSchemaDraftTest'
~~~

Review target/j2ee-schema-create-review.sql against src/test/resources/mysql/isolated-bootstrap.sql before bootstrap. This branch has 26 mapped tables, 112 DDL/index/constraint statements. The bootstrap also creates one test-ownership marker (27 total tables). It intentionally excludes the other worktree's team_members, tournament_team_members and roster snapshot additions.
The bootstrap is for a NEW EMPTY TEST SCHEMA, not a migration of the shared schema. It never clones personal data, resets an existing schema or enables ddl-auto=update.

Set MYSQL_TEST_CREDENTIALS_FILE privately if needed, or provide DB_* environment variables. The following obtains the dependency classpath from this checkout's generated schema-test report; it does not use another checkout's classes or packaged code:

~~~powershell
[xml]$report = Get-Content -LiteralPath target/surefire-reports/TEST-com.sporthub.integration.J2eeSchemaDraftTest.xml -Raw
$cp = ($report.testsuite.properties.property | Where-Object name -eq 'java.class.path').value
java -cp $cp com.sporthub.integration.MysqlTestEnvironment
mvn package '-Dspring.config.import=' '-Dsporthub.mysql-test.run=true'
~~~

The helper generates a fresh local sporthub_j2ee_test_YYYYMMDD_random schema, verifies server UUID/catalog/nonexistence before CREATE DATABASE, applies reviewed SQL only there, and stores a non-secret session in target/mysql-test-session.json. Every later fixture/test verifies its identity marker. Failed bootstrap is left for manual inspection; there is no automatic reset/drop/reuse.
If the target session file is missing or the schema/mapping changed, bootstrap a NEW schema; never substitute an existing shared database. Do not copy a session from the full-feature worktree.

The explicit MySQL run property executes eight real HTTP/JWT/concurrency tests; otherwise those tests skip and ordinary tests use H2. One final run on this split passed 320 backend tests including eight MySQL tests, with package success. This is independent of the other worktree's historical 359 result.
An offline Maven invocation may add -o and a private -Dmaven.repo.local path if dependencies already exist; do not put machine-specific cache paths into project configuration.

## React to real API/MySQL

After packaging, from repository root (keep the API running):

~~~powershell
.\scripts\Invoke-IsolatedMysqlTest.ps1 -Mode Verify
.\scripts\Invoke-IsolatedMysqlTest.ps1 -Mode Serve
~~~

The script accepts -JavaHome when needed. The API is loopback-only on 127.0.0.1:18086 and uses synthetic test users/JWTs, not real gateway credentials. It validates the prepared MySQL schema at startup. Stop it after testing.
From sporthub-user (separate terminal):

~~~powershell
$env:VITE_API_BASE_URL='http://127.0.0.1:18086/api'
npm run dev -- --host 127.0.0.1 --port 5173 --strictPort
~~~

Run only the focused PRIVATE browser test in another sporthub-user terminal:

~~~powershell
$env:J2EE_BROWSER_DATABASE='mysql'
# PLAYWRIGHT_MODULE may point to an existing Playwright installation.
node --test tests/j2ee-booking.e2e.mjs
npm run build -- --outDir ../sporthub-api/target/split-final-frontend
~~~

The browser creates/applies a voucher, books PRIVATE, pays, reloads without paying twice, reads history, cancels/refunds and submits a review/rating. Review in that browser case uses an explicitly labelled synthetic COMPLETED fixture. Actual API completion followed by review is tested separately in MySQL HTTP tests; the fixture is not evidence of completion behavior.
Screenshots and session JWTs are ignored under target; never stage them. The old broad browser fixture suite is not required for this split.

## Applied source policies

- QLDAPM hold is 15 minutes capped at first slot start, strict expiry boundary. Payment/refund remain MOCK only.
- Refund policy A-20261110 retains 20/15/5-minute free windows and exact inclusive thresholds/buffers/percentages from BookingRefundPolicy and its boundary tests, with HALF_UP rounding on paid amount.
- Live PENDING reserves voucher quota. Unpaid cancellation/expiry releases effective quota while retaining usage history. Paid/partially/fully refunded bookings remain consumed, as in QLDAPM.
- Review requires the booker, COMPLETED and the booking court; duplicates are rejected. Source provides create/read/rating and admin moderation, not customer edit/delete APIs.
- Dashboard aggregates payments without multiplying money across multiple details; owner scope is enforced. MySQL tests include multi-slot partial-refund reconciliation.

## Integration boundaries

Auth/JWT account-status checks, seed guards, date-aware public Court availability, safe config, shared React session/loading handling and payment/review routes are required dependencies. App.jsx deliberately omits Registration imports/routes. UserRepository, Team/TournamentTeam mappings and Team/Registration services/tests are not changed by the split.
The SQL includes unchanged develop entities required for startup; that is not an implementation of those other modules. Shared-schema deployment needs its own current-schema diff, both-application impact review and approved migration. No shared database write is authorized here.

Booking retains existing Match overlap checks and Court pessimistic locks. Huy's future Match writer must use the same Court-row lock, ascending Court IDs, a compatible lock order and fresh/current occupancy reads in the same transaction before writing a Match. Payment currently inherits datasource isolation and can hydrate details before waiting for Court: bidirectional integration must also control the post-lock read view (for example explicit READ_COMMITTED on both paths) and test that race. An absent Match writer and missing Registration adapters do not block PRIVATE acceptance, but no bidirectional Match concurrency is claimed.

## Commit and merge (not executed)

Prepared branch: feat/dat-private-integration, based on develop at f0cc23a328944a746ac9b3183b12d107364048ab.
Review git diff --cached --check and git diff --cached before committing. Suggested message:

~~~text
feat(dat): integrate private booking, mock payments, vouchers, reviews and dashboard
~~~

Commit only in this split worktree, then review a PR into develop. Do not merge into the original dirty worktree. A local merge is appropriate only later from a CLEAN checkout of develop after its existing changes are safely handled by the owner:

~~~powershell
git commit -m "feat(dat): integrate private booking, mock payments, vouchers, reviews and dashboard"
# Only in a clean develop checkout, not the current dirty original worktree:
git switch develop
git merge --no-ff feat/dat-private-integration
~~~

No commit, push or merge is performed by the preparation task. Local audit/evidence remains outside the staged patch.
