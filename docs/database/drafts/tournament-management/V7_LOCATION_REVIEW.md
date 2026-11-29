# V7 default Court — REVIEW CANDIDATE, NOT DEPLOYABLE

## Current supported path

V1 already has tournaments.venue_id → venues.id. Tournament management now accepts optional location:{venueId,defaultCourtId}. Omitted location preserves an existing Venue on update and keeps original legacy command fingerprints; explicit {venueId:null,defaultCourtId:null} clears the optional Venue. IDs are validated against persisted data after current actor authorization, inside the existing transaction. Venue must be ACTIVE; any Court must be AVAILABLE and match both Venue and Sport. This chooses metadata only; no Venue operation/reservation privilege is granted.

V1–V6 have NO durable Tournament default Court relationship. The new authenticated GET /api/admin/tournaments/location-capabilities correctly reports venueSupported:true, defaultCourtSupported:false. Court options are real reads, but selecting one blocks Save with an explicit V7 message; direct API Court submissions fail503 after relationship validation. No court assignment is fabricated or stored in receipt_json/Match as a workaround.

Existing minimum/maximum player columns, DTO values and policy are retained. Only their form fields were replaced; Edit sends the original values back. New Tournament defaults remain nullable as before. Actual status remains UPCOMING; this task does not implement DRAFT/activation.

## Candidate

Review copy: V7__tournament_default_courts.READY-FOR-REVIEW.sql.
Packaged review-only copy: sporthub-api/src/main/resources/db/review/tournament-management/V7__tournament_default_courts.sql.
SHA256 (UTF-8 LF): d85cb6231409a4f006202d34aa7410c145e7c6c3c4c3ddb9b59206ca503f7fe6.

Three additive statements:

1. Add unique (id,venue_id,sport_id) to tournaments.
2. Add unique (id,venue_id,sport_id) to courts.
3. Add tournament_default_courts(tournament_id PK,venue_id,sport_id,court_id), all signed BIGINT NOT NULL, with composite RESTRICT FKs to those parent identities.

Existing rows are untouched; no backfill, removed columns, changes to V1–V6, registration, roster, Rank or Match tables. Unique parent IDs already make each tuple unique. Composite FKs ensure future Venue/Sport moves cannot invalidate a stored default Court after the initial service check. Court/Venue module maintainers must review the new RESTRICT behavior before deployment. A default Court never constrains every Match to use it; actual Match.court_id remains separately scheduled.

RuntimeMigrationManifest exposes a review-only source accessor/pin; active load()/history/source inventory remain exactly V1–V6. TournamentLocationCandidate contains a parked V7-specific metadata verifier for source/history/columns/keys/composite FKs. It is not called to enable production writes. No flag, object existence or manually inserted history can activate this path. The current V6 verifier and current capabilities remain enforced.

## Required next implementation / approval

Do not copy/run V7 alone: current startup rejects a seventh applied migration. First review a separate coordinated runtime7 upgrade patch: exact source/history/checksum selection, protected-target consent and Membership/Tournament verification must recognize7 only through the approved path. Candidate verification must be preceded by full V1–V7 history/target/privilege verification; the parked V7-scoped verifier is not a complete standalone deployment guard.

Then implement default Court persistence/reads in the same metadata writer/transaction and original command receipt. Lock Sport→actor/grants→Tournament/state→Venue/Court. Validate first; for a Venue change delete/replace the old default mapping before flushing a changed Tournament parent tuple, then insert the new mapping, increment the same metadata version, write the immutable command receipt and commit. Clearing a mapping deletes only current metadata, retaining old selections in the existing audit receipts. Exact retries must never recapture/reassign a different Court. Only after all verification can capabilities return true.

Future isolated acceptance: FK mismatch/move restrictions, inactive locations, current Venue/Court status, uniqueness, metadata/audit rollback, command replay/conflict, legacy receipt compatibility, no booking/reservation side effects. Real MySQL dialect/privilege/locking tests remain required; parser/synthetic metadata tests are not execution proof.

## Rollout / rollback considerations

Owner must approve the exact isolated target and source release before execution. Parent indexes require DDL locks/index creation; review existing names, signed key types, collision state and maintenance impact first. MySQL DDL can partially commit. On failure preserve evidence and STOP: no automatic retry, clean, repair, baseline, drops or history deletion. Do not edit applied SQL. Any correction or rollback after deployment must be a separately reviewed forward migration and compatible application release; never remove mappings/audits or revert history to6 to conceal failure.

Current task performed no MySQL connection, migration, seeding, runtime activation or browser acceptance. Venue CRUD is source-supported now; durable default Court remains NO-GO pending this next reviewed rollout/writer patch.
