# SportHub J2EE UI handoff inventory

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
