# V12 — Season-bound UNRANKED Match protocol

Candidate only: `V12__unranked_match_workflow.READY-FOR-REVIEW.sql`.
SHA256 (UTF-8, LF, no BOM): `dbec84379c95e16639522e35dd4f6529e74a795d404c9440d0ecbd604f8a91da`.

## Execution boundary

This source is outside `db/migration`. `DB_AUTO_MIGRATE_V11=true` still discovers exactly V1–V11. No V12 migration selection or available writer bean is added. Do not copy this file into runtime or run it on the owner database without separate rollout/acceptance approval. Existing V11 verification remains strict V11; it does not accept a V12 history. A future V12 startup mode must verify the full forward schema instead of feeding twelve rows or replacement bodies to an old verifier.

MySQL DDL is not transactionally rollbackable as a unit. Eight trigger replacements and the CHECK replacement require isolated acceptance, controlled execution, full post-install verification and explicit recovery planning for partial DDL failure. Never automatically retry, repair or baseline.

## Storage and mode

No parallel Match table or new rating history is introduced. The existing `matches.rank_season_id` FK identifies the real bound Season in both modes. Its historical name does not grant ranked eligibility. Typed `policy_id`, server Tournament mode and original frozen-player mode must agree. The new tournament guard makes that mode immutable after a Tournament START header exists.

| Fact | RANKED | UNRANKED |
|---|---|---|
| Season binding, activation audit/version | Required | Required |
| START receipt/generation, official sides, frozen roster | Required | Required |
| Actual player IDs | Explicit, checked against frozen players | Explicit, checked against frozen players |
| Frozen Rank/enrollment/rating/tier | Required by existing ranked checks | All NULL |
| Match policy | RANK_SEASON_MATCH_V1 | UNRANKED_SEASON_MATCH_V1 |
| rating_processed_at | Genuine settlement timestamp | NULL |
| ranked Season result_sequence | Existing positive sequence | NULL; ordered command versions carry sporting result history |
| MatchParticipant/rating links | Existing exact ranked history | Forbidden; selected-player ledger + RESULT scores/outcome + immutable receipt are sporting history |
| GROUP DRAW | Existing policy/history | Equal scores, original immutable GROUP proof, null winner; no rating changes |

The old `ck_match_season_result`, FK and ranked sequence uniqueness are retained. The replacement provenance CHECK adds only the typed unranked alternative; ranked requirements are retained. No existing row is rewritten or adopted.

## Forward objects

Replace `ck_match_season_provenance` on matches, retaining its name.

Replace exactly these eight V11 triggers (one definition each):

- tr_result_actual_insert
- tr_result_qualification_insert
- tr_result_effect_insert
- tr_result_match_guard
- tr_result_state_update
- tr_result_receipt_insert
- tr_result_participant_insert
- tr_fair_play_report_insert

Add `tr_unranked_mode_guard` BEFORE UPDATE on tournaments, FOLLOWS `tr_start_tournament_status` (order 3). Recreated triggers each remain the sole trigger in their table/timing/event group (order 1). All other trigger definitions and orders remain unchanged. No receipt/audit immutability trigger is removed.

## Owning transaction and server authority

One existing JpaSportTransactionRunner / JpaTransactionManager / EntityManager unit owns the command, lifecycle mutation, flush/readback and receipt. Sport → Season → ascending User/Rank → Tournament/Team/Match order is retained. UNRANKED locks active Users without acquiring/creating Ranks or enrollments. Coordinator verifies bound Season activation and both original frozen rosters. Persisted actor permission is checked by the existing Match service before preparation and again before returning. SQL cannot authenticate an HTTP principal; callers must use that service, never direct client actor/scope metadata.

SCHEDULE retains pristine fixture admission, Court/date checks and versioned command intent. START requires real SCHEDULE/receipt, validates Court evidence again, performs the existing lifecycle flush and then typed Season provenance write. CREATED cannot jump to IN_PROGRESS. RESULT prepares immutable command and actual-player selections before guarded completion; no unranked Elo/history callback runs. Qualification and Winner/Loser/bronze effects retain vacant destination ownership and same-generation paired ASSIGN receipts.

Fair-play remains explicit final totals for both sides, nonpositive including intentional zero, authenticated persisted MANAGE_MATCHES, server timestamps and canonical report/receipt seals. Only its START-policy eligibility changes. No disciplinary weights or defaults are added.

Exact retries authenticate the original actor, command/payload/scope and immutable receipt under the same owner; they never settle twice. Unranked readback rechecks original official receipt, request/entry/user selections and empty rating-history inventory. Errors and uncertain commit outcomes propagate without automatic POST replay.

## Readiness and remaining boundaries

`TournamentUnrankedSchemaVerifier` authenticates the exact eleven sources plus candidate hash, twelve successful ordered Flyway rows/checksums, complete combined V8–V12 model, replacements/ordering, all trigger names/definers, global table/view inventory, server/schema/UTC and unchanged V1–V7 Membership/Tournament/default-Court guards. Expectations are updated from authenticated forward DDL; metadata is not fabricated to impersonate the old guards. Its pure metadata seam cannot mint Ready.

The final Ready token has a private constructor. Factory/recheck use the existing V11 physical-connection, transaction-resource, shared EMF/DataSource/manager identity verification. Explicit future schema approval is separate from writer activation. No configuration class registers it in normal startup.

Court/Booking `validateAndLock` still rejects with COURT_BOOKING_ARBITRATION_NOT_VERIFIED. Calendar/timezone/release policy and shared occupancy-writer arbitration remain teammate/owner work. No fake booking or overlap-only concurrency claim.

Ranked Season replay remains unchanged and fails closed on an unranked bound Match; no Season closure/finalization readiness is claimed. A future lifecycle-evidence extension must independently reconcile the unranked immutable command/receipt ledger and keep those results out of ranked Elo replay. This milestone does not enable Season finalization/reset, scheduling UI or live Match writers.

Offline parser/model and mocked persistence tests are evidence about source contracts, not MySQL trigger execution, row locks, physical rollback or runtime acceptance.
