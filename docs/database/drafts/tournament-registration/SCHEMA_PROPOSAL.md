# Ranked registration after runtime V7 — proposal only, NOT deployment approval

## Current boundary

Runtime sources are V1–V7: Membership owns V5, Tournament metadata V6, default Court V7. No runtime V8/V9 resource exists.
The files named V8/V9 under rank-create-season belong to the separate historical Season draft lineage; they are not the next deployable runtime migrations. Do not copy, renumber or execute that lineage as-is.
No SQL file is added by this milestone. Future version reservations below are proposals requiring coordinated review, not an accepted manifest.

## Reuse and conflicts

V1 provides tournaments, tournament_teams, users, teams, sports and user_sport_ranks. V5 already owns team_members and team_membership_audits, their generation/version, uniqueness and immutable audit triggers. Old V10/V11 attempt to create/alter those objects again; they cannot safely run after current V5.
V7 composite parent identity (id,venue_id,sport_id) does not replace a required (id,sport_id) key: venue is nullable and is not a snapshot Sport identity.
Existing TournamentTeam lacks registration_version and uses legacy LocalDateTime registered_at; the opt-in RankedRegistrationEntryEntity expects nullable version and UTC DATETIME(6). Legacy rows must remain quarantined, never certified by table existence.

## Proposed sequence requiring owner review

1. **Proposed V8, Season compatibility schema only**: support the existing shared Sport→Season transaction runner. RankSeasonEntity reads rank_seasons (including fields/generated occupied_sport_id and activation proof). Existing reviewed Season drafts define the constraints/triggers, but source/version/history verification must be rebased into the current lineage without enabling Season lifecycle, Reset Elo or Match commands. Validate full mapping/query dependencies before drafting DDL. An empty fake Season repository is forbidden. Owner must approve schema scope and guards first.
2. **Proposed V9, ranked registration storage only after approved V8**: derive the registration-only parts of historical V10/V11, exclude every Membership table/column/trigger already owned by V5. Add nullable registration_version (quarantine legacy entries), reviewed UTC microsecond timestamps, tournament entry composite key, teams/tournaments Sport identity alternate keys, tournament_roster_submissions, tournament_team_members and tournament_registration_audits. Do not re-create V5 tables or alter audit receipts.
3. One current-history source manifest + exact checksum metadata verifier for the newly accepted lineage, then explicit schema approval and a narrow managed-entity/repository/writer configuration in the existing EMF/manager. Approval requires no default startup promotion and no blanket scan of unapproved Season persistence entities. Current flags cannot authorize this missing verifier.
4. Separate disposable MySQL acceptance, target-specific execution approval and runtime/browser activation. Root development credentials/objects present do not certify immutable historical evidence or restricted privilege behavior.

Alternative: a separately owner-authorized change to the registration transaction architecture could avoid Season schema dependence, but it would change the requested lock sequence and is NOT implemented/proposed as an implicit workaround here.

## Required physical contract for registration candidate

- Signed BIGINT keys matching V1; entry IDs are tournament_teams.id, never teams.id. Entry identity unique(id,tournament_id,team_id), existing unique(tournament_id,team_id) retained.
- Header PK entry ID, composite entry FK and immutable team/tournament Sport FKs; CAPTURING→FROZEN only once, server UTC microseconds, expected_count>0, submitted_at=frozen_at when FROZEN, submitter FK. No successful transaction may commit partial CAPTURING evidence.
- Member snapshots refer to header composite identity and real V5 membership identity(id,team_id,user_id), retain generation and signed rating/tier. Unique(tournament_id,user_id) permanently reserves users across teams; unique entry/user/membership identities; no FK to mutable current generation. Immutable member UPDATE/DELETE triggers. No implicit owner member, current membership replacement, Rank creation or snapshot recapture.
- Header insert, member insert, header freeze and generation/consent triggers derived from the historical reviewed rules must be adapted to current V5 naming/column types. Header completeness/identity checked by writer before freeze, then evidence verifier on every retry/read; SQL row count alone is insufficient.
- Typed SUBMIT/APPROVE audit: unique command_id and (entry,new_version), original actor/team/tournament scope, fingerprint, exact status/version transition facts and authoritative UTC time, composite header FK; append-only UPDATE/DELETE triggers. Preserve SUBMIT_V1 and APPROVE_V1 hash encoding and original receipt identity.
- Assess DB grants separately: migrator CREATE/ALTER/INDEX/REFERENCES/TRIGGER and procedure privilege only if the reviewed candidate truly contains a precondition routine; runtime DML only as necessary, never destructive schema/history repair. Scope metadata visibility without weakening verifier. Do not reuse the old V10/V11 privilege harness as deployment authorization.
- MySQL DDL may partially commit: backup/metadata preflight, exact inventory/checksum validation, collision detection, target consent and STOP on partial/uncertain outcome; correction by reviewed forward migration only. No DROP/clean/repair/baseline/outOfOrder/history edits.

## Business/transaction contract remains unchanged

FREEZE AT SUBMIT. UPCOMING Ranked, ACTIVE owner + persisted REGISTER_TOURNAMENT/effective canonical ADMIN, same Sport; ADMIN never bypasses ownership. UTC inclusive start, exclusive midnight after end date. Capacity reserved by all trusted entries at SUBMIT; no slot reopen.
Sport→Season→ascending User/Rank→Tournament/Team→Registration/Membership/Roster. All evidence/audit writes in the existing owning transaction; receipt only after commit. APPROVE requires current ACTIVE organizer + persisted MANAGE_TOURNAMENTS/effective ADMIN and trusted immutable SUBMIT1→APPROVE2 chain; no recapture. No rejection/withdrawal/DQ/payment/substitution semantics added.

## Live acceptance gates

Prove MySQL composite FK/trigger enforcement, exact retry/conflicting command and duplicate team/user rejection; final capacity slot concurrency across two real transactions; revoked grants/ownership; stale generation; missing Rank; malformed FROZEN/audit chains; rollback after capture/freeze/audit and uncertain commit; no mutation of Match/booking/Rank or historical receipts. Mock tests and H2 read fixtures are not these proofs.
