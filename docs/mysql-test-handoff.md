# Dat: five-module integration handoff (2026-11-17)

## Baseline integration update (2026-11-29)

The historical evidence below predates integration with `origin/develop` at `137bb92`.
The merged bootstrap now contains 35 mapped tables and 160 statements, plus the ownership marker.
It includes Support/email and current venue/court mappings. It remains an empty-test-schema bootstrap,
not a migration for an existing database.

Use an isolated Maven output directory when an IDE also builds `target/classes`:

~~~powershell
mvn -o '-Dmaven.repo.local=C:\Users\Dat\.m2\repository' '-Dsporthub.build.directory=target/baseline-build' clean verify '-Dspring.config.import='
# From repo root, create a NEW schema, then validate its identity:
.\scripts\Invoke-IsolatedMysqlTest.ps1 -Mode Bootstrap -BuildDirectory target/baseline-build
.\scripts\Invoke-IsolatedMysqlTest.ps1 -Mode Verify -BuildDirectory target/baseline-build
# From sporthub-api:
mvn -o '-Dmaven.repo.local=C:\Users\Dat\.m2\repository' '-Dsporthub.build.directory=target/baseline-build' test '-Dspring.config.import=' '-Dtest=J2eeBookingMysqlIntegrationTest' '-Dsporthub.mysql-test.run=true'
# From repo root:
.\scripts\Invoke-IsolatedMysqlTest.ps1 -Mode Serve -BuildDirectory target/baseline-build
~~~

Adapt the Maven cache path to the machine. `Serve` exposes only the three fixture/helper classes,
not the entire test classpath, so unrelated test `@Configuration` classes cannot enter application scanning.
The MySQL suite now has 10 cases, including cross-endpoint hold/payment/idempotency behavior.
The current schedule board is bridged to the session draft used by voucher/payment confirmation.
Node 22.22.2 satisfies the frontend test dependencies in the incoming lockfile.
Local checkpoint/merge operations were performed on 29 November; the original Booking branch was preserved.
See the private `J2EE_BASELINE_AUDIT.md` for current results and limitations.

Scope: PRIVATE Booking, mock Payment/refund, Voucher, Review, Owner/Admin Dashboard.
Keep existing Team/Registration/Roster intact; their production policies are not prerequisites for PRIVATE Booking.
No source repository edits, staging, commits, shared-schema writes or real gateway transactions were performed.

## Parity checklist

| Area | Applied behavior / necessary difference |
| --- | --- |
| Booking | Reused QLDAPM API/DTO/service/React; 15-minute hold capped at first slot start, strict expiry boundary; existing J2EE Match occupancy retained at create and pay. |
| Refund A-20261110 | Reused source policy and boundary oracles: free windows 20/15/5 minutes for lead >=120 / >=15 / <15 minutes; inclusive free-window boundary and 5/10-minute buffer; HALF_UP on paid amount. See BookingRefundPolicyTest for second-level thresholds, not a simplified UI formula. |
| Voucher | Source row-lock quota policy: live pending reserves; unpaid cancellation/expiry releases effective quota without deleting usage; confirmed/completed payment including partial/full refunds remains consumed. |
| Payment | MOCK only, booking ownership, booking/court/voucher locks, one payment per booking, repeat cancellation idempotent, stored refund metadata and history. No IPN/gateway. |
| Review | Source supports create/read/rating and admin visibility moderation, not user edit/delete. Only actual booker + COMPLETED + matching court; unique per booking. No invented edit/delete API. |
| Dashboard | Source payment-level aggregates with EXISTS owner scoping, not SUM over booking-detail joins. MySQL two-slot payment 200000, refund 100000, net 100000 verified. |
| React | Source API services/pages retained (normalized parity); J2EE venue API addition and routes/session-aware shell integration. Loading/error/empty states already implemented. |
| Missing before this round | Explicit restricted MySQL-mock opt-in, current full test bootstrap, actual MySQL HTTP/concurrency and browser evidence. Implemented here without new dependencies. |

## Isolated MySQL workflow

Prerequisites: Java 21, existing Maven/npm dependencies, local MySQL supporting the current mappings.
Credentials come from the target API's ignored .env properties (DB_URL, DB_USERNAME, DB_PASSWORD), overridden by process environment. Never echo them or pass them as shell arguments.
Bootstrap accepts only localhost/127.0.0.1, generates a fresh sporthub_j2ee_test_YYYYMMDD_random schema, checks server UUID/catalog/absence before CREATE DATABASE, and never resets/reuses a schema.
The ownership marker and ignored target/mysql-test-session.json must match on subsequent runs. DDL failure leaves only that new schema for manual inspection, not an automatic retry/drop.

From sporthub-api, initially build test classes/runtime without MySQL opt-in:

~~~powershell
mvn -o package '-Dspring.config.import='
~~~

From repository root:

~~~powershell
.\scripts\Invoke-IsolatedMysqlTest.ps1 -Mode Bootstrap
.\scripts\Invoke-IsolatedMysqlTest.ps1 -Mode Verify
~~~

Bootstrap runs src/test/resources/mysql/isolated-bootstrap.sql: all 28 current mapped tables, indexes and foreign keys (123 statements), plus one ownership-marker table. It is NOT an incremental migration for an existing database.
The historical REVIEW_ONLY SQL proposals are not executable acceptance scripts; do not remove their SIGNAL guards to deploy them.
If Team/Registration mappings change, regenerate the offline draft with J2eeSchemaDraftTest and review/update the complete isolated bootstrap. Never force compatibility with ddl-auto=update.
Existing/shared schema deployment still requires a read-only current-schema diff, both application owners' impact review, and a separately approved incremental migration. This handoff does not authorize it.

MySQL HTTP/JWT tests (from sporthub-api):

~~~powershell
mvn -o test '-Dspring.config.import=' '-Dtest=J2eeBookingMysqlIntegrationTest' '-Dsporthub.mysql-test.run=true'
~~~

Without the explicit system property, all eight MySQL tests skip; ordinary tests use isolated H2.
The MySQL suite inherits six existing real HTTP cases and adds quota lifecycle and multi-slot partial-refund/dashboard cases; it does not relabel H2 as MySQL.
The final acceptance command also ran all backend tests and packaging with the MySQL opt-in enabled.

Browser API (root; keep running in its terminal):

~~~powershell
.\scripts\Invoke-IsolatedMysqlTest.ps1 -Mode Serve
~~~

React (sporthub-user; keep running in another terminal):

~~~powershell
$env:VITE_API_BASE_URL='http://127.0.0.1:18086/api'
npm run dev -- --host 127.0.0.1 --port 5173 --strictPort
~~~

Browser test (sporthub-user, Playwright and Edge installed; PLAYWRIGHT_MODULE may point to an existing installation):

~~~powershell
$env:J2EE_BROWSER_DATABASE='mysql'
node --test tests/j2ee-booking.e2e.mjs
~~~

The one real browser case creates/applies a voucher, books PRIVATE, pays, reloads without paying again, reads history, cancels/refunds, submits review and checks rating. The browser review uses a separately labelled synthetic COMPLETED fixture; genuine completion through the API followed by review is proven by the MySQL HTTP test, not that fixture.
Desktop/mobile screenshots live under ignored sporthub-api/target/j2ee-browser. Never publish the browser fixture JSON: it contains synthetic JWTs.

Frontend build (sporthub-user):

~~~powershell
npm run build -- --outDir ../sporthub-api/target/mysql-final-frontend
~~~

The optional application-mysql-test.properties is an environment-only example. Set MYSQL_TEST_URL/USERNAME/PASSWORD/SCHEMA and explicitly MYSQL_TEST_ENABLED=true plus MYSQL_TEST_MOCK_ENABLED=true. The profile alone cannot enable mock on arbitrary/shared URLs. DDL remains validate; startup SQL, migrations and seeds remain disabled. Normal profiles keep mock disabled.

## Booking-Match coordination contract for Huy

No Match scheduling writer, callback or booking/payment scheduler exists in current production source. Booking create uses READ_COMMITTED and locks Court via BookingCourtRepository.lockById. Payment locks Booking first, then Court IDs in ascending order, then voucher, and rechecks Match overlap.
Huy's future writer must use the SAME pessimistic Court-row lock in the SAME database transaction before checking live Booking holds/confirmed/completed occupancy and Match intervals, then writing/rescheduling Match. Lock all affected Court IDs in ascending order; do not acquire Booking locks after Court locks if a path can contend with payment's Booking-then-Court order. Use fresh READ_COMMITTED occupancy reads, half-open intervals (start < otherEnd AND end > otherStart), and the same hold cutoff/capped start semantics. A common lock alone with a stale REPEATABLE_READ snapshot is insufficient.
Payment currently inherits the datasource isolation and may hydrate details before waiting for its Court lock; the future writer integration must also ensure Payment's post-lock Match check uses a fresh/current view (for example explicit READ_COMMITTED on both paths) and test the coordinated wait/race. No claim is made that Court locking alone solves a stale snapshot.
Two-direction scheduling/booking concurrency remains unaccepted until that writer exists. One-direction existing Match conflict and adjacent-slot behavior passed on real MySQL; PRIVATE booking is independently accepted.

## Merge boundaries

The local audit's mysql-merge-scope-20261117.json enumerates exact candidate paths, shared hunks, outside-scope paths and exclusions. It is a handoff aid, not a staging instruction.
Include five-module backend/DTO/entity/enum/repository/service/controller/error handling and matching React API/pages/tests together. Keep pom H2 test dependency, security/JWT account-status hardening, safe seeder defaults and public date-aware Court endpoint; MySQL connector already exists. No lockfile change is needed in this round.
Shared files need hunk review: App.jsx payment-history/review-write vs Registration routes; user-layout payment links/session handling vs existing Team links; admin-shell payment-session/scoped menus; UserRepository's case-insensitive Team lookup is NOT a five-module dependency. Preserve unrelated current hunks; never stage a whole shared file blindly.
The test bootstrap covers current Team/Registration mappings, even though their feature changes are outside this five-module merge. A selectively split branch needs its own schema generation/build; this run validates the current complete worktree, not an uncreated partial patch.
Exclude personal .env/config values, secrets, Word, audit/evidence, logs, target/dist and the preexisting package-lock.json diff. Include the non-secret MySQL profile, isolated SQL/test helpers/script and this runbook. No Git operation was performed to split or commit changes.

## Readiness and limitations

- Five modules: technically ready for integration review/merge on the validated current snapshot, with the dependency/shared-hunk boundaries above; a separately selected patch has not been built.
- Local MySQL PRIVATE mock demo: ready with the explicitly isolated schema and verified commands. This does not approve the shared database or real payment deployment.
- Not accepted: shared MySQL migration/demo, real gateway/refund, Open Play Join/Leave, future Match writer race, or Team/Registration browser/MySQL acceptance. Missing TournamentRegistrationPolicy (Huy) / RankSnapshotProvider (Hoang) still gate Registration only.
- Evidence and exact executed test counts are appended to the local CODEX_REPORT.md; historical 16/11 H2/browser counts are not new MySQL evidence.
