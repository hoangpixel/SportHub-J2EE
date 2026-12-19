# Result storage boundary - next version after current V10

This is a blocked forward-schema contract, NOT executable SQL, a migration approval or a production Store implementation. Runtime inventory currently pins exactly V1-V10; historical V11 belongs to a different lineage. No V11 SQL is published by this milestone.

## Confirmed incompatibility requiring owner review

V10 tr_start_match_guard, lines265-267, raises SIGNAL for a frozen START Match when scores/participants/actual times change, status becomes IN_PROGRESS/COMPLETED or winner/result/rating fields become populated. An additional trigger/table cannot cancel that SIGNAL. V10 also freezes initial entrants and slot references, which must stay immutable.

Therefore a purely additive schema cannot enable result writes. A future forward migration must REPLACE that existing guard with a reviewed result-aware guard (while preserving identity/topology protections), not disable it or alter the applied V10 file. Owner authorization here permits safe source work but does not settle the missing lifecycle/draw/actual-player protocol. Generating executable replacement-trigger SQL now would invent that protocol. The related writer/DDL portion stops at this exact boundary; no competing result Match table or fake durable receipt is introduced.

## Minimum future storage requirements

1. One immutable result command/receipt identity, globally unique canonical UUID, actor, actual Match/Tournament IDs, original START command and generation digest, expected/new Match result version and canonical request fingerprint. Same identity/payload returns original committed receipt; conflict or absent/corrupt persisted result rejects. No in-memory receipt counts as persistence.
2. Actual scores/status/winner remain on existing matches. No parallel Match/result authority. Persist a version/concurrency identity and exactly-once linkage to existing MatchHistory/Rank settlement in the same owning transaction.
3. Persist append-only assignment/effect evidence for existing V10 destination slots, referencing the immutable source and START generation. Same-Tournament FKs, unique destination, no overwritten completed Match or duplicate assignment. Initial START receipt and source topology never change.
4. Fair-play evidence needs an approved source and mutation/audit policy. Planner requires these facts for tie breaks; no new default zero or client authority is assumed.
5. A result-aware trigger must admit only a complete authorized transition, retain Match identity/round/next-link immutability, and verify actual participant/progression scope. Runtime grants must not allow forged receipts to bypass business authorization. Exact trigger bodies/order and physical rollback remain subject to schema review/MySQL acceptance.

## Actual lifecycle dependencies

- MatchLifecycleService.matchTransaction currently REJECTS an ambient transaction. A Store owning a new transaction cannot simply call complete() nested. Do not use REQUIRES_NEW, afterCommit or a second EMF/manager. A separately reviewed shared owning coordinator/inner operation is required.
- completeLocked requires IN_PROGRESS and non-draw scores, verifies actual-player lists against trusted rosters, writes MatchHistory and settles Rank. A frozen roster does NOT establish which players actually participated. The score-only API deliberately does not accept actor/team/rating/roster facts as authority; an approved actual-player evidence path is still missing for its future adapter.
- Group standings draws are implemented purely; their MatchHistory/Elo settlement policy is not approved. No synthetic winner, split delta, counter change or double settlement is allowed.
- TournamentStartWriter.readback currently verifies INITIAL physical Match participants/empty results. Future readback must separately verify immutable START topology and legitimate mutable Match state/command chain; it must not weaken the original receipt/digest to tolerate arbitrary drift.
- START TOURNAMENT does not START MATCH. The forward guard must coordinate actual Match START as well as COMPLETE before these fixtures can become recordable.

## Intended single-transaction sequence (future, not executable)

Verify exact installed schema and shared persistence unit; lock Sport -> Season -> ascending User/Rank -> Tournament/Teams -> Match/result/slots in deterministic order; recheck ACTIVE persisted MANAGE_MATCHES and existing scope; verify original START/official entries/frozen rosters and actual participant evidence; authenticate exact retry or expected version; compute standings/progression from committed prior results plus proposed score; invoke existing settlement exactly once inside the same owning boundary; assign only vacant matching sources, append effects/command/receipt; flush and physically read back; commit; then return original receipt. Failure/unknown commit must reconcile the original command without automatic resend.

No SQL, guard replacement, grants, flags, Match lifecycle, Elo, permissions or history contract was changed. These are explicit remaining owner decisions and acceptance gates, not an approved schema proposal.
