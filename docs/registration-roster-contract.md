# Registration/Roster contract - Dat, 2026-11-17

## Production status

Implemented independent transaction, immutable roster/rank snapshots, scoped decisions, approved feed and React/API integration. No production implementation of TournamentRegistrationPolicy or RankSnapshotProvider exists in this repository. Missing adapters produce HTTP 503; there is no production test double, fabricated rank or eligibility bypass. Existing submitted history remains readable without these adapters.

The unit/H2/HTTP tests use explicitly test-only policy and rank doubles. They do not prove Huy/Hoang integration, MySQL concurrency, browser behavior or production eligibility.

## Huy: TournamentRegistrationPolicy

Package: com.sporthub.registration. Supply one Spring bean implementing this interface; multiple competing providers must not be installed.

- rulesFor(Tournament): return Rules(tournamentId, sportId, minPlayers, maxPlayers, version). IDs must match the persisted tournament, minPlayers >= 1, maxPlayers >= minPlayers, version nonblank <= 100 characters. No default roster size or policy version is supplied by Dat.
- validateSubmission(Tournament, List<MemberRank>, Counts): must explicitly validate tournament lifecycle, registration window/timezone, complete sport-specific eligibility, the selected ALL_MEMBERS/team-average/other rule, capacity and fee behavior. The existing Tournament fields are inputs, not a complete executable policy. Missing/ambiguous configuration must throw RegistrationUnavailableException; invalid business eligibility must throw ConflictException. Return normally only when all required decisions are known and valid. Do not mutate managed entities.
- Counts(pending, approved) are raw counts under a PESSIMISTIC_WRITE tournament lock, before creating/updating a registration. On approval, pending includes the application being reviewed. Huy must specify how PENDING/APPROVED consume maxTeams; Dat does not choose a formula. Every writer of registrations/capacity must acquire the same tournament lock.
- validateApproval(Tournament, TournamentTeam, Counts): revalidate lifecycle, capacity and fee/eligibility rules for approval using the persisted locked roster. Snapshot fields must not be edited or refreshed from the live team/rank. Decide explicitly how policy-version changes affect existing applications. No automatic payment, charge, bracket generation or refund is performed here.
- mayReview(Tournament, reviewerUserId): authoritative per-tournament organizer/delegated reviewer authorization, including any Admin exception if approved by the team. Global MANAGE_TOURNAMENTS alone is insufficient. Do not use an unconditional true implementation.

Unresolved decisions: rank aggregation, treatment of unranked/new players and freshness, whether captain must appear in roster, multi-team participation in one tournament, capacity accounting, entry-fee/payment contract, resubmission/withdrawal and reviewer delegation. No defaults are invented for these. The current transport permits at most 100 roster IDs; rule validation may set a smaller limit.

## Hoang: RankSnapshotProvider

Supply one Spring bean implementing snapshot(sportId, userIds), using authoritative sport-specific rank data. Return exactly one MemberRank per requested ID, without extra/missing/duplicate users:

- userId: selected active team member ID.
- ratingPoints: non-null Integer; no synthetic zero/default rank.
- rankCode: nonblank, <= 50 characters, authoritative rank/tier.
- version: nonblank, <= 100 characters, reproducible rank/rules revision.
- calculatedAt: non-null Instant, authoritative snapshot calculation timestamp.

The complete list is passed to Huy's eligibility policy. Rank provider failures or incomplete data must not permit registration. Dat does not infer rank from match history or implement RankService. Snapshot retrieval runs before any registration insert. Cross-service rank consistency/freshness/version semantics must be supplied by Hoang; tournament validation must decide eligibility rather than assuming individual or average rank.

## Data and lifecycle owned by Dat

POST performs: current user -> tournament lock -> team lock -> membership row locks -> CAPTAIN/ACTIVE/sport/duplicate/member checks -> authoritative rules and ranks -> eligibility policy -> insert tournament_teams + tournament_team_members in one transaction -> PENDING.

Roster order is not a business rule. Each registration copies team name, submitter, policy version, lock time, selected usernames, points, rank code, rank version and calculation time. No relation to mutable team_members is stored. Snapshot columns use updatable=false and no update-roster endpoint exists; live membership/rank changes do not refresh them. This is application/JPA immutability, not protection against privileged direct SQL. User references deliberately restrict user deletion while snapshots reference them.

Only PENDING -> APPROVED or PENDING -> REJECTED is supported. Repeated/inverse/unknown transitions fail with 409. Duplicate (tournament_id,team_id), including a rejected prior application, fails with 409; resubmission needs a separate agreed contract. Decision records reviewer user ID/time and optional reason <= 500 characters. Legacy records without a locked snapshot cannot be approved and are excluded from the approved roster feed; they need an explicitly reviewed backfill, never automatic fabricated data.

Unique constraints: existing uk_tournament_teams_tournament_team(tournament_id,team_id); new uk_tournament_roster_user(tournament_team_id,user_id). Cross-team exclusivity per tournament is not presumed. The membership query locks selected team's current membership and user rows; all registration writers must keep tournament -> team -> membership lock ordering. H2 tests are not proof of InnoDB lock behavior.

## API and frontend

All endpoints require an authenticated, currently active user through the existing JWT filter. POST/options additionally require REGISTER_TOURNAMENT; queue/approved/decision require MANAGE_TOURNAMENTS plus policy authorization for the exact tournament.

- GET /api/tournament-registrations/my: original submitter's applications/snapshots only; independent of missing policy/rank adapters.
- GET /api/tournament-registrations/tournaments/{id}/options: real tournament name and authoritative Rules; 503 when either adapter is absent.
- POST /api/tournament-registrations/tournaments/{id}: {teamId, rosterUserIds}; 201 PENDING only after all checks/persistence succeed.
- GET /api/tournament-registrations/tournaments/{id}: reviewer queue, scoped to this tournament.
- PUT /api/tournament-registrations/tournaments/{id}/{registrationId}/decision: {decision: APPROVED|REJECTED, reason}; rejects foreign registration IDs.
- GET /api/tournament-registrations/tournaments/{id}/approved: only approved, snapshotted rosters for Huy.
- ApprovedTournamentRosterReader.approvedForTournament(id): equivalent service integration seam for Huy; requires an authenticated user authorized by mayReview. It is not an unauthenticated scheduler/service-account feed. Background bracket workers need a separate explicit authorization contract.

React: /my-registrations and /tournaments/:id/register. Real team API supplies CAPTAIN teams and members; real registration API checks options/submits/reads status. The old fake success alert/registration form is removed. Existing Tournament listing/detail/bracket remain Huy's mock UI, so their buttons open the ID-based real registration page rather than pretending mock IDs identify real tournaments. No fake rank, fee checkout or success fallback is displayed.

## Schema and release gate

Review-only SQL: docs/database/proposals/20261117_registration_roster_REVIEW_ONLY.sql. It assumes upstream base tournaments/teams/tournament_teams/users already exist, and the existing tournament/team unique key has been verified. It adds only Dat's snapshot/decision columns, submitter FK and tournament_team_members. It is not under resources/migration and is not applied automatically. It starts with SIGNAL to block accidental execution.

Latest read-only shared schema evidence is from 2026-11-16, not a new live probe. The base tournament tables were absent then. Recheck actual schema, duplicate registrations, legacy data, MySQL version/collation/timezone/locks and both applications before applying any reviewed DDL on a separate clone. No shared DB write/seed/migration, real payment, source QLDAPM edit or Git add/commit/push is part of this change.
