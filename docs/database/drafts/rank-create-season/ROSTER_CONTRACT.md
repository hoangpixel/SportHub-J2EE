# Tournament roster V1 contract — 2026-11-28

Status: seven business rules and J7I.3.1 decisions A-G APPROVED by owner on 2026-11-28.
V10/V11 remain separate READY-FOR-REVIEW / NON-DEPLOYABLE proposals, not approved migrations.
NOT approval to deploy, provision grants, enable Season runtime or execute a writer.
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
  No default ACTIVE status or automatic owner membership. V11 proposes generation/version and the
  approved status transitions below. These fields can record evidence but cannot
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
accounts must additionally lack DELETE on these tables and inappropriate DROP, ALTER or TRIGGER privileges;
MySQL TRUNCATE TABLE requires DROP privilege and does not invoke DELETE triggers;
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

## J7I.3.1 approved decisions A-G

A. ALL_MEMBERS only: every submitted player, including substitutes, satisfies inclusive min/max
rating bounds. A null rating bound means unrestricted on that side. Reject unsupported modes and
inconsistent min > max configuration. Do not change live Match Elo or use team averages.

B. Registration dates are UTC and inclusive: [registrationStart 00:00Z, registrationEnd + 1 day
00:00Z). Reject missing/reversed dates and invalid date arithmetic. Never use JVM default timezone.
Capture time comes from one server UTC microsecond Instant after canonical locks.

C. Invitations are authenticated in-app commands addressed to an existing user ID. Owner invites
or cancels INVITED; only the invitee accepts/declines; ACTIVE member may leave; owner may remove.
Owner is not implicitly ACTIVE. No automatic invitation expiry. Approved statuses are INVITED,
ACTIVE, DECLINED, CANCELLED, LEFT, REMOVED. Re-invite after DECLINED/CANCELLED/LEFT/REMOVED creates
a new invitation generation on the SAME membership identity; never delete/recreate that identity.
Consent must be established by the actual authenticated invitee writer, not merely metadata.
Membership leave/remove never changes existing frozen tournament eligibility or snapshots.

D. Submission requires authenticated Team owner AND current persisted REGISTER_TOURNAMENT.
Organizer approval/management requires persisted MANAGE_TOURNAMENTS AND tournament.created_by
equal to actor. Both user status and grants must be checked from authoritative persisted rows,
not ADMIN/JWT expansion. This follows the existing persisted-query pattern, not a global Auth change.
Provisioning is separate; no automatic grants. Owner withdrawal versus organizer management must
have explicit endpoint/command checks; do not infer a cross-tournament management entitlement.

E. Use TWO typed append-only audit streams: team_membership_audits and
tournament_registration_audits. Record server actor/scope, event, command identity/payload digest,
expected/result version, before/after state, generation where relevant, UTC time and reason where
applicable. Audit/state mutation must commit or roll back together. Header time alone is not audit.
No secrets, raw tokens or passwords. V11 proposes storage only, no working audit writer.

F. From the first submission header, including abnormal CAPTURING, Team and Tournament sport
identity cannot change. V11 proposes a mandatory header sport_id with RESTRICT composite FKs
to teams(id,sport_id) and tournaments(id,sport_id), using new alternate keys. Either parent changing
sport would invalidate an existing header; shared sport must be supplied on insert. Existing V10
header identity cannot change/delete and its row freeze trigger is retained. Writers must also
reject sport changes under canonical locking; any permitted pre-submission sport change must lock
old/new Sport IDs in deterministic order and revalidate scope. No silent snapshot reinterpretation.
The prior MEDIUM is a proposed structural remedy, NOT resolved until writer and MySQL acceptance
prove protection, including concurrent header insertion versus sport change and CAPTURING cases.

G. Legacy entry without trusted FROZEN/count-valid capture is quarantined from roster-dependent
operations. Preserve historical Matches; no owner/participant-based backfill or repair. Legacy
conversion and unresolved IN_PROGRESS cases require separate approval. Existing Team ownership
alone never creates membership or Rank. Gateway enforcement is still missing production code.

## Membership transitions, generations and retries

| Command | Required actor/state | State/version effect |
|---|---|---|
| Invite first time | Team owner; no identity yet | INVITED, generation 1, version 1; acceptance NULL |
| Re-invite | Team owner; DECLINED/CANCELLED/LEFT/REMOVED | INVITED; generation + 1, version + 1; new inviter/time, acceptance cleared |
| Accept | Exact invitee; INVITED; current expected generation/version | ACTIVE; same generation; version + 1; server accepting actor/time |
| Decline / Cancel | Invitee / owner respectively; INVITED | DECLINED / CANCELLED; same generation; version + 1; no acceptance |
| Leave / Remove | Member / owner respectively; ACTIVE | LEFT / REMOVED; same generation; version + 1; retain acceptance metadata |

Generation and version are positive signed BIGINTs; refuse overflow, never wrap/reuse generations.
Each real mutation advances version exactly once. Generation advances only for re-invitation.
No same-state write for a retry. All stale or changed commands fail closed unless they match the
original immutable accepted command receipt exactly; a stale ACCEPT must never activate a new invite.

Expected behavior (protocol design remains subject to writer/API review):

- Duplicate invite with same accepted command identity/payload returns original receipt, no new
  generation. A new command while INVITED/ACTIVE is a conflict, not an implicit refresh.
- Re-invite uses a NEW command identity and current terminal generation/version. Old accepting-user
  metadata is kept in audit, cleared only on the mutable membership row for the new generation.
- Duplicate accept/decline with exact original actor/generation/version/command returns original
  receipt without mutation; a different command cannot be accepted merely because status matches.
- Leave/remove follows the same exact-receipt retry rule; changed/stale requests do not append
  another audit or mutate frozen roster. All retries recheck present actor authorization.
- Tournament submission retry returns original frozen roster/rating, never current Rank recapture;
  changed member set/scope conflicts. Approval/withdrawal/DQ retries likewise bind original receipt.

V11 proposes case-sensitive ASCII command_id and an uppercase 64-hex command_fingerprint per audit
stream plus per-identity new_version uniqueness. These are STORAGE CANDIDATES, not finalized REST
headers, UUID format, canonical payload serialization, response status or retention policy. Before
writing APIs, specify payload normalization, retry identity scope/retention, expected-version types,
reason requirements/limits and team_role vocabulary. No new fingerprint algorithm is approved here.

## V11 extension and remaining implementation gates

V11 is the next available local draft; V1-V10 SQL bytes remain unchanged. It requires the V10
membership/header/snapshot tables to be EMPTY and not in use. Its explicit precondition rejects a
populated V10 instead of manufacturing generations/sport identity/history. Legacy tournament_teams
may exist and retain NULL registration_version; a future writer explicitly starts version 1 only
for an approved new registration, never blanket-certifies legacy entries. Separate conversion is
required for existing entries. No default version is assigned to their historical registrations.

V11 adds membership generation/version, a captured membership_generation on each new snapshot,
nullable legacy registration_version and two typed immutable audit tables. Snapshot generation is
historical, not a FK to the changing current generation; membership identity remains FK-protected.
The additional INSERT check requires the current accepted generation. Audit uniqueness prevents
duplicate command receipts/version events, but SQL alone does not prove mutation/audit atomicity,
authentication, every state transition or consent. Missing writers remain a runtime blocker.

Future writes use the approved READ_COMMITTED Sport barrier and ascending User/Rank lock order.
V10 freeze/header locks, exact member-set validation, count checks and V11 transition guards require
actual concurrency acceptance. No deployment guarantee is inferred from static SQL plausibility.
V10's old OPEN comments and TRUNCATE terminology are preserved as historical draft bytes; this
dated decision section supersedes them, without modifying V10. V10/V11 technical schema, migration
chain/hash review, privileges, parser/MySQL acceptance and production wiring still need approval.
Unranked, exceptional substitution, delegation and IN_PROGRESS resolution remain outside V1.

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
| Membership generations | Real invite/accept/re-invite; stale ACCEPT rejected; exact retries do not mutate; version/generation overflow rejected; audit history retained |
| Sport identity | Both parent sport updates rejected after CAPTURING/FROZEN; concurrent capture/change; no fabricated sport backfill |
| Audit atomicity | Both streams reject UPDATE/DELETE/duplicate command or new version; post-flush failure rolls back state and audit |
| Migration | Actual Flyway parser and MySQL explicitly approved complete V1-V11 chain, constraints/triggers/UTC, no byte rewriting |

First review this contract and drafts. Then approve remaining protocol decisions and scoped membership,
registration/audit and frozen-roster reader integration. Only subsequently approve updated migration
guard/inventory/raw hash pins, offline tests and an isolated ephemeral MySQL acceptance run.
V1-V9 pins remain unchanged, V5-V11 stay docs-only, runtime stays disabled. No local/manual DB,
backfill, schema promotion, seeders, automatic retry/repair or production activation is authorized.
On partial MySQL DDL failure: STOP, preserve schema/history/evidence; implicit commits are not
rollback guarantees. Recovery requires a separate reviewed plan, never automatic clean/repair.
