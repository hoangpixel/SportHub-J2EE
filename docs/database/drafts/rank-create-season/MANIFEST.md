# Rank creation / Season persistence — READY-FOR-REVIEW, NOT FOR APPLY

## J7I.3.1 membership/audit extension — 2026-11-28

Owner approved decisions A-G and in-app invitation/no-expiry/re-invitation details. The current
[ROSTER_CONTRACT.md](ROSTER_CONTRACT.md) supersedes the earlier OPEN business decisions below;
historical records and V10 SQL bytes remain unchanged. Approval does not deploy either draft.

| Order | Draft | Status |
|---|---|---|
| V11 after eventual approved V10 | `V11__membership_registration_audits.READY-FOR-REVIEW.sql` | READY-FOR-REVIEW / NON-DEPLOYABLE / NOT APPLIED |

V11 is an additive schema proposal: membership generation/version and state guards, captured
membership generation, nullable legacy entry version, two append-only typed audit streams and
dual header sport-identity composite RESTRICT FKs. A precondition routine refuses populated V10
membership/header/snapshot tables; no generation/history/sport backfill is approved. Requires a
quiescent migration window before V10 writers are enabled. Never run against populated V10 on the
assumption that ALTER fills safe defaults. Legacy tournament entries remain untrusted, version NULL.

The temporary migration precondition routine requires reviewed routine creation/execution/removal
privileges and name-collision checks. Partial DDL can remain after failure, including the helper
routine; preserve state/history/evidence and STOP. Do not repair, clean, retry or drop artifacts
automatically as recovery. Its normal scripted removal is not approval for recovery cleanup.

V1-V9 contents, checksums and raw SHA pins remain unchanged; V10 SQL remains unchanged. Runtime
Flyway still contains V1-V4 only. V10 and V11 are separate UNAPPROVED migration drafts; V5-V11 stay
outside runtime. SeasonRuntimePrerequisites and the MySQL harness still pin EXACT V1-V9. Neither
guard/pins/inventory is altered. Later acceptance requires an explicitly reviewed complete chain
and separate approval to extend guards/hashes or execute migrations, including ephemeral tests.

Sport immutability has a proposed FK remedy, not an implemented/accepted runtime guarantee. Real
authenticated consent, current persisted grants, exact-command retry validation, same-transaction
audit writes, gateway FROZEN checks, privilege verification and concurrency/rollback proof still
require implementation and acceptance. MySQL TRUNCATE uses DROP privilege and bypasses DELETE
triggers: runtime must lack inappropriate DROP/ALTER/TRIGGER privileges. No GRANT is issued here.
Parser/MySQL validation NOT RUN. No production code, writer, runtime flag or SQL execution changed.

## J7I.2B roster draft update — 2026-11-28

Owner approved the seven ranked-roster V1 business rules and this three-file documentation/draft
scope only. See [ROSTER_CONTRACT.md](ROSTER_CONTRACT.md) for APPROVED versus OPEN decisions.
Earlier dated status records below remain historical; this addition does not overwrite evidence.

| Order | Draft location relative to this manifest | Status |
|---|---|---|
| Proposed V10, after approved V1-V9 | `V10__tournament_roster_snapshot.READY-FOR-REVIEW.sql` | READY-FOR-REVIEW; NON-DEPLOYABLE; NOT APPLIED |

V10 proposes team_members, tournament_roster_submissions completion headers and immutable
tournament_team_members, plus a referenced composite entry key on tournament_teams. Actual V1
signed BIGINT parent types are used, not DBML INTs. No legacy row is backfilled or certified.
Header technical states, six integrity triggers and restricted privilege design require owner review.
Invitation/acceptance mechanics, exact eligibility/date semantics, scoped organizer permission codes,
and complete membership/registration audit persistence remain blockers to a production writer.

No V1-V9 bytes/checksums/pins change. Runtime Flyway remains V1-V4; V5-V10 remain documentation
drafts. Prior isolated V1-V9 acceptance is not V10 acceptance or deployment approval. Existing
SeasonRuntimePrerequisites requires EXACTLY pinned V1-V9 history, and the guarded MySQL acceptance
harness resolves/pins EXACTLY V1-V9. Neither is modified or bypassed here. Applying V10 would
currently fail that runtime history check. A separately approved coordinated guard/inventory/hash
review and new isolated acceptance are required before execution; do not merely relax checks.

Prerequisites: approved target/schema/backup/recovery, V1-V9 history, no table/index/trigger collisions,
reviewed nonsecret runtime identity and no-DELETE/DDL privileges, legitimate membership writers,
scoped persisted permissions, frozen-roster gateway integration and approved shared UTC behavior.
Static source review ONLY: Flyway parser and actual MySQL V10 DDL/constraints/triggers/rollback/
concurrency validation NOT RUN. No runtime wiring, API, seeder or migration is executed/promoted.
On partial DDL failure STOP and preserve schema/history/evidence; no automatic clean/repair/retry,
DROP, baseline or assumed implicit-commit rollback. Separate approval is required for recovery.

## Status update — 2026-11-23

This dated update supersedes earlier NOT RUN/BLOCKED status statements only for the gates listed
below. The original records and decisions are retained under Historical record, including earlier
owner-reported build results; they do not establish a current clean compiler build.

| Gate | Current evidence/status |
|---|---|
| Owner CompileOnly | PASS: COMPILE_GATE=PASS, COMPILE_ONLY_EXIT=0, database NOT contacted; evidence `.audit-local/owner-v4-3d1cb3e11e514ed68a0c9852493722f0` |
| V1–V4 isolated baseline | Successfully applied and audited on `localhost:3306/sporthub_j2ee_rank_parity_test_20261123`, server DESKTOP-RCV23VL, MySQL 8.0.46; history success and source checksums match |
| V5/V6 parser | PASS: actual Flyway MySQL 9.22.3 consumed complete unchanged files to EOF; V5=2 and V6=4 statements, compound triggers and DELIMITER handled; parser runtime exit 0, stderr empty |
| Migration privileges | PASS metadata for root@localhost, including CREATE/ALTER/INDEX/REFERENCES/TRIGGER/SELECT/SUPER; no V5/V6 DDL was executed to prove server acceptance |
| Clean compiler build | WARN: sandbox javac emitted the known JAR/ZipFS AccessDeniedException despite exit 0; owner CompileOnly PASS and parser runtime PASS do not erase that evidence or establish a general clean build |
| Runtime identity / DELETE policy | BLOCKED: runtime account and effective grants are not identified from nonsecret configuration; root grants do not prove runtime safety; no enrollment DELETE trigger exists |
| V5/V6 deployment | NOT APPLIED; READY-FOR-REVIEW, outside runtime Flyway; metadata/behavior/rollback/concurrency acceptance remains pending |

**Do NOT rerun Run-V4.ps1 against the already migrated target above.** The original run command in
owner-run/README.md is historical empty-schema guidance, not authorization to replay migrations.
CompileOnly does not contact the database and does not grant permission to apply V5/V6.

Evidence: [V1–V4 database audit](../../audits/post-v1-v4-database-audit.md) and
[V5/V6 parser, permissions and recovery audit](../../audits/v5-v6-preflight-parser-permissions.md).
All existing safety gates remain: separate owner approval of the exact isolated target, source hashes,
fixture scope and backup/recovery plan; no fake ACTIVE proof. On partial MySQL DDL failure, STOP and
preserve schema/history/evidence; no automatic repair, clean, drop, baseline, retry or assumed DDL
rollback. Runtime wiring and Rank POST remain blocked pending their separate approvals.

## Historical record — retained unchanged

Baseline: worktree `feat/net-rank-parity`, base `26a40040e9e27210f871f6f282d5b99b8da542d9`.
Reference .NET: `5e9a1c6c8dd62fc5811cccc36d9b50bb4f12b032`.
Pinned upstream source: `develop@785a56d070d236cb24a10502ab903c97c927534c`.
J2.3B-3: V3/V4 copied byte-for-byte into the worktree migration directory and Git blob verified;
not executed, with no branch merge/cherry-pick. Owner reports Windows clean compile exit 0;
Maven was not rerun for this SQL/documentation-only integration.

| Order | File | Pinned identity |
|---|---|---|
| V1, unchanged | V1__core_schema.sql | Git blob `d9afb09c0399e60ddbc78733ad4ac35bb456cf79`; local bytes SHA256 `4fab3c5795909fde576d00e75f5d48a3807cf56daa69ae91b5c3d75714eb63b0` |
| V2, unchanged | V2__password_reset.sql | Git blob `1e5bc52bf98f7a0c1eec2d4d480aaf70e684b2d7`; local bytes SHA256 `055d560069d87927fd0b9be650e6f4d5d1fa7b33a131aa01007443361a6353a5` |
| V3, integrated; NOT RUN | V3__venue_court_schedule.sql | Git blob `f2916b52df490f2264b432a0fea47898f021d5d4` |
| V4, integrated; NOT RUN | V4__court_reservations.sql | Git blob `4ad2f59ba1ca39d3d0e44bc0f1e2b6e6e1e2cb3e` |
| Proposed V5 | V5__rank_seasons.READY-FOR-REVIEW.sql | Reviewed source from original draft; not promoted/applied |
| Proposed V6 | V6__season_enrollments.READY-FOR-REVIEW.sql | Depends on V5; not promoted/applied |

Worktree migration ordering is V1 -> V2 -> V3 -> V4; V5/V6 remain documentation drafts only.
Source integration does not establish applied database history. Before draft promotion, verify exact
bytes/Flyway checksums, existing history, table collisions, MySQL 8 CHECK enforcement, InnoDB,
collation, trigger privileges and orphan/constraint preflight on a separately approved target.
No repair/baseline/IF NOT EXISTS fallback; no bootstrap, reset, data backfill or fake activation proof.
All constraints, indexes, FKs and triggers in both drafts require owner review before apply.
Flyway MySQL supports DELIMITER; confirm the project's 9.22.3 parser treats each trigger as one
statement in acceptance (V5: 2 SQL statements, V6: 4); never send DELIMITER directly through JDBC.
Neither draft is in an application migration location. This task has not connected to a DB.

J2.3B-4: renamed existing SQL drafts to READY-FOR-REVIEW and clarified comments only; executable
DDL is unchanged. See [MYSQL_ACCEPTANCE.md](MYSQL_ACCEPTANCE.md) for the NOT RUN acceptance gates.
Owner must approve the source-compatible UPDATE-only enrollment trigger and the runtime no-DELETE
privilege policy. Outbound FKs do not stop enrollment deletion. J7 owns baseline completeness,
interval overlap/transition checks, explicit lifecycle version updates and activation provenance;
DDL proof is not permission to fabricate an ACTIVE Season. No second Season writer is introduced.
J7 snapshots/audits/Match provenance remain separate future schema work; V5/V6 finalize only the
shared Season definition and Enrollment contract, not the entire J7 schema.

## Opt-in persistence, not wired

`com.sporthubrank.persistence` is intentionally outside Boot's `com.sporthub` scan. No new
configuration, Spring bean, API or automatic entity/repository discovery enables it today.
After approved schema installation, explicitly add its entity package to the **same** persistence
unit as existing Sport/User/Rank and opt in its repositories. Supply repositories using that unit,
its shared EntityManager and JpaTransactionManager to `JpaRankCreationStore`; do not configure
a second Season writer/unit or route creation through legacy `RankService.lockOrCreate`.
J7 must reuse the same Sport -> live Season -> User/Rank lock order. Version is application-managed;
do not add automatic JPA @Version increments when only result_sequence changes.
J7 activation/provenance, legacy Match writer alignment and production wiring remain separate gates.

The adapter owns a clean READ_COMMITTED transaction, rejects ambient/dirty contexts, refreshes locked
rows, and flushes Rank then Enrollment before commit. No creation receipt escapes a failed commit.
Enrollment entities are immutable; the DB trigger additionally rejects UPDATE (not a claim of a DELETE trigger).
Tests use mocks; actual MySQL DDL, lock/concurrency behavior and schema validation remain NOT RUN.

Failure classification is rank-local, with original causes preserved: duplicate 1062, deadlock 1213,
lock timeout 1205, integrity/trigger failures, missing schema, other. It does not map HTTP or retry.
Future HTTP mapping must distinguish these; unknown/constraint errors are not blanket 409.
POST remains absent. Precheck conflict / committed true-or-false receipts remain the J2.3A contract.


## Exclusive Membership-only lineage (candidate, not deployed)

See ../team-membership-only/ROLLOUT.md. The proposed Membership-only V5 owns team_members and team_membership_audits. This V5-V11 ranking draft inventory is an ALTERNATIVE lineage, not an executable continuation after Membership V5. After owner adopts Membership V5, reissue the old ranking drafts at V6-V12 and remove duplicate Membership DDL/triggers before any deployment. Existing draft bytes/hashes below are retained as reference, not approval to combine both lineages. No baseline, outOfOrder or second history is allowed.


Portable dev update: Membership V5 now filters metadata by DATABASE(), with reviewed source SHA256 03f858bf51add8f645370f9442f5e60150b4df230fa80191d7fa08734813b1e4. Candidate and runtime resource match. See ../../../LOCAL_DEVELOPMENT.md and ../team-membership-only/ROLLOUT.md. V1-V4 source bytes and the old ranking SQL/hash inventory above remain unchanged; the old ranking V5-V11 is still not a deployment continuation of this Membership lineage. No prior V5 checksum may be repaired or silently replaced.
