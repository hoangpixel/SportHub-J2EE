# J7H.2 offline REST/wiring source — runtime NOT enabled

The five POST routes use `/api/rank-seasons`, following the .NET controllers at
`5e9a1c6c8dd62fc5811cccc36d9b50bb4f12b032`. The response is the existing Java
`Receipt(seasonId, sportId, status, version, changed, auditId)` after commit.
Create returns 201 with Location when changed, 200 for an exact retry. Other commands return 200.
At J7H.2, no GET resource/admin reader, preview, scheduler, Rank-create POST or `/complete` operation was added. See J7I.2A below for the subsequent preview-only addition.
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

## J7I.1 enabled-context smoke evidence — 2026-11-28

`SeasonEnabledContextSmokeTest` now creates an actual isolated Spring context using the production
Season configuration. Spring, rather than direct calls to bean factory methods, initializes the
Hibernate EntityManagerFactory, all 28 discovered Spring Data JPA repositories, the single shared
JpaTransactionManager, real Match/Rank/history services, Season store/writer, persisted-grant
precheck, prerequisite guard and Match coordinator. Assertions inspect the real mapping metadata,
repository proxies and shared object identities, including the coordinator on the proxied Match
target. The production EntityScan registration supplies the mapping packages.

Only three exact prerequisite metadata reads have fixture results: successful pinned V1–V9
history, roster column count and Match provenance column count. The production guard is not
replaced. These results isolate bean construction; they do **not** certify any deployed schema or
production roster. The fixture rejects other query/update/batch/execute operations; the known LOW `JdbcTemplate.call(...)` tripwire coverage gap remains deferred. The throwing DataSource remains the zero-connection boundary.

Both DataSource.getConnection overloads always throw and count attempts. All three smoke cases
observed zero attempts, including context destruction. The test factory disables JDBC metadata
access, schema create/update/validation and script generation; no Flyway bean is created. No
application main method, server, seeder, lifecycle command or database transaction is invoked.
Feature/rollout flags and JDBC timezone values are test-context fixtures only, never runtime changes.

Verification: test-compile exit 0; three smoke tests plus seven existing configuration tests PASS
(10 tests, zero failures/errors/skipped, Maven exit 0). Positive context construction succeeds.
Missing roster metadata fails with `Production roster/provenance dependencies unavailable`;
unsupported timezone fails with `Season UTC JDBC mapping required`. Negative cases require the
specific prerequisite cause, preserve the shared timezone and existing scheduled Match mappings,
and cannot pass on an unrelated bootstrap exception. Evidence is under
`.audit-local/j7i1-offline-c2a16c8a9c8c40aa9e15f73043105fd7`.

The prior positive Spring construction coverage gap is addressed only for this zero-JDBC Season
graph. This does not prove database transactions, SQL execution, runtime grants, real roster data,
the full application bootstrap, HTTP-to-MySQL or Swagger acceptance. J7H.2's 126-test offline
evidence and J7H.1-DB's 22-test MySQL evidence remain separate and are not rerun here.

Runtime remains disabled by default. Before activation, owner approval is still needed for shared
timezone compatibility with legacy data, the production roster schema/semantics, grant provisioning
and verification (including separate FINALIZE_RANK_SEASONS), runtime account privileges and migration
deployment. The Finalize/VOID fingerprint REST workflow remains missing. V5–V9 remain drafts;
neither this smoke test nor its fixture metadata authorizes deployment or feature activation.


## J7I.2A terminal evidence preview REST — 2026-11-28

The missing fingerprint workflow described above is now implemented offline via two authenticated
GET routes, each with an explicit trailing-slash alias:

| GET | Required current persisted grant |
|---|---|
| `/api/rank-seasons/{seasonId}/finalize-preview` | `FINALIZE_RANK_SEASONS` |
| `/api/rank-seasons/{seasonId}/void-preview` | `MANAGE_RANK_SEASONS` |

The server principal supplies the actor. The default-disabled gate and persisted authorization
precheck run before Season lookup; ADMIN/JWT authority strings cannot substitute for either grant.
The existing writer then rechecks authorization before and after computing evidence. Its existing
CLOSING/proof/complete-baseline checks are unchanged. Unauthorized existing and absent IDs both
return 403; an authorized absent ID returns 404.

A VERIFIED response contains `operation` (FINALIZE or VOID), `sportId`, `seasonId`, `expectedVersion`,
`evidenceStatus`, `expectedEvidenceFingerprint`, and `classification` (VOID A/B when available,
otherwise null). Scope, version, fingerprint and classification come from one writer preview result.
The controller neither queries another version nor implements hashing. UNKNOWN/BLOCKED return 409;
MISSING returns 503, without a usable fingerprint. Existing typed conflicts, schema failures,
authentication and input errors retain their existing HTTP mappings; unexpected errors remain errors.
Preview handlers set `Cache-Control: no-store` before persistence, including mapped errors; Spring
Security supplies no-store headers for authentication rejection. MVC validation can reject before
handler entry and retains the existing security cache policy.

Workflow: GET the appropriate preview, retain its exact version/fingerprint, then POST Finalize with
`confirmation: FINALIZE_SEASON_V1`, or POST VOID with the required reason. POST still revalidates
state, authorization, version, fingerprint and all command-specific requirements. Concurrent Match
or lifecycle changes can invalidate the preview even without a version change: obtain a new preview
after a rejected initial command. For a retry of an already committed command, retain the original
accepted command identity, version, fingerprint, confirmation/reason; do not request a new preview
of CLOSED/VOIDED state. Exact-command retry semantics are unchanged.

Preview reuses the writer's own READ_COMMITTED Sport/Season/Rank locking transaction, with no
controller transaction or read-only annotation. No business mutation, reset or audit is requested.
Locks are released before HTTP response delivery: this is no reservation or readiness guarantee.
A VERIFIED completion fingerprint does not guarantee that every additional Finalize condition will
pass. No `readyToFinalize` flag is returned. The existing versioned, length-prefixed Java SHA256
encoding is not byte-identical to .NET JSON serialization; clients must use this Java preview hash.

Focused MockMvc tests exercise actual route/security/error dispatch with mocked writer, repository
and grant precheck. They prove HTTP delegation and absence of mutation calls, not actual database
non-mutation, locking, transaction commit or concurrent behavior. Prior J7I.1 10/10, J7H.2 126/126
and J7H.1-DB 22/22 evidence remains separate; no MySQL acceptance is rerun here.

Production roster schema/semantics, shared UTC compatibility with legacy LocalDateTime data, runtime
grant provisioning (including separate finalize permission), no-DELETE/runtime privileges and schema
rollout still require owner approval and verification. V5–V9 remain READY-FOR-REVIEW drafts; runtime
flags remain disabled by default. Swagger and full HTTP-to-MySQL acceptance remain unverified.
The J7I.1 LOW JdbcTemplate.call(...) tripwire coverage gap is recorded, not changed in this patch.
