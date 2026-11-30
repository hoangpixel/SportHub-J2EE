# Current-lineage V11 Match lifecycle and result candidate

SOURCE REVIEW ONLY. Not installation approval, runtime readiness, or an implemented Result Store.

SQL: V11__tournament_match_results.READY-FOR-REVIEW.sql
SHA256 (canonical UTF-8, LF, no BOM): 9650cc6acc06f60ad80a86f6f6069b2b77775b87160fff63552167eade3bfbf5
Requires the CURRENT exact V1-V10 lineage, including replacement Season/registration V8/V9. Historical rank-create-season V11 is unrelated. No runtime inventory, source pin, readiness token or production bean is extended by this candidate.

## Durable authority and identity

Existing matches remains the sole lifecycle/score/winner authority. Existing match_participants (MatchHistory) remains the sole player outcome/rating history. No Match/result shadow aggregate is introduced. Nine supporting tables hold (pre-install fair-play amendment; still execution-disabled):

| Table | Purpose |
| --- | --- |
| tournament_match_states | Original START scope plus ordered per-Match version/last command. Pristine state version1 has no command; each actual operation advances exactly1. |
| tournament_match_commands | Globally unique canonical UUIDv4, actor, operation, expected/resulting version, previous command, original START command/generation, immutable request/evidence digests and business facts. Unique expected and resulting Match versions arbitrate concurrent commands. |
| tournament_match_actual_players | Explicit RESULT selections, one user once per command across sides, original approved request/user reference and official entry ID. No whole-roster inference. Original generation, consent, enrollment and Rank remain in immutable V9 player/header evidence; no recapture. |
| tournament_match_participant_links | Exact selected player to existing generated MatchParticipant identity. Composite FK binds Match/User/entry; history ID consumed once. |
| tournament_match_qualifications | Immutable original qualifier resolution and standings proof digest, anchored to an actual group-completion RESULT command. |
| tournament_match_progressions | Append-only source RESULT to derived ASSIGN effects. PK owns one original destination slot; FK to V10 source topology; Winner/Loser/Qualification paths only. |
| tournament_fair_play_reports | One immutable final manager attestation per original START-owned Match, explicit totals for both sides, persisted actor/permission and server UTC audit identity. |
| tournament_fair_play_receipts | Exact immutable original attestation response and canonical receipt digest, required before RESULT consumes a report. |
| tournament_match_receipts | Immutable original accepted response, original command ID and canonical response digest. Stored only after state/history/effects readback. Visibility to HTTP occurs ONLY after owning commit. |

Three new candidate keys on existing tables support exact composite FKs. They do not rewrite prior SQL: original START scope, original fixture/Match scope, existing participant scope. No UPDATE/INSERT backfill or default evidence is performed. Existing progressed, scheduled, started, settled or unknown legacy Matches are NOT silently adopted; admission requires pristine CREATED START state and exact initial Entrant/unresolved slots, no history/provenance/results. Existing unsupported state requires a separately reviewed reconciliation policy.

## Versioned command protocol (new adapter required)

TOURNAMENT_MATCH_V2 has operations SCHEDULE, START, RESULT and internal ASSIGN. This is a proposed forward command contract, not a claim that the existing score-only TOURNAMENT_RESULT_V1 implements it. No current Java writer/DTO has been altered.

Canonical request encoding: UTF-8 JSON array, no whitespace/BOM, SHA256 rendered UPPERCASE. Strings use JSON escaping; scalar IDs/versions/numbers are canonical base10 STRINGS to avoid BIGINT loss. Null is JSON null; UUID lower-case RFC4122 version4. No floating point. Field order:

[protocol, operation, commandId, actorId, tournamentId, matchId, fixtureNumber, sportId, seasonId, startCommandId, generationFingerprint, expectedVersion, previousCommandId, parentResultCommandId, team1EntryId, team2EntryId, homeScore, awayScore, homeFairPlay, awayFairPlay, courtId, scheduledStartUtc, scheduledEndUtc, sortedTeam1UserIds, sortedTeam2UserIds]

Each side array is sorted by numeric User ID, unique, nonempty for RESULT and empty for other operations; duplicate/cross-side users reject before hashing. UTC timestamps are fixed6 fractional digits with Z. The authenticated actor, all identity/scope/side facts, prior command and original START facts are resolved/rechecked from persistence; clients cannot nominate these as authority. Client inputs are command UUID/expected version, requested schedule or actual selected User IDs/scores only. Fair-play values must come from a separately approved persisted fact source; never accept caller totals or synthesize zero. Missing source blocks group qualification/Store enablement.

Server occurred_at uses the existing owning coordinator's authoritative UTC instant, not client time. evidence_json is the versioned canonical proof document (original roster/receipt seals, selected Rank/enrollment identities and BEFORE counters, fair-play source facts/IDs, immutable group proof when DRAW, ordered standings/result inputs); evidence_fingerprint is SHA256 of its canonical JSON array encoding. JSON storage ordering is not canonical authority: writer retains/reconstructs the canonical document and verifies its digest. receipt_fingerprint similarly hashes the documented canonical original receipt, not MySQL's binary JSON serialization. These algorithms must have golden vectors before the Store is approved.

Exact command retry reauthenticates the current actor, compares every normalized business field and fingerprint, and verifies original immutable receipt, full ordered command/state chain, original START and settlement/effect evidence. It returns that ORIGINAL persisted receipt even when subsequent commands progressed the Match; it never reruns Elo or mutates the old response. Same UUID/different payload, new UUID/stale version, missing receipt, orphan prepared command or corrupt chain is conflict/UNKNOWN requiring reconciliation, never fabricated success. No automatic resend after uncertain commit. Global UUID uniqueness applies only within this command ledger; parent ASSIGN IDs are distinct server UUIDs tied to one RESULT.

## V10 guard replacement and two-phase flush

V10 SQL bytes stay unchanged. V11 first creates all supporting objects and tr_result_match_guard while V10 tr_start_match_guard still protects existing Matches. The LAST statement drops only tr_start_match_guard. All other V10 immutability/delete triggers stay installed. No session/client bypass flag exists. MySQL implicit DDL commits mean partial installation must STOP and remain unavailable; installed-object/trigger/order/checksum verification is a future rollout prerequisite.

The replacement guard preserves Match ID/Tournament/Round/match number/next links/created identity. SCHEDULE changes only existing court/schedule/status. START changes only scheduled -> in-progress plus authoritative original Season provenance. RESULT changes only in-progress -> completed score/winner/time/recorder/result sequence. ASSIGN changes only vacant CREATED/SCHEDULED original destination slots with derived persisted effects; it cannot overwrite a started/completed Match or existing entry. Opposite sides cannot become the same entry.

Actual JpaMatchSeasonCoordinator currently flushes Match status/time first and then writes Season provenance/result sequence natively. Accordingly the prepared immutable command permits the two narrowly specified phases, with no receipt/version advance between them. START's second phase fills only the matching Season/start version/policy. RESULT's second phase fills the original sequence and preserves all recorded facts. State advance requires COMPLETE final provenance (including result_sequence/rating timestamp); receipt requires that final state. Intermediate rows are not certified evidence and MUST NOT be committed by the future writer.

Existing MatchParticipant IDENTITY inserts may flush before the Match UPDATE. Participant insert protection therefore checks prepared selection/outcome, not a false assumption that Match is already COMPLETED in SQL. Final receipt verifies exact selected/history/link counts, identity/outcome and before+delta=after. SQL does not recalculate Elo or prove live Rank counter deltas; existing actual-player validator and Season replay must do so in the SAME owning transaction.

## DRAW, progression and qualification

Equal scores require original immutable GROUP/non-bronze fixture and genuinely null winner. Unequal scores require precisely the winning original side. Existing history enum DRAW and existing Elo DRAW formula are reused, no Elo/counter defaults are introduced. SQL stage proof is necessary but not sufficient: GroupMatchEvidence must reconstruct/verify original receipt/digest, direct sources, group memberships and Season identity. Knockout equal score commands reject.

Winner/Loser effects require actual completed source and original V10 source fixture; Loser requires a nonnull winner. Bronze uses the existing Loser topology. Qualification uses original qualifier and group membership when GROUP_PLACE, all relevant group Matches completed with prior original RESULT receipts (current command may still be finalizing). V10's forward-only source_round and one-source-consumer constraints remain intact. GROUP/ALGORITHM placement, tie breaks, unequal-group comparison and fair-play ordering MUST be recomputed with actual TournamentPlanner against complete persisted inputs; an arbitrary standings digest does not prove sporting correctness. Application verifies EVERY expected effect, no omitted destination or extra qualification. SQL validates each stored effect; it cannot prove the complete planner output.

## Owning transaction and remaining Store integration

One existing READ_COMMITTED JpaTransactionManager/EntityManagerFactory/DataSource transaction; Sport -> Season -> ascending User/Rank -> Tournament/Team -> Match/ledger/ascending destination locks, recheck authoritative immutable source and actor. No REQUIRES_NEW/afterCommit/new manager.

1. Authenticate ACTIVE actor with actual persisted scoped authority (existing SCHEDULE and MANAGE_MATCHES policies), verify installed schema before any mutation. Actor ID in a command never authenticates the HTTP principal. SQL verifies ACTIVE actor but cannot know the principal or effective grant revocation; application must lock/recheck actual grants and scope, without ADMIN shortcut.
2. Lock/reconcile original exact retry or admit pristine state; lock current state/version and exact command chain. Resolve verified original START/official materialization/rosters and original Season binding.
3. Insert immutable command and explicit RESULT selections before any history/Match flush; validate actual users, original consent/generation/enrollment/Rank and on-court min/max against the existing validator. No current Membership recapture.
4. Invoke existing Match owning coordinator/lifecycle, authoritative timestamp, unchanged Elo/history and result sequence. Support the two flush phases. Missing coordinator or provenance stays UNKNOWN.
5. AFTER source completion flush, compute standings and exact full progression; insert qualification proofs, derived ASSIGN commands and effects BEFORE target slot UPDATE; finalize target states/receipts. Flush existing histories, append exact participant links, validate live Rank counters and replay.
6. Finalize source state then immutable receipt; physical readback of full ledger/Match/history/effects/digests in the same persistence unit; owning commit; only then return. Transaction/callback/readback/commit failure never emits successful HTTP receipt. Unknown commit reconciles by original command, no automatic replay.

Concrete current-source blockers: completeLocked currently calls inline Winner advancement BEFORE source completion; it must be narrowly coordinated/deferred in a future approved Store integration. Current completion hooks are too late to bypass that inline target update, and no analogous prepared-command hook exists for START/scheduling. Current score-only V1 fingerprint omits actual selection and cannot authorize V2. Existing START readback checks initial physical empty Match state and needs a separate strict immutable-topology/current-lifecycle readback. No production Store, verifier/approval token or HTTP V2 adapter is implemented here.

MySQL CHECK cannot enforce transaction-end completeness, current HTTP authorization, deterministic planner completeness, canonical hashes, ranking formula or commit success. Prepared command evidence alone is NOT a durable accepted receipt. Direct SQL writers could commit incomplete staging; restricted application operation, strict installed verifier, one owning transaction and orphan-chain rejection are mandatory. This candidate is not sufficient to enable production writes. Real MySQL8 acceptance must test mutating-table trigger restrictions, FK compatibility, action ordering, CHECK/null semantics, DATETIME(6), DDL failure, concurrent slot/version arbitration, rollback, orphan/retry and uncertain commit. No such execution occurred.


## Owner-approved pre-install fair-play amendment (source only)

Previous V11 SHA256: cfdbf5f7c67870e89c26b1dacf76fd014d75eb433d77aec786f00cb69b48f350.
This source revision intentionally invalidates that old V11 identity; never repair/rebaseline an installed copy.
Repository evidence at review: runtime-migration-v11 report and RuntimeMigrationSelection explicitly reject target11 and expose only default V1-V7 or accepted-ten validation-only. No repository V11 rollout approval/installation contract exists. No database was inspected. If external execution of old bytes is later discovered, STOP: use a separately reviewed forward migration, not this revision on that schema.

Owner policy MANAGER_FINAL_TOTALS_V1: a genuine ACTIVE actor with persisted MANAGE_MATCHES and correct Match scope may attest the explicit final nonpositive totals for BOTH original official entries. Explicit attested zero is valid; omitted/null totals reject. No card weights, disciplinary subsystem or changes to Planner/Elo. GROUP and KO both still require these facts.

Report command UUIDv4 is also its immutable report/audit ID. It must differ from lifecycle/result commands; unique Match identity forbids a second final report under a new UUID. Reports bind exact V11 state scope, fixture, expected Match version, original START/generation, both official sides, actor and catalog permission identity. Report insertion requires the original completed START command/receipt, IN_PROGRESS Match, genuine Season/start provenance and matching actual official sides, with no settlement yet. FK to user/permission definitions does not FK live grants: revocation must remain possible. Current role/grant join is checked at insertion; HTTP principal and scoped authorization must still be derived/locked/rechecked by the future authenticated recorder. A SQL actor ID is not authentication.

Only the database BEFORE INSERT trigger assigns finalized_at via UTC_TIMESTAMP(6), and overwrites both hashes from scalar facts. Callers must NOT treat supplied actor/scope/hash/time as authority. Future recorder resolves actor/scope from server/authenticated context, explicitly supplies business inputs, inserts once and reads back assigned time/hashes before generating the original receipt. Digest/time DML placeholders, if required by strict SQL mode, are never trusted: trigger overwrites them. No automatic defaults exist for either total. All rows are insert-only: UPDATE/DELETE triggers reject.

Attestation digest protocol deliberately uses an ASCII pipe-delimited scalar encoding, separate from unchanged TOURNAMENT_MATCH_V2 JSON encoding. Every component is fixed alphabet ASCII with no pipe: canonical lowercase UUIDv4, decimal integer IDs/version/totals (no leading zeros/plus), uppercase hex generation, and fixed policy literal. SHA256 is uppercase. This does not hash MySQL JSON serialization.

Request preimage order:
FAIR_PLAY_ATTEST_V1|commandId|tournamentId|matchId|fixtureNumber|sportId|seasonId|startCommandId|generationFingerprint|expectedMatchVersion|team1EntryId|team2EntryId|homeFairPlay|awayFairPlay|actorUserId|attestingPermissionId|MANAGER_FINAL_TOTALS_V1

Audit preimage:
FAIR_PLAY_AUDIT_V1|commandId|requestFingerprint|finalizedAt

UTC finalizedAt is YYYY-MM-DDTHH:mm:ss.ffffffZ, assigned by the server trigger; digest is a provenance seal, not proof of external sporting truth or HTTP identity. The attestation row itself is the immutable audit record; no separate event subsystem is needed.

Receipt preimage:
FAIR_PLAY_RECEIPT_V1|commandId|matchId|tournamentId|requestFingerprint|auditFingerprint|finalizedAt|1

receipt_json must be an OBJECT with exactly eight STRING fields: protocol=FAIR_PLAY_ATTEST_V1, commandId, matchId, tournamentId, fingerprint, auditFingerprint, finalizedAt, version=1. Receipt trigger checks all fields and the scalar receipt digest against the exact report. No success response until report+receipt owning commit. A report without its receipt is incomplete evidence, cannot be consumed by RESULT, and must not be represented as successful. Partial prepared state is a reconciliation conflict, not a fabricated receipt.

The new nullable tournament_match_commands.fair_play_command_id is REQUIRED for RESULT only and NULL for SCHEDULE/START/ASSIGN. Composite FK binds report ID, Match, expected version, both official entry IDs and both totals; insert trigger additionally checks complete Tournament/Sport/Season/START/fixture/generation scope and original attestation receipt. Existing RESULT request fingerprint ordering is unchanged; evidence_json must include the immutable report ID plus assigned request/audit/receipt seals so its evidence_fingerprint binds the exact source. Old Match lifecycle, GROUP DRAW/KO tie and progression guards remain. No zero or NOT_APPLICABLE bypass for KO.

Future recorder sequence: authenticate/lock current actor+MANAGE_MATCHES and scope; use the SAME existing Sport/Season/User/Rank/Tournament/Match owner; validate final explicit inputs and exact UUID retry; insert report, flush/read assigned values, persist+readback receipt, owning commit, then return. It does not advance Match state, settle Elo or write an outcome. Exact retry compares normalized original payload/scope/policy and authenticated original receipt, never reinserts; new UUID/same Match or changed payload conflicts. Unknown commit outcome reconciles UUID; no auto-retry. Corrections of final attestation are unsupported, requiring separate owner policy.

Future FairPlaySource must verify immutable report AND receipt/digests, original official sides/Match scope/START, policy, expected version and historical authorization evidence under the same real persistence unit/owner. No shape-only JSON authority. Future Result Store must persist fair_play_command_id and include report evidence in the existing evidence document; its current insert does not do so and remains unavailable. No recorder, adapter, API, rollout or runtime capability is added by this schema revision.

Amended V11 inventory: 9 tables, 31 foreign keys, 17 CHECK constraints, 31 new BEFORE triggers (17 single-statement immutability triggers), existing 3 additive keys. Original V10 match guard is still dropped LAST after all replacement protection is created. V1-V10 bytes, default V1-V7 source selection, accepted-ten validation-only and target11 rejection remain unchanged.
