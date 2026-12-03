# SportHub .NET → J2EE final UI port

## Final team checkpoint — owner UI acceptance, 2026-12-02

Owner reviewed and accepted the current UI. This checkpoint is for team integration, **not a production release or full business E2E acceptance**. The demo-data task is stopped: **no new demo data was created**, no Seeder/migration/reset ran, and the owner-designated target `ronaldo` was **not independently verified as the actual backend schema**. Browser connector and private-input policy prevented authenticated runtime acceptance; do not bypass them or request secrets in chat.

Tournament bracket/ChampionCelebration are integrated with the verified competition read API and covered by source/mock tests, but not live E2E. Match History and aggregate Season History have not been accepted against newly created runtime demo data. Earlier source/test/build results below describe their own milestones, not runtime proof. Remaining DTO/pagination limitations below remain explicit: combined ACTIVE/INVITED membership pages, older numeric Season-read IDs, conservative Ranked participant-evidence labels, missing tie-break/forfeit/detail-link evidence and pre-START approved-Team inventory, and no persisted Tournament banner.

The teammate responsible for Tournament should perform runtime acceptance after verifying the exact authorized development target and authenticated readiness:

1. Use valid existing demo accounts, ACTIVE Season/enrollment, four approved frozen Team rosters and closed registration. Configure **actual four-Team knockout**, not round robin; START using the authorized workflow. Preserve its original receipts and generated graph.
2. Complete semifinals, final and bronze if generated through normal scheduling/Court arbitration, Match START, explicit fair-play and Result V2 commands. Never construct receipts or update scores/Elo directly. Respect real Season time boundaries and unknown-outcome reconciliation.
3. Read `GET /api/tournaments/{id}/competition`: verify string IDs, distinct entry/Team identity, original side/link graph, explicit final ID, scores and winner. Confirm the **official Tournament COMPLETED** transition; completed final alone is insufficient if other fixtures or completion prerequisites remain outstanding.
4. Open `/tournaments/{id}` as an authorized ordinary User. Check bracket, winner name/logo and automatic celebration, replay **Ăn mừng**, Escape, session deduplication and reduced-motion/WebGL fallback. Cancelled/incomplete competitions must not celebrate. AWAITING_OFFICIAL_COMPLETION is a truthful blocked state, not permission to change status manually.
5. Sign in as a real participant who has won/lost. Check `/match-history` and `/profile/season-history`, filters, server pagination, 720px detail modal, `GET /api/users/me/match-history` and `GET /api/ranks/seasons/me`. Compare persisted historical Elo before/change/after, tiers and Season baseline/snapshot; do not substitute current Rank or perform a reset to manufacture proof.

Restart/run instructions for that separately authorized acceptance: use the existing approved datasource/runtime configuration and `mvn spring-boot:run` from `sporthub-api`, then `npm --prefix sporthub-user run dev` from the repository root. This checkpoint does not start/restart any process or change settings. Record actual HTTP/readback/browser evidence and remaining blockers; tests alone do not prove that a writer is enabled or a schema is ready.

Final checkpoint verification (one full run each): backend **2,036 tests across 213 classes: 1,948 passed, 88 skipped, 0 failures/errors**, Maven BUILD SUCCESS and matching Surefire XML totals. ResultV2ScopeReadTest remains included. Full frontend **703/703 PASS across 70 files**, `maxWorkers=2`. Backend package (`-DskipTests` after the full test run), frontend production build and `git diff --check` PASS. All **49 SQL files** retain their reviewed raw SHA256. Backend artifacts are isolated from running applications. Live MySQL/24-case acceptance was not run; opt-in live tests retain their normal skip guards. Existing bundle-size and JVM agent warnings remain. The PowerShell wrapper reported exit 1 for the backend test invocation containing stderr warnings; this is recorded separately from Maven's final BUILD SUCCESS and the complete zero-failure XML evidence, rather than represented as a captured native Maven exit code. Both builds and frontend test command returned exit 0. Source remains a development checkpoint with the runtime limitations above.

## Final filter alignment polish — 2026-12-02

UI-only follow-up: the shared Season History card used by `/ranks` and `/profile/season-history` now uses the same searchable SportPicker/SeasonPicker as Match History. Both fields remain in a balanced two-column desktop grid; all-sports keeps the Season select visible and disabled until a sport is chosen. All-sports/all-seasons values, aggregate API and server pagination are unchanged. Shared picker labels are block elements with the existing 8px spacing, also fixing the current-Rank selector label on `/profile`.

My Teams toolbar now has a visible search label and three equal responsive columns, with 44px input/select controls; filtering still applies only to the current page. Match History's normal reload button is removed; initial/filter/page loads and explicit error retry remain. Existing cards, six-column history table, 230px previews and 720px Season detail modal are preserved. No backend/API/DTO, SQL, runtime or credential changes; no commit/push. Owner can refresh the existing frontend to review.

Verification: **67/67 focused frontend tests PASS across six files**, production build PASS, `git diff --check` PASS. Tests cover shared searchable/disabled filters, aggregate pagination, Team toolbar alignment, Profile, history error retry and removal of normal reload. No backend suite or live browser acceptance is claimed. Logs are ignored under `.audit-local/final-alignment-tests.log` and `final-alignment-build.log`.

## Remaining read parity integration — 2026-12-02

This section updates the historical Team/History limitations below. No mutation workflow, SQL, dependency, runtime database or .NET repository was changed. No commit/push.

- **Team read: PARTIAL.** `TeamMembershipReadService.Member` now returns `invitedByName` and `invitedAt` from the current persisted membership invitation, alongside the existing recipient `avatarUrl`. The inviter is joined through `invited_by_user_id`; the datetime is preserved without inventing an offset. `Directory.activeTotal` and `invitedTotal` use separate whole-Team COUNT queries, never counts of the loaded page. TeamInvitationRow displays sender/time; User/Admin share this row and TeamMembersPanel displays server totals. Existing combined ACTIVE/INVITED pagination, permissions, version/command and recovery remain unchanged. Separate per-status pagination is not implemented; a tab can still be empty on a combined page. This is an outstanding UX limitation, not a claim of full invitation parity.
- **Match history: PARTIAL.** `MatchHistoryProjection`, `MatchHistoryResponse`, `MatchParticipantRepository` and `MatchHistoryService` add `ownTeamName` and `evidenceStatus`. The six-column table shows the real own Team without replacing the recorded home/away players. Existing score orientation and stored historical Elo/tier are preserved; null scores no longer become zero in the legacy query. `LEGACY_PARTICIPANT` deliberately does not claim verified command/receipt evidence; `PERSISTED_UNRANKED_RESULT` identifies the existing receipt/state-joined UNRANKED read path. Ranked participant rows are still conservatively labelled legacy/unverified here; no new full result-ledger verification is claimed. Tie-break/forfeit evidence is not supplied by these persistence contracts, so no such flag is fabricated. No authorized Match-detail route was added.
- **Season history: implemented source, live acceptance pending.** `GET /api/ranks/seasons/me?sportId=&seasonId=&page=0&size=10` takes actor identity from Authentication, requires the existing ACTIVE user/readiness unit, uses a server-side EXISTS inventory of that user's enrollments/snapshots and database pagination (zero based). Sport/Season filters are optional. Each selected Season reuses the existing activation/enrollment or final-snapshot/audit verification; no enrollment/Rank creation occurs. It returns `items` of the existing Own DTO (`season`, `dataStatus`, `current`, `finalResult`), `total`, `page`, `size`. The existing Season read IDs retain the existing Java DTO representation; this task does not claim a migration of those older numeric-ID contracts to the string-ID competition contract. Win rate remains calculated for display from verified season counters. The page defaults to all sports/all enrolled seasons, uses server pagination, and keeps the 720px detail modal. Final results/reset values come from persisted snapshots only. Existing selected-Season reads remain available.
- **Tournament presentation: existing competition integration retained.** Verified START entries expose distinct Team IDs/names/logos and the existing User results view renders them. Discovery's registration count remains the server APPROVED count. Tournament persistence has no banner/logo column; the existing explicitly labelled illustrative fallback remains. The current PENDING competition contract intentionally has empty entries until START; an approved-Team inventory before START is still a read-API gap, not manufactured from capacity or mock teams. No bracket, celebration or result engine was reimplemented.

Changed backend paths: `service/TeamMembershipReadService.java`, `service/MatchHistoryService.java`, `service/SeasonRankReadService.java`, `repository/MatchParticipantRepository.java`, `dto/projection/MatchHistoryProjection.java`, `dto/response/MatchHistoryResponse.java`, new `controller/PersonalSeasonHistoryController.java`, and focused Team/Season service tests. Frontend: `services/seasonService.js`, `components/teams/TeamInvitationRow.jsx`, `TeamMembersPanel.jsx`, `user/components/match-history-table.jsx`, `profile-season-history.jsx`, `season-history-table.jsx`, and corresponding Season read/history tests.

Owner acceptance: restart only the intended J2EE backend manually with its existing approved configuration (this task did not restart it), then run `npm --prefix sporthub-user run dev` for React. Sign in and inspect User/Admin invitation sender/time/counts, `/match-history`, `/profile/season-history` across sports/pages and archived detail. Schema/readiness failures must remain visible. Source/mock/build results are not live HTTP/MySQL/browser acceptance.

Final verification: **49 backend focused PASS, 0 failures/errors/skips** (TeamMembershipReadServiceTest, TeamMembershipReadControllerTest, MatchHistoryReadContractTest, SeasonRankReadControllerTest, SeasonRankReadServiceTest, TournamentCompetitionReadTest, ResultV2ScopeReadTest); backend package PASS using the real POM and isolated `.audit-local/remaining-parity/backend` output. Full frontend **702/702 PASS, 70 files**, `maxWorkers=2`, exit 0; focused Season tests 27 PASS overlap the full total. Production build and `git diff --check` PASS. Logs: ignored `.audit-local/remaining-parity-backend-verified.log`, `remaining-parity-stable-suite.log`, `remaining-parity-package.log`, `remaining-parity-build-final.log`. All 49 SQL hashes remain identical, index remains empty, HEAD remains `c5ba3d476d4890d11c8d86762e9d2a2eac28b021`. The earlier intermediate runs exposed a missing mapper return, old selected-Season UI assertions, and a PageImpl fixture-count correction; those are fixed and the numbers here describe only the final source. This is source/build GO for review, **PARTIAL overall parity**, not full live acceptance.

## Competition read API integration — current milestone, 2026-12-02

This section supersedes the **User bracket/results read gap** and the legacy Admin bracket limitation described in the previous UI-port report below. The pinned visual reference remains `37ab34e6d2862a7ff8c8ee8d5404bfdb4484235f`. Source integration is complete; **live database/browser acceptance has not been run**, and no commit/push is part of this milestone. Other Team/History DTO gaps remain outside scope.

### Endpoint and actual public contract

`GET /api/tournaments/{id}/competition` uses the same authenticated, enabled principal and persisted ACTIVE-account/discoverability policy as TournamentDiscoveryService. It requires no Admin/Match mutation permission and exposes no mutation capability. Existing Admin/Staff rules and write endpoints were not changed. Success and sanitized error responses use `Cache-Control: no-store`.

Actual response, defined by `TournamentCompetitionView`:

- `protocol: TOURNAMENT_COMPETITION_V1`; `tournamentId` decimal string; `status` is persisted Tournament status.
- `format`: `UNGENERATED`, `ROUND_ROBIN`, `KNOCKOUT`, `ROUND_ROBIN_WITH_PLAYOFFS`, or `GROUPS_THEN_KNOCKOUT`, based on the verified original structure, not capacity/bracket_type/team-count guesses.
- `dataStatus`: `PENDING` for a legitimate not-yet-generated empty competition; `VERIFIED` after original START and committed state/result evidence passes. An ONGOING/COMPLETED tournament without START, orphan Matches, or corrupt evidence fails closed.
- `championshipStatus`: `PENDING`, `NOT_APPLICABLE`, `CANCELLED`, `AWAITING_OFFICIAL_COMPLETION`, or `CONFIRMED`; nullable string `finalMatchId`.
- `entries[]`: `entryId`, **distinct `teamId`**, `name`, nullable `logoUrl`. Only original approved official entries, with materialization/frozen proof verified internally. No player roster/profile is returned.
- `groups[]`: integer `number`, `name`, `entryIds[]` strings.
- `rounds[]`: string `id`, integer `number`, stored `name`, `kind` (`GROUP`/`KNOCKOUT`), `matches[]`.
- Each Match: string `id`; integer `fixture` and `order`; nullable integer `group`; nullable string `homeEntryId`, `awayEntryId`; persisted `status`; nullable explicit integer `homeScore`, `awayScore`; nullable authoritative string `winnerEntryId`; booleans `thirdPlace`, `isFinal`; nullable string `nextMatchId`, `nextMatchSlot` (`TEAM1`/`TEAM2`); nullable string `courtId`, `courtName`, `scheduledStartAt`, `scheduledEndAt`.
- All Java long identities remain decimal strings. Scheduling timestamps are verified UTC with six fractional digits. No command UUIDs/seals, fair-play reports/totals, actor identities, audit documents, selected players, permission decisions or receipt payloads are serialized.

Errors: 401 authentication, 403 persisted discovery denial, 404 missing Tournament, 409 inconsistent/missing sporting evidence, 503 read/schema/unit readiness, sanitized 500 for unexpected failures. No exception/SQL/credential content is returned.

### Consistency, readiness and reuse

The new service uses the **existing JpaTransactionManager/DataSource/EntityManager**, through one standard read-only REPEATABLE_READ TransactionTemplate. Authorization is checked again inside that snapshot. It verifies bound EM/JDBC resources before and after the read. It does not call the Match owning writer, open another DataSource/EMF/manager, use REQUIRES_NEW, or obtain locks reserved for writes.

It reuses `JpaTournamentResultStore.frame/startProof`, the existing TournamentStartPlan/ResultEngine validation, original official-entry/frozen-roster verification, contiguous Match command/receipt seals, immutable fair-play verification, actual-player/history and historical Elo evidence, and durable progression/qualification verification. These facts stay internal. The new mapper does not implement another tournament engine.

Installed-schema capability supports a **separate explicit read-snapshot verifier** using all existing source/history/target/schema checks. The original production verifier still demands READ_COMMITTED for writer calls; MatchCompletionParticipant still rejects read-only transactions. Existing installed readiness may be reused, or the existing full forward-schema factory is invoked read-only before the evidence snapshot. Missing workflow roster/schema readiness returns 503; this never registers or enables Match/Result/Court writers and requires no new env flag.

The reader additionally checks complete physical Match/round/entry inventory, exact Tournament/Sport scope, round identities, and latest committed SCHEDULE evidence against physical court/time fields. Extra, missing, foreign or conflicting rows fail rather than being omitted. Winner-next links come from the verified START source edges and physical next-link proof; third-place Loser inputs remain separate, not invented winner edges.

### Completion and celebration boundary

Final identity is the unique non-group, non-bronze terminal winner fixture in the verified original graph. It is not chosen by the name “chung kết”, current team count, or frontend score comparison. Pure round robin has no final Match ID and does not invent a champion overlay.

The existing Java demo completion path (`completeDemoTournament`) marks the Tournament COMPLETED only after all fixtures and groups finish and the existing management grant/terminal readiness passes. The read API does not change that lifecycle. Celebration is confirmed only when **all verified fixtures/groups are complete, the persisted Tournament is COMPLETED, and the explicit final has a verified winner**. Completed final plus incomplete bronze/other fixtures does not celebrate. If all results are complete but the existing lifecycle leaves the Tournament ONGOING, UI explicitly reports `AWAITING_OFFICIAL_COMPLETION`; this is an existing completion/runtime prerequisite, not a reason to set status from the read endpoint. A contradictory COMPLETED flag with incomplete evidence fails closed. Cancelled tournaments never celebrate.

The existing confetti/3D implementation, lazy imports, replay, 3600ms timer, Escape, viewer/Tournament/final/winner session key, reduced-motion and WebGL/CSS fallback are preserved. No new dependencies or dependency version changes in this milestone.

### Frontend and Admin integration

- `tournamentCompetitionService.js` validates the User DTO, long strings, exact scope, entries, groups, rounds, Match identity/uniqueness, explicit scores/winner evidence, final flag, format, forward linkage and UTC scheduling. Winner fields are required; inconsistent scores/winner are rejected, never repaired client-side.
- It maps entry IDs to domain Team display IDs/names/logos explicitly. Group identity is kept separate from physical round identity. Source Bracket, SVG connectors/cards/third-place view and actual schedule list use those mapped rows. Four-team knockout and larger group-to-knockout graphs use persisted fixtures only; no team-count projection is created.
- `/tournaments/{id}` now has real **Xem lịch thi đấu / Xem kết quả** presentation buttons and the existing results tab mounts `TournamentResultsView`, which sends only the User GET. It renders loading, empty/pending, cancelled, verified results, official entries, readiness/error and explicit GET retry. Registration/nomination/receipt recovery stays unchanged.
- `/admin/tournaments/{id}` previously depended entirely on `mock-data` and redirected unknown actual IDs. It now reads real discovery metadata plus the same authorized public competition projection and links back to the existing Admin management page. It does not display fake teams/fixtures or fake disabled operations. The actual `/admin/tournaments` management modal retains its existing Registration/START/Match/Result V2 handlers and permissions unchanged.

### Files in this milestone

Backend additions under `sporthub-api/src/main/java/com/sporthub/`: `controller/TournamentCompetitionController.java`; `service/TournamentCompetitionReadService.java`, `TournamentCompetitionView.java`, `CompetitionReadSnapshot.java`.

Shared verifier-only edits: `service/JpaTournamentResultStore.java`, `JpaTournamentFairPlayRecorder.java`; `config/TournamentResultSchemaVerifier.java`, `TournamentUnrankedSchemaVerifier.java`. No mutation semantics or permissions changed.

Backend tests under `sporthub-api/src/test/java/com/sporthub/`: `controller/TournamentCompetitionControllerTest.java`; `service/TournamentCompetitionReadTest.java`, `TournamentCompetitionServiceTest.java`, `CompetitionReadSnapshotTest.java`; additional snapshot regression in `JpaTournamentFairPlaySourceTest.java`.

Frontend additions: `sporthub-user/src/services/tournamentCompetitionService.js`, `components/tournaments/competition-read-integration.test.jsx`. Integration edits: `components/tournaments/TournamentResultsView.jsx`, `competition-presentation.test.jsx`, `user/pages/tournaments.jsx`, `tournaments-real.test.jsx`, `team-tournament-safety.test.jsx`, `admin/pages/tournament-detail.jsx`.

### Verification and remaining live acceptance

Focused backend: **98 PASS, 0 failures/errors/skips** using the real project POM and isolated build output. This covers ordinary User read/no Admin grant, current discovery denial, same transaction/unit/read-only guards, big IDs, four-team knockout, 6/8/12/16/32-team group/knockout plans, round robin, bronze/final identity, corrupt/incomplete results, immutable fair-play receipts and unchanged writer guards. Actual service composition is exercised with mocked EM/transaction boundaries; no JDBC/MySQL session is opened. Existing ResultV2ScopeReadTest remains **3/3 PASS**, included in 98.

Focused frontend: **61 PASS** in four files, including User GET adaptation, results buttons, linked bracket, grouped stages/bronze, winner effect, pending/cancelled/incomplete/awaiting completion, reduced motion/dismissal/replay/cleanup and sanitized errors. These overlap the final full suite and are not added to its total. The final full frontend run (including the additional unsafe numeric-ID regression) passes **700/700 tests in 70 files**, exit 0. Backend package (after focused tests, `-DskipTests`), frontend production build and `git diff --check` pass. The existing bundle-size warning remains; no build failure was suppressed.

Reproducible commands from repository root:

```powershell
mvn -o -B -f sporthub-api/pom.xml '-Dsporthub.build.directory=../.audit-local/tournament-competition-read/backend-build' '-Dtest=TournamentCompetitionReadTest,TournamentCompetitionServiceTest,TournamentCompetitionControllerTest,CompetitionReadSnapshotTest,JpaTournamentFairPlaySourceTest,JpaTournamentResultStoreTest,JpaTournamentFairPlayRecorderTest,ResultV2ScopeReadTest,TournamentResultSchemaVerifierTest,TournamentUnrankedSchemaVerifierTest' test
mvn -o -B -f sporthub-api/pom.xml '-Dsporthub.build.directory=../.audit-local/tournament-competition-read/backend-build' -DskipTests package
npm --prefix sporthub-user test -- --maxWorkers=2
npm --prefix sporthub-user run build -- --outDir ../.audit-local/tournament-competition-read/reviewed-dist
git diff --check
```

This is focused backend verification, not a full backend-suite or MySQL acceptance claim. Build output is isolated from running backend artifacts.

No runtime database, migrations, Seeder, settlement/result replay or Rank reset was executed; no backend was started/restarted. All 49 SQL files and prior 31 UI paths are preserved, with only requested Tournament component/test/doc integration edits overlapping that UI port. `.NET`, unrelated Team/History DTO work, dependencies, Git history/index and commit/push remain untouched.

Owner's next step: run the newly built backend with its existing approved installed-schema/workflow configuration, then GET `/api/tournaments/{existing-id}/competition` as an ordinary authorized User. Verify actual four-team KO, larger/groups, round robin, schedule/third place, cancelled and missing-evidence cases through `/tournaments/{id}` and `/admin/tournaments/{id}`. Validate the existing officially completed final and actual winner through the overlay/replay with reduced-motion/WebGL fallback and supported viewport sizes. This milestone reports source/test/build readiness, **not live MySQL/browser E2E PASS**.

## Historical UI-only port report — before the competition-read integration above

The API gap, unavailable User results and mock Admin limitations recorded in this historical section are superseded by the current milestone above. Its remaining Team/History DTO limitations and live viewport/GPU acceptance limitations still apply.

Reference: **37ab34e6d2862a7ff8c8ee8d5404bfdb4484235f**, `hoangpixel/SportHub`, branch `feat/j2ee-ui-parity`. Read the pinned `docs/UI_HANDOFF.md` and actual frontend source. The reference was fetched by exact SHA and archived under ignored `.audit-local/net-ui-reference/`; no merge, C# copy or write to the .NET repository occurred.

Target baseline: **c5ba3d476d4890d11c8d86762e9d2a2eac28b021**, `feat/net-rank-parity`, initially clean. This port is **uncommitted, awaiting owner visual review**. Sections below supersede the older checkpoint inventory, especially avatar preview sizes.

## Current source → target mapping and status

Source paths are relative to `.NET frontend/sporthub-user/src/`; target paths are relative to `J2EE sporthub-user/src/`.

| Source | Actual target | Status / Java adaptation |
|---|---|---|
| `user/pages/leaderboard.jsx`, `components/shared/season-ui.jsx` | `user/pages/ranks.jsx`, `user/components/rank-panel.jsx`, `components/shared/season-ui.jsx` | COMPLETE presentation adaptation: centered cells, player/avatar/full-name preview, current-user row, real avatar URLs, signed Elo, Season/live/final distinctions. Keep Java current-rank loader, 0-based board pagination and per-Sport Season endpoints. `/leaderboard` still redirects to `/ranks`; explicit `rankInitializationService` catch-up remains unchanged. |
| `user/components/profile-rank-summary.jsx` | `user/components/profile-rank-view.jsx`, existing `profile-rank-summary.jsx`/`rank-panel.jsx`, `user/pages/my-teams.jsx` | COMPLETE: original Profile Rank card retained; Team variant is horizontal with compact Sport selector, emblem/tier/Elo, four counters and history footer. Existing Java loader owns selection and fetching; Rank stays independent of Team identity. |
| `components/tournaments/TournamentWorkspace.jsx`: Cover/list/detail | `user/pages/tournaments.jsx` | PARTIAL visual adaptation with original Java discovery/registration flow preserved. Cover uses the existing illustrative image, source aspect ratio/hero text; not a claimed persisted tournament banner. Java DTO lacks banner/logo and approved Team display inventory. No .NET registration transport copied. |
| `TournamentBracketView`, `Bracket`, connectors/cards/TeamRow | `components/tournaments/TournamentResultsView.jsx`, `admin/components/tournaments/bracket.jsx` | Presentation implemented from source: mirrored/sequential knockout, SVG connectors, third-place separation, real IDs/linkage props, group presentation, empty/cancelled state. **Live User read is BLOCKED**, see contract gap below. Removed mock-data import from bracket; the legacy Admin wrapper passing only tournamentId now has an empty state, not fabricated fixtures. No generator/writer change. |
| `ChampionCelebration.jsx`, `ChampionStageEffects.jsx`, CSS | Same names under `components/tournaments/` | Source effects ported: lazy Fiber/shaders/Bloom, CSS stage fallback, Trophy fallback, confetti, replay, 3600ms dismissal, Escape, scoped session key, reduced motion, cleanup. Canvas explicitly supplies fallback for unavailable WebGL. **Live activation BLOCKED with User result read**. |
| `components/teams/TeamWorkspace.jsx`, `TeamInvitations.jsx` | Existing `user/pages/my-teams.jsx`, `admin/pages/teams.jsx`, `components/teams/TeamMembersPanel.jsx`, new `TeamInvitationRow.jsx` | PARTIAL: preserve J2EE's more complete owner/admin create/edit/management, Azure upload and command recovery. Shared User/Admin member/invitation tabs, compact rows, 230px recipient avatar, long-name preview, horizontal incoming invitation rows and existing confirm/cancel/accept/decline. Sender/time and separate global pending counts remain API gaps. No replacement with .NET Team service. |
| `user/components/account-layout.jsx`, `.css`, sidebar | Same target layout/CSS with existing Java sidebar | COMPLETE source geometry: max-w-7xl/1280px, 16/24/32px gutters, 256px/minmax(0,1fr) grid, 32px gap, stable scrollbar gutter on account routes only. Shared by Profile/Match History/Season History/Change Password. Existing route aliases and logout/auth remain intact. |
| `user/pages/profile.jsx` | Same target | COMPLETE presentation adaptation: 80px avatar, xl overview padding 48px, 24px spacing, 44px fields, original 88px Rank card, full-name/username/email previews; existing upload/save/cancel/validation untouched. Google linking UI was already absent; authentication/linking services/endpoints remain intact. |
| `personal-match-history.jsx`: MatchHistoryTable/MatchEloMovement/HistoryText | `user/components/match-history-table.jsx`, `match-history-summary.jsx`, existing `personal-match-history.jsx` loader | Six centered columns, 12px padding, table at xl and two/one cards below xl, shared text preview, signed historical Elo and one historical emblem, three desktop filters, selected-Season performance summary. PARTIAL DTO parity: Java provides actual players/opponent and an already-oriented score string, not .NET own-Team names/tie-break/final receipt flags. No guessed IDs, score inversion, current-Elo substitution or match-detail links. |
| `user/pages/profile-history.jsx`: SeasonHistoryTable; ProfileSeasonEntry | `user/components/season-history-table.jsx`, existing `profile-season-history.jsx`, page wrapper | Selected-Season table and source 720px modal implemented; actual Java `/seasons/{id}/me` data only. Modal includes identity, dates, lifecycle status, position, Elo/tier, counters, validated win rate, immutable final snapshot and next-Season rating where supplied. Java read API does not provide the .NET aggregate `/mine` inventory, so this remains a **selected-Season history**, not a fabricated cross-Sport archive list. |
| Shared previews/selectors | Existing `components/shared/` components | COMPLETE: 230px image preview area for avatar/player/Team/Rank, portal/collision/focus/touch/Escape, accent-insensitive real-option search, ten original Rank PNGs. No duplicate preview library. |

## API/DTO and integrity decisions

- **No Java backend, authentication, authorization, migration, Elo, enrollment, terminal/reset, scheduling, result settlement or Azure storage implementation changed.** Axios, DTO validators, permission gates, command UUID/version, receipts, nomination/frozen-roster proofs and uncertain-outcome handling stay Java-owned.
- Team invite display uses `Member.avatarUrl` and `displayName/username`; Team logo is never used as the recipient avatar. `Member` does not expose inviter name or invitation timestamp. Do not invent them. Member API returns a combined ACTIVE/INVITED paginated total; tabs do not relabel it as separate global counts. Incoming invitation total still comes from the existing invitation API.
- Match history uses `MatchHistoryResponse`: `matchId`, `sportName`, `tournamentName`, `roundName`, `opponentName`, `score`, result, `ratingBefore/Change/After`, historical tiers, zone-less `playedAt`, `seasonId`, ranked mode, `homePlayers/awayPlayers`. Keep Spring Page/0-based filters. No Java ID conversion was added in the bracket. Raw Java history IDs are not promoted into invented navigation links.
- Explicit UNRANKED hides Elo/tier and says no Elo. Explicit RANKED with complete historical integers displays signed delta/tier; missing values stay “—”. Legacy participant values may display recorded before/after but do not become verified settlement or current Rank. The API does not expose the .NET `ratingEvidence`, own/opponent scores, forfeit/tie-break evidence or `matchDetailUrl`; those remain unavailable, not inferred.
- Java history timestamps are LocalDateTime without an offset. Preserve `recordedTime()` and stored fields; do not append Z or assert an unproven UTC conversion.
- Champion selection requires COMPLETED tournament, exactly one explicit `isFinal`, a COMPLETED non-third-place final, valid distinct entry/Team IDs, winnerEntryId matching an original side and its display name. Final identity is not derived from a localized “chung kết” name or from scores. Cancelled/ordinary completed matches never celebrate. Component session key includes viewer/tournament/final/winning Team. This presentation model is **not** a server-proven read adapter.

## Exact missing User bracket/result contract — owner approval required

Existing `/api/admin/tournaments/{id}/structure`, `/results`, `/matches/{match}/result-v2` and competition-results reads authenticate management/result authority. The User discovery `TournamentDiscoveryService.View` has metadata/competitionFormat only; it does not contain rounds, entries, linked matches, scores or final identity. This port does not reuse Admin reads for ordinary Users, infer fixtures from four approved teams, or construct projected matches without a proven generation contract.

Proposed separate read-only work: an authenticated, appropriately authorized `GET /api/tournaments/{id}/competition` projection, built from original START and committed RESULT evidence under one consistent read. Required response fields:

1. Tournament ID, status, effective competition kind, original START generation identity/read revision.
2. Official entries with **entryId distinct from domain teamId**, display names/logos, original-side identity.
3. Rounds with stable ID/number/name, GROUP or KNOCKOUT classification, group identity and fixture order.
4. Matches with string Match ID, fixture number, original home/away entry IDs, status, nullable explicit scores and authoritative winner entry ID, third-place flag.
5. Actual next-Match linkage/slot or source edges, and an explicit final Match ID/role verified against competition structure (including any persisted playoff final).
6. Authorized public scheduling display fields when supported; no management command capability implied.

Validate all IDs as decimal strings through Java long range, scope/uniqueness/linkage, receipt/generation consistency and completed winner identity before adapting to `CompetitionPresentation`. Four or more teams alone never authorize a knockout graph; round robin stays round robin. Until approved/implemented, the results navigation is presentation-only and shows a truthful unavailable state, not a working public result API. No unapproved backend source changes in this task.

## Dependencies and verification

Added only the five approved direct dependencies: `canvas-confetti ^1.9.4`, `three ^0.187.0`, `@react-three/fiber ^9.8.2`, `@react-three/drei ^10.7.9`, `@react-three/postprocessing ^3.2.2`. React/ReactDOM remain 19.3.0. npm install and dependency tree resolve without force/legacy-peer-deps. 57 transitive packages added; **no previously installed package version changed**. Do not replace this lockfile with .NET's lockfile.

Production build passes, including a separate lazy ChampionStageEffects chunk (~1.04 MB raw). Existing main chunk warning remains. npm audit reports eight advisories (4 moderate/3 high/1 critical) on existing tooling/router dependencies: cross-spawn, shadcn, zod, react-router/react-router-dom, minimatch, ts-morph/@ts-morph/common. Their versions existed unchanged at baseline; none of those eight advisory nodes was introduced by this port. No unrelated upgrade or audit-fix was run.

Focused Vitest groups: Rank 42 PASS; Tournament/bracket/celebration 51 PASS (includes five new presentation cases); Account/Team/history 77 PASS; modal/preview/competition follow-up 33 PASS; final invitation/Team checks 58 PASS; last invitation/modal adapters 19 PASS. These overlap and must not be summed. Tests use isolated UI fixtures/mocks, not live matches or database acceptance.

**Final verification, 2026-12-02:** `npm --prefix sporthub-user test -- --maxWorkers=2` → **685/685 PASS, 69/69 files, 0 failures/skips**, exit 0, 110.54s. Prior failures exposed the old 180px preview assertions and inline Season-detail expectations; updated tests open the actual new modal, still asserting archived reset values, not-enrolled distinction and no enrollment command. Invitation confirmation/double-submit assertions remain and pass with the new row presentation. No tests were disabled or removed. Production `npm --prefix sporthub-user run build -- --outDir ../.audit-local/net-ui-reference/review-dist` → exit 0; `git diff --check` → exit 0. Build/test output stays ignored. Backend suite was not rerun because Java source/tests/configuration were not changed. No new CI/Linux run or actual GPU/browser viewport PASS is claimed.

Browser access inventory reports **“The browser access host is unavailable”**. Native authenticated workflow/viewport screenshots were not collected; 1280/1366/1440/1920/820/390px and real GPU geometry remain owner review, not claimed PASS. Vitest verifies modal/portal/cleanup and responsive classes, not pixel-perfect runtime rendering. Local Vite is available at `http://127.0.0.1:5173/` with HTTP 200; no backend was started and no business POST was sent.

Owner review URLs: `/ranks`, `/leaderboard`, `/tournaments`, `/tournaments/{existing-id}`, `/my-teams`, `/admin/teams`, `/profile`, `/match-history`, `/profile/season-history`, `/change-password`. Real bracket/final celebration cannot be visually accepted against User APIs until the read contract above exists; fixture PASS is not E2E PASS.

All **49 historical SQL source files** retain their raw checkout SHA256 against the prior reviewed preservation manifest. Existing EOL policies were not altered; no SQL normalization performed. No Flyway/Seeder/database access, backend restart, result replay, Rank reset, Git stage/commit/push occurred. GO for owner review of implemented presentation; NO-GO for claiming full .NET parity or live User bracket/celebration acceptance while the stated gaps remain.

## Historical J2EE checkpoint inventory (before this port)

Inventory for the owner-approved visual development checkpoint. No .NET code was read or changed. This is not a production release or a claim of complete runtime E2E acceptance.

Paths below are relative to repository root. A container that imports API services is not a portable presentation component: adapt its authentication, DTOs, pagination, commands and error/recovery contracts when integrating another backend.

## Presentation components and assets

| Area | Exact paths | Notes |
|---|---|---|
| Shared image hover preview | `sporthub-user/src/components/shared/image-preview.jsx` | Base UI Popover portal, hover/focus/touch, viewport clamp; default image area 230px. |
| Player/avatar preview | `sporthub-user/src/components/shared/player-preview.jsx`, `sporthub-user/src/components/shared/avatar-preview.jsx`, `sporthub-user/src/components/auth/UserAvatar.jsx` | Default 180px for player/avatar; Admin Teams and admin membership explicitly request 230px. Do not substitute a Team logo for a player avatar. |
| Rank preview/badge | `sporthub-user/src/components/shared/rank-emblem.jsx`, `sporthub-user/src/components/shared/rank-emblem.css`, `sporthub-user/src/components/shared/rank-tier.jsx`, `sporthub-user/src/components/shared/rank-tier.css` | Rank preview 230px, unknown tier remains unknown. |
| Rank art/mapping | `sporthub-user/src/assets/ranks/`, `sporthub-user/src/services/rank-assets.js`, `sporthub-user/src/services/rank-appearance.js` | Ten PNG assets, Vietnamese labels, artwork bounds and tier appearance; never derive an authoritative tier from UI alone. |
| Private profile text preview | `sporthub-user/src/components/shared/private-text-preview.jsx` | Truncated username/email with full value in local popup; no new public profile endpoint. |
| Searchable Select | `sporthub-user/src/components/shared/searchable-select.jsx`, `sporthub-user/src/components/shared/sport-picker.jsx` | Uses existing Base UI Combobox; actual option IDs, search, keyboard and compact/hideLabel variants. |
| Team logo/input | `sporthub-user/src/components/teams/TeamLogo.jsx`, `sporthub-user/src/components/teams/TeamLogoPicker.jsx` | Logo preview 230px; image picker 96px, JPG/PNG/WEBP, 5MB, hidden native file input. |
| UI primitives/tokens | `sporthub-user/src/components/ui/`, `sporthub-user/src/index.css`, `sporthub-user/src/services/utils.js` | Button, Card, Dialog, Input, Textarea, Avatar, Badge, Tabs, Skeleton, Select; brand and dark-mode tokens. |

## Application containers: preserve business/API contracts

| Area | Exact paths | API/business dependency |
|---|---|---|
| Rank Leaderboard | `sporthub-user/src/user/pages/ranks.jsx`, `sporthub-user/src/user/components/rank-panel.jsx` | Current personal Rank, selected Season leaderboard and persisted final snapshots; pagination, loading/errors, no fabricated stats. |
| Personal Rank | `sporthub-user/src/user/components/profile-rank-view.jsx`, `sporthub-user/src/user/components/profile-rank-summary.jsx` | Current Rank read DTO; current cumulative stats remain distinct from Season stats. |
| Season selector/read | `sporthub-user/src/components/shared/season-picker.jsx`, `sporthub-user/src/components/shared/use-sport-season.js`, `sporthub-user/src/components/shared/season-ui.jsx` | Selected Sport scope, ACTIVE/CLOSING selection or latest Season; unavailable/ambiguous data stays explicit. |
| Personal Season history | `sporthub-user/src/user/pages/profile-history.jsx`, `sporthub-user/src/user/components/profile-season-history.jsx` | Persisted closed-Season snapshot; never substitute current Elo for archived Elo. |
| Account shell/Profile | `sporthub-user/src/user/components/account-layout.jsx`, `sporthub-user/src/user/components/account-sidebar.jsx`, `sporthub-user/src/user/pages/profile.jsx`, `sporthub-user/src/user/pages/change-password.jsx`, `sporthub-user/src/App.jsx` | Shared sidebar, route aliases, profile editing/authentication; `/account-links` redirects to `/profile`; Google login backend retained. |
| Match history | `sporthub-user/src/user/pages/match-history.jsx`, `sporthub-user/src/user/components/personal-match-history.jsx` | Actor-scoped committed history, Sport/Season/result filters, server pagination and recorded Elo; UNRANKED is not shown as Elo settlement. |
| My Teams/cards/forms/details | `sporthub-user/src/user/pages/my-teams.jsx`, `sporthub-user/src/components/teams/TeamMembershipCard.jsx` | Owner/joined/invited inventory, create/edit forms and management modal; authoritative save/readback and uncertain outcome handling. Team Card and create/edit forms are inline in `my-teams.jsx`. |
| Admin Teams/cards/details/edit | `sporthub-user/src/admin/pages/teams.jsx` | Global inventory, server owner/permissions, manager modal, current-page membership tabs. Cards/detail/edit forms are inline. |
| Admin create modal | `sporthub-user/src/admin/components/AdminTeamCreateDialog.jsx` | Select real owner, explicit persisted CREATE_TEAM + MANAGE_TEAMS authorization, upload/save/readback. |
| Membership/invitation modals | `sporthub-user/src/components/teams/TeamMembersPanel.jsx`, `sporthub-user/src/components/teams/TeamMembershipConfirm.jsx` | MembershipActionDialog is inline in TeamMembersPanel; actual membership versions/generations, command UUID, recovery; accepting an invitation stays affected-user-only. |

`sporthub-user/src/components/teams/TeamWorkspace.jsx` and `TeamInvitations.jsx` are older adapter-based components, not the authoritative new Admin/My Teams page composition. Do not confuse their blocked adapter with the live `teamMembershipService.js` path.

## Frontend services and J2EE read/write boundaries

| Area | Frontend paths | J2EE source/route |
|---|---|---|
| Rank | `sporthub-user/src/services/rankService.js`, `rankInitializationService.js`, `parity-adapters.js` | Existing Rank controllers; explicit catch-up contract, no UI-only Elo computation. |
| Season read/DTO scope | `sporthub-user/src/services/seasonService.js`, `profile-season.js`, `season-contract.js` | `sporthub-api/src/main/java/com/sporthub/controller/SeasonRankReadController.java`, `sporthub-api/src/main/java/com/sporthub/service/SeasonRankReadService.java`; `/api/ranks/sports/{sportId}/seasons`, `/current`, `/{seasonId}/leaderboard`, `/{seasonId}/me`. |
| Match history | `sporthub-user/src/services/rank-history-contract.js`, `matchHistoryService.js` | `sporthub-api/src/main/java/com/sporthub/controller/UserController.java`, `sporthub-api/src/main/java/com/sporthub/service/MatchHistoryService.java`, `sporthub-api/src/main/java/com/sporthub/repository/MatchParticipantRepository.java`; `/api/users/me/match-history`. |
| Team DTO/create/edit | `sporthub-user/src/services/teamService.js`, `adminTeamService.js` | `sporthub-api/src/main/java/com/sporthub/controller/TeamController.java`, `AdminTeamController.java`, `sporthub-api/src/main/java/com/sporthub/service/TeamService.java`, `sporthub-api/src/main/java/com/sporthub/dto/response/TeamResponse.java`. Owner avatar is a separate field. |
| Azure logo upload | `sporthub-user/src/services/teamLogoService.js` | POST `/api/teams/logo`; `sporthub-api/src/main/java/com/sporthub/service/TeamLogoImage.java`, existing `AzureBlobStorageService.java`; real Azure configuration is required, no credentials in UI/source. |
| Membership/authority | `sporthub-user/src/services/teamMembershipService.js`, `authz.js`, `authService.js` | `sporthub-api/src/main/java/com/sporthub/service/TeamMembershipReadService.java`, `sporthub-api/src/main/java/com/sporthubrank/persistence/JpaTeamMembershipWriter.java`, `sporthub-api/src/main/java/com/sporthub/domain/team/TeamMembershipPolicy.java`; server-derived actor and current persisted permission. |
| HTTP/errors | `sporthub-user/src/config/axiosClient.js` | Existing bearer authentication and errors. GET readiness is not write authorization. |

Dependency versions are in `sporthub-user/package.json` and frozen resolutions in `sporthub-user/package-lock.json`: React 19, React Router 7, Base UI, Lucide, Axios, Tailwind 4, class-variance-authority/clsx/tailwind-merge. Use repository Vite alias/config and original design tokens; do not copy secrets/configured OAuth or Azure values.

## Known limits

- This inventory and passing UI builds do not prove runtime API/Azure/E2E acceptance.
- Team disband remains disabled: no reviewed safe audit/receipt/dependency contract.
- Member/invitation API supplies a combined paginated total; Admin tabs filter the loaded page and do not claim separate global counts.
- Team metadata/create APIs do not have a durable command receipt ledger; preserve existing uncertain-outcome safeguards. Admin create lock is component-local, not durable across reload.
- Uploaded but unused logo blobs may remain; there is no safe owned-blob deletion contract. WEBP validation is structural, not a full codec decode.
- Season read integration does not activate unavailable legacy Season writers, Match/Result/Court writers or reset a Season.
- Prior Result/Elo/History demonstrations are distinct from this checkpoint. Complete live Reset Rank acceptance remains outstanding; never claim production readiness.


## Integration on feat/venue-court-schedule (2026-12-03)

The merge retains the current Admin tournament management route, Registration/START actions, tournament operation controls and the separate Match management workflow. The Results tab also presents the new authorized competition projection; detailed existing standings remain available below it. The Bracket component accepts both existing verified management structure reads and the new competition presentation model. Venue/Court, Open Play, contract payments and V15–V21 migration verification are preserved.

Verification: 111 backend tests and 81 focused frontend tests passed. Frontend build passed. The full frontend suite still has the previously identified 18 failures in TournamentDetailUX, SeasonWorkflowV2 and TournamentManagementPresentation (outdated display expectations); no validation guards were relaxed to address them.
