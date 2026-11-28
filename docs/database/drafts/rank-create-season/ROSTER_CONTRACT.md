# Tournament roster V1 contract — 2026-11-28

Status: seven business rules APPROVED by owner; schema proposal READY-FOR-REVIEW only.
NOT approval to deploy V10, provision grants, enable Season runtime or execute a writer.
Production membership, invitation/acceptance, registration, approval and withdrawal writers DO NOT
EXIST YET. This document specifies dependencies, not implemented functionality.

## Existing source and missing authority

- `Team.java:26-44`: owner, sport and status; ownership is not player membership.
- `TournamentTeam.java:12-43`: entry ID, tournament/team identity, unique tournament/team,
  PENDING default and registration time. No trusted roster-completion marker exists.
- `Tournament.java:53-96`: LocalDate registration boundaries, player/rating limits and
  ALL_MEMBERS field. Their complete registration semantics have no production writer.
- `MatchLifecycleService.java:117-120,152-174`: actual players must belong to the entry's roster,
  have unique identities and valid counts; no cross-side player; teams must be APPROVED in the
  same tournament. These are actual-player/result checks, not a registration source of truth.
- `JdbcTournamentRosterGateway.java:13-17`: reads user IDs by tournament_team_id and fails on
  query errors. That ID is the tournament-team ENTRY ID, never teams.id.
- `RankService.java:51-70`: legacy getOrCreate/lockOrCreate helpers exist, but no production
  tournament registration caller exists. They are forbidden in the proposed submission path.
- V1 defines teams/tournament_teams/users/user_sport_ranks with signed BIGINT IDs. V2-V9 do not
  provide either membership table. DBML lines 598-611 and 693-711 describe membership/snapshots,
  including capture at registration, but DBML is not deployed schema; its INT IDs are not reused.

## Owner-approved rules (APPROVED)

1. Authenticated Team owner submits. Every listed player must have ACTIVE team membership
   established through legitimate invitation and acceptance. Owner is not implicitly a player.
   Organizer approval requires correctly scoped persisted permissions; ADMIN alone is not proof.
2. V1 covers RANKED tournaments only. Every player already has Rank for the tournament sport.
   Missing Rank is rejected, never created; no placeholder zero rating. Unranked is out of scope.
3. Submission atomically captures membership, signed live Elo and its consistent tier. Successful
   commit freezes the roster. Approval never refreshes it; an exact retry never recaptures it.
4. No post-submission additions, removals or substitutions in V1. Revision is a separate workflow.
5. One user per tournament across all entries, including withdrawn/disqualified entries. No
   transfer or re-registration under another entry; reservations and snapshots are retained.
6. Only APPROVED entries participate in Matches. Actual players are a subset of the frozen
   snapshot, retaining existing count, uniqueness and cross-team checks. Snapshot Elo is historical
   eligibility evidence; Match Elo still uses current actual-player ratings.
7. Withdrawal/disqualification preserves snapshots, audits and completed Matches. No automatic
   delete, Elo reversal or WALKOVER. Ordinary withdrawal/DQ with an IN_PROGRESS Match is blocked;
   its resolution requires a separately approved policy.

## Submission, freeze and command lifecycle

Proposed internal capture states are CAPTURING -> FROZEN. These are technical draft states,
not newly approved tournament registration statuses. The existing PENDING -> APPROVED workflow
must be implemented separately. Withdrawal/DQ status tokens, authorization and audit schema remain
to be reviewed; no new deployed status enumeration is asserted here.

Submission in ONE owning transaction: authenticate owner; lock/revalidate scope; validate all
members and ranks; create PENDING entry; insert CAPTURING header with expected count and server
actor/time; insert all snapshot rows; transition header to FROZEN with exact count; flush; commit.
Receipt is returned only after commit. One UTC microsecond capture instant is used for header,
rows and freeze marker. No caller-supplied rating, tier, actor or membership acceptance is trusted.

Header absence means legacy/untrusted. CAPTURING means incomplete, never Match-eligible, even
when its row count happens to match. FROZEN plus exact count is structurally complete. A failed
submission must roll back the entry, header and all rows. If CAPTURING is ever found committed,
fail closed and investigate; do not auto-complete, delete or repair it. Legacy APPROVED entries
are not silently certified. No owner/Match-derived backfill is authorized.

Exact retry compares persisted owner, tournament/team identity and canonical member ID set to
the original frozen submission; it returns the existing capture without reading current ratings
for replacement. Different payload is a conflict. Never rerun current-member/rating eligibility
to rewrite historical snapshots. Current actor authorization must still be verified.
Approval requires FROZEN/exact count and scoped persisted organizer grants. It does not rewrite
captured data. Withdrawal/DQ changes entry eligibility only after its Match-state barrier check;
it never releases the unique tournament/user reservation or changes completed results.

## Draft schema and limits of its guarantees

`V10__tournament_roster_snapshot.READY-FOR-REVIEW.sql` proposes:

- `team_members`: mutable membership state with inviter, invitation time, accepting user and
  acceptance time. ACTIVE requires non-null acceptance by that same user, no earlier than invite.
  No default ACTIVE status or automatic owner membership. Role/status vocabulary beyond ACTIVE,
  invite authority and lifecycle transitions are OPEN. These fields can record evidence but cannot
  authenticate consent; a real invitation/acceptance writer and audit trail are indispensable.
- `tournament_roster_submissions`: one header per entry, owner actor, capture time, expected count,
  technical state and freeze time. Composite FK binds entry/tournament/team. Insert starts
  CAPTURING; only one identity-preserving transition to FROZEN is allowed after an exact row count.
- `tournament_team_members`: immutable rows with entry/tournament/team/user identity, source
  membership ID, signed INT rating and tier, and capture timestamp. Composite FKs bind rows to
  the header and membership identity. Unique entry/user and tournament/user enforce no duplicates
  and permanent no-transfer semantics. Snapshot tier CHECK follows existing EloPolicy boundaries.

The member INSERT trigger locks the header, requires CAPTURING and the same capture time, and
checks ACTIVE accepted membership plus an existing same-sport Rank with matching rating/tier.
The header INSERT trigger checks owner/ranked/sport identity. These are defense-in-depth checks,
not substitutes for authentication, approved eligibility rules, writer locks or persisted grants.
No membership state is inferred from current Team ownership or Match participants.

Header and snapshot DELETE are rejected; snapshot UPDATE is rejected; frozen header cannot be
modified. No late INSERT after freeze. RESTRICT FKs protect referenced identities. Future runtime
accounts must additionally lack DELETE on these tables and lack DDL/TRIGGER/TRUNCATE privileges;
FKs/triggers do not make an unrestricted migration/root account a safe application account.
No claim is made that all membership history or approval/withdrawal audit storage exists in V10.

Current gateway returns any snapshot rows without checking the header. A separately reviewed
gateway/writer patch must require FROZEN/count-valid/APPROVED entry before exposing eligible
players. The old query shape and entry-ID parameter remain compatible, but deploying tables alone
does NOT finish integration. Existing runtime startup checks only test roster column presence.

## Transaction, locking and audit requirements

Reuse the existing clean READ_COMMITTED runner and single JPA unit/manager. Sport -> requested/live
Season (deterministic ID order) -> User/Rank ascending userId -> Tournament/Team/entry/membership
and header in a single documented deterministic order. Do not lock a membership/header before
Sport and then acquire Sport. Re-read all preliminary routing, owner, membership, Rank and entry
state after locks. Any membership/approval/withdrawal writer must honor the same Sport barrier.
Header lock serializes row INSERT versus freeze; it does not replace the Sport barrier or Rank locks.
No nested independent transaction, no new Rank, enrollment repair or Season mutation is permitted.

All production submission/approval/withdrawal/DQ commands require immutable audit evidence with
server actor, operation, scope, old/new state, UTC time, reason where applicable and accepted command
identity. Membership invitation/acceptance/revocation also needs attributable history. Audit storage
and exact permission assignments require a separate patch/approval; header actor/time alone is not
a complete lifecycle audit. Failure anywhere rolls back the complete command, including its audit.

## OPEN / REQUIRES OWNER APPROVAL

- Exact ALL_MEMBERS eligibility and alternative rules: no invented rating-range aggregation.
- Inclusive/exclusive registration dates, timezone and interpretation of nullable LocalDate bounds.
- Organizer permission codes, tournament assignment scope, revocation and provisioning.
- Invitation/acceptance endpoints, authority, token/proof handling, role/status transitions and audit
  retention. A matching accepting-user column alone is not proof of an authenticated acceptance.
- Unranked registration, exceptional substitutions and IN_PROGRESS resolution.

These prevent a deployable registration writer. V10 is deliberately NON-DEPLOYABLE pending review
of the proposed technical states, trigger/privilege design and missing business/audit dependencies.

## Future verification and rollout gates (NOT RUN)

| Case | Required proof |
|---|---|
| Membership authority | Real authenticated invite/accept flow; outsider/owner-without-membership denied; missing or forged consent rejected |
| Submission | Existing correct-sport Ranks only; signed negative/zero/positive snapshots and exact tiers; missing Rank rejected without side effects |
| Completeness | Legacy/no header, partial CAPTURING and wrong count rejected; valid complete FROZEN accepted |
| Retry | Same identity/set returns original rows after live Elo/membership changes; different set conflicts |
| Immutability | UPDATE/DELETE/late INSERT rejected by actual MySQL; verify restricted runtime grants separately from root |
| Approval/Match | Scoped persisted grant; snapshot not refreshed; actual subset/count/cross-team checks; legacy APPROVED entry rejected |
| Withdrawal/DQ | No snapshots/Elo/history deletion; IN_PROGRESS blocks; tournament/user reservation retained |
| Concurrency | Independent transactions: same user/two teams, membership revoke versus capture, freeze versus insert, Match start versus withdrawal, activation/reset versus capture |
| Rollback | Inject failure after real flush; fresh connection sees no partial entry/header/snapshot/audit |
| Migration | Actual Flyway parser and MySQL V1-V10 history/constraints/trigger/UTC acceptance, no byte rewriting |

First review this contract and draft. Then approve missing decisions and narrowly scoped membership,
registration/audit and frozen-roster reader integration. Only subsequently approve updated migration
guard/inventory/raw hash pins, offline tests and an isolated ephemeral MySQL acceptance run.
V1-V9 pins remain unchanged, V5-V10 stay docs-only, runtime stays disabled. No local/manual DB,
backfill, schema promotion, seeders, automatic retry/repair or production activation is authorized.
On partial MySQL DDL failure: STOP, preserve schema/history/evidence; implicit commits are not
rollback guarantees. Recovery requires a separate reviewed plan, never automatic clean/repair.
