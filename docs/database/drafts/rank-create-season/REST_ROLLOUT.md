# J7H.2 offline REST/wiring source — runtime NOT enabled

The five POST routes use `/api/rank-seasons`, following the .NET controllers at
`5e9a1c6c8dd62fc5811cccc36d9b50bb4f12b032`. The response is the existing Java
`Receipt(seasonId, sportId, status, version, changed, auditId)` after commit.
Create returns 201 with Location when changed, 200 for an exact retry. Other commands return 200.
No GET resource/admin reader, preview, scheduler, Rank-create POST or `/complete` operation is added.
Each of the five POST operations supports both its canonical path and an explicit trailing-slash
alias. No global MVC matching or global error handling is changed.

| POST | JSON fields |
|---|---|
| `/api/rank-seasons` | positive `sportId`, positive `seasonNumber`, `name` (1–150), UTC `startAt`, `endAt` |
| `/{seasonId}/activate` | optional positive `expectedVersion` |
| `/{seasonId}/close` | optional positive `expectedVersion` |
| `/{seasonId}/finalize` | positive `expectedVersion`, 64-hex `expectedEvidenceFingerprint`, exact `confirmation: FINALIZE_SEASON_V1` |
| `/{seasonId}/void` | positive `expectedVersion`, 64-hex `expectedEvidenceFingerprint`, nonblank `reason` (up to 500) |

Only authenticated `CustomUserDetails.id` supplies the actor. Supplied actor IDs/grants are never
used. After the disabled-feature gate, a short READ_COMMITTED transaction reuses the existing
persisted ACTIVE-user/grant queries BEFORE any Season lookup or lifecycle writer invocation. It
holds no Season/Rank locks and ends before the owning writer transaction starts. Unauthorized
existing and nonexistent Season IDs both return 403. The writer still rechecks grants under its
own transaction, so a grant revoked after the precheck cannot authorize a later write:
MANAGE_RANK_SEASONS for Create/Activate/Close/VOID, separate FINALIZE_RANK_SEASONS for Finalize.
ADMIN/JWT authority expansion is not sufficient. No grant or role is created by this feature.
Missing grants return 403, invalid inputs 400, missing Season 404, conflicts/NotReady evidence 409,
missing schema 503. Lock timeout/deadlock return 503 without automatic retry; unexpected persistence
failures return 500. Existing global Auth/Support handling is unchanged.

Java boundary differences retained deliberately: strict microsecond Create input; stronger CLOSING
retry integrity; VOID requires the Java writer's accepted version and fingerprint. C/WALKOVER is
unsupported. Java evidence hashes are not interchangeable with .NET JSON fingerprints. An approved
Java evidence preview/read workflow is still required to obtain the acknowledgement fingerprint;
this patch does not invent it or expose a mock preview.

## Disabled defaults and rollout prerequisites

Neither `sporthub.rank.seasons.enabled` nor `sporthub.rank.seasons.rollout-approved` is set by this
patch. Without enabled=true, authenticated commands return 503 SEASON_RUNTIME_NOT_READY before
resolving persistence. No Season repositories, extra entity scanning, precheck adapter,
runner, writer or Match coordinator is installed. The HTTP boundary uses optional bean providers,
so normal startup needs only its prior schema. No migration strategy, location or application
properties are changed.

Enabling is a separately approved rollout, not part of J7H.2. The enabled configuration also requires
rollout-approved=true, the existing shared JpaTransactionManager/datasource/unit, UTC JDBC mapping,
all six Season entity mappings, exact successful pinned V1–V9 Flyway history, Match provenance
columns and the production JdbcTournamentRosterGateway/roster columns.
These are read-only startup checks, never schema installation or fallback to empty inventories.
No HibernatePropertiesCustomizer is registered: neither an absent JDBC timezone nor an existing
value is overwritten. The UTC prerequisite only reads the shared configuration and fails closed if
it is unsupported. Compatibility of the shared unit's timezone with legacy LocalDateTime fields,
including scheduled Match timestamps, requires a separately approved rollout; this patch performs
no conversion, mapping change or migration for those fields.
The migration account must verify all seven immutable/proof triggers during approved rollout;
runtime startup does not demand TRIGGER privileges or claim to certify those privileges.

**Current blocker:** V1–V9 do not supply `tournament_team_members`. Production roster semantics,
schema promotion, approved target/runtime account and no-DELETE privileges require separate owner
review. Presence of roster columns is a dependency check, not proof of the roster's business data.
V5–V9 remain READY-FOR-REVIEW drafts. Root acceptance does not prove runtime privilege safety.

One configuration explicitly installs the coordinator on the actual Match service target and shares
that target's exact EntityManager proxy with the runner and evidence writer. Optional coordinator
autowiring is replaced with this explicit installation to avoid a circular dependency. Accessors must
remain proxyable: final methods on a CGLIB proxy can read its uninitialized fields. All local
START/COMPLETE mutation paths found in MatchLifecycleService route through the installed coordinator;
external/manual writers and multi-instance rollout coverage still require deployment acceptance.

Offline controller mocks and metadata stubs do not prove HTTP-to-MySQL acceptance. J7G/J7H.1 database
evidence remains separate. Do not enable production wiring, promote migrations or run a backend as
part of this patch's offline verification.
