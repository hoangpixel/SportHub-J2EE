# V7 default Court ? source integration completed; live execution NOT performed

## Source and lineage

The reviewed candidate was promoted unchanged to sporthub-api/src/main/resources/db/migration/V7__tournament_default_courts.sql.
The original review copies remain available; their historical review-only SQL comments are preserved byte-for-byte.
SHA256 (all three copies, UTF-8 LF): d85cb6231409a4f006202d34aa7410c145e7c6c3c4c3ddb9b59206ca503f7fe6.
V1-V6 bytes are unchanged. One existing Flyway history, no baseline/outOfOrder/repair/clean.

V7 adds two composite unique parent indexes and tournament_default_courts with signed BIGINT identities, primary tournament_id, and two composite RESTRICT foreign keys.
No backfill or Match/booking/roster/Rank/Season objects. Parent Venue/Sport moves now conflict when referenced by a default Court; coordinate this restriction with Venue/Court maintainers before rollout.

## Guarded runtime

Normal dev target remains 6: fresh default startup installs V1-V6, and existing V6 is validate-only. Merely adding the V7 file never upgrades V6.
Only explicit spring.flyway.target=7 opts in to V7 through the existing guarded startup path.
After a successful V7 installation, ordinary default startup validates all seven installed migrations and their objects without migrating again.
Existing V4/V5 upgrade consent and protected owner/production target restrictions remain enforced.
No new profile, property file or environment variable was introduced.

Full source inventory is exactly seven, all source pins/checksums validated. Installed history must be exactly six or seven on the Tournament path.
Membership retains its exact legacy five-version verification outside portable dev and verifies both Tournament schemas when seven are installed.
Tournament verification checks complete V6 plus V7 tables/columns/defaults/types, parent identities, exact mapping indexes, visible BTREE/full-length keys, composite FK order/schema/actions, and rejects extra mapping columns, indexes, CHECKs or triggers.
A V7 history row alone never authorizes Court writes. Missing/modified metadata fails closed.

## Persistence and API

The existing optional location:{venueId,defaultCourtId} contract remains. Omitted location preserves mapping and original command digests; explicit null Venue clears both.
Lock order remains Sport -> ACTIVE actor/persisted grants -> Tournament/state -> Venue/Court. ACTIVE Venue and AVAILABLE Court must have the same Venue/Sport identity.
Existing effective ADMIN / MANAGE_TOURNAMENTS policy is unchanged.

Validate first, delete old mapping before changing/flushing the parent Venue tuple, insert validated mapping after flush, update the same metadata version and append the immutable command receipt.
The shared JPA transaction manager/datasource owns the operation. Location writes require an actual writable joined transaction. Insert must affect exactly one row.
Exact retries return the original receipt before reselecting/reassigning location. Legacy receipts without location stay readable.
Actual saved Court ID/name is read from the durable mapping; orphan/mismatched rows fail closed. No receipt JSON or Match field substitutes for persistence.

V6 capabilities still report defaultCourtSupported:false. Fully verified V7 reports true. UI retains real Venue/Sport-filtered Court reads, clears Court on scope changes, saves only IDs and reloads the saved selection on Edit.
Metadata selection never reserves Court time or certifies booking availability.

## Owner-controlled execution (future only)

No database execution is authorized by the source implementation task.
After owner approves this release for their own local sporthub_dev_hoang target, confirms existing V1-V6 integrity and takes the appropriate backup, use the existing private dev configuration from sporthub-api:

    .\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--spring.flyway.target=7"

This is normal Spring Boot startup, not a migration-only launcher. Existing configured development seeders may also run; review their settings and startup authorization first.
The shared guards must verify localhost/127.0.0.1, a sporthub_dev_* schema, expected history/checksums, strict MySQL session, FK/unique checks, privileges and absence of conflicting V7 objects before migrate.
For an existing exact V6 schema only one migration may execute. Existing owner demo/production schemas remain forbidden on this path.
Subsequent normal startup needs no target override once valid V7 is installed.

If DDL fails or the outcome is uncertain, STOP. MySQL DDL can partially commit. Do not retry/repair/drop/delete history automatically.
Any correction requires a separately reviewed forward migration; never edit applied V1-V7 SQL.

## Required real acceptance

Offline tests cover parser, real Flyway validation against in-memory history, synthetic metadata tampering, mocked guarded startup, transaction return boundaries, H2 mapping rollback and H2 competing metadata versions.
They do not prove MySQL DDL execution/index naming, privileges, JPA/Sport lock behavior, deadlocks, atomic JPA+JDBC rollback or browser acceptance.
After separately approved rollout, verify actual seven-version history/constraints and test Venue+Court create/edit/reopen, clear/change, invalid scopes/status, replay/conflict, concurrent writes and failed audit rollback. Assert unchanged Match/booking/Rank/roster/history data.
Tournament Lifecycle, registration, official brackets, results and Elo remain outside this milestone.
