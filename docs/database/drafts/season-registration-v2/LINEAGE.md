# Season / Registration V2 — OFFLINE CANDIDATES ONLY

Status: READY-FOR-REVIEW, NON-DEPLOYABLE. No execution or runtime approval is supplied by these documents or Java helpers.

## Mutually exclusive lineage

Current runtime remains exactly V1–V7. Proposed successor: current V1–V7 → V8__season_enrollment_workflow.sql → V9__registration_approval_workflow.sql.

The READY-FOR-REVIEW suffix is removed only in a separately approved future promotion. These two files REPLACE the earlier compatibility/freeze-at-SUBMIT proposals for version allocation; they must never be installed alongside those proposals. Historical SQL and its original fingerprints remain byte-identical. An installation containing an older V8/V9 is UNKNOWN to V2 and must stop for reconciliation. No baseline, repair, outOfOrder, second history or silent adoption is supported.

Pinned canonical UTF-8 LF bytes:

- V8: b2121ac10b673d9b01f411c08c1d02b5a07673df78d12edd5f7c80752fc402d2
- V9: aa08a7e790ea90dd7f734f33d5aa27491dde16674ea7961733e765929700a051

## Contract

- SUBMIT creates PENDING nomination revision 1; no capacity or frozen roster. AMEND appends a new immutable nomination revision and increments the request version.
- APPROVE consumes capacity under Sport/Tournament locks and captures current verified Membership generation/consent. Ranked captures existing Rank plus immutable enrollment; unranked stores NULL Rank/enrollment/rating/tier. No Rank is created by registration.
- REJECT retains its meaningful reason, original submission and typed immutable command audit.
- Registration ID is the new request ID, NOT tournament_teams.id or teams.id. Existing/manual tournament_teams entries are quarantined; the future Start milestone must explicitly consume V2 approved evidence. No legacy entries are silently certified or rewritten.
- Freeze/audit/mutation/receipt are in one owning transaction. CAPTURING is not a successful receipt; the application must not commit until FROZEN plus command audit has been read back and verified. SQL is not a deferred commit constraint.
- Binding is selected server-side at new Tournament CREATE and persisted in the same transaction. Dates cover complete UTC days, inclusive LocalDate end transformed to next UTC midnight; that full interval must fit within Season [start,end). No manual Season IDs or silent reassignment.
- Application and SQL reject metadata changes/cancellation that would abandon submitted V2 registrations. Withdrawal/cancellation of a registration is outside this contract.
- Registration closing has a separate append-only command stream; it prevents further SUBMIT/AMEND, not review of existing nominations. It does not execute Start Tournament.

## Command identity and receipt

Separate namespaces: SEASON_LIFECYCLE_V2, registration SEASON_REGISTRATION_V2, and its tournament-closure stream. UUIDs are canonical lowercase v4, unique within their command stream across actors/aggregates. A registration command identity cannot change operation, actor, payload or aggregate. A closure UUID is not interpreted as a registration or Season command.

Fingerprint encoding is UTF-8 decimal byte-length + ':' + each ordered value, SHA-256 uppercase. Registration fields: protocol, operation, persisted actor ID, Tournament ID, Sport ID, bound Season ID, route target ID, submit-only Team ID (zero on review), expected version, nominee count, sorted unique nominee IDs, normalized rejection reason (empty for absent). No timestamp, Rank, grant or client hash is trusted.

Registration receipt auditId is the original UUID identity of the durable command/audit row, not its internal auto-increment key. registrationId identifies the request. Season receipts use the generated lifecycle audit ID. Exact retries load the original JSON and verify the contiguous audit history, nomination revision and (for APPROVE) full frozen evidence, digest and historical V5 consent. They do not recapture or consume capacity again. Current persisted actor/owner/organizer/grant authorization is checked before reconciliation.

## Enforcement boundary

Database: composite identities/FKs, uniqueness, basic status/version shape, immutable nomination/player/audit rows, capture-only insertion and one-time freeze, retained evidence and immutable binding interval. Application owning transaction: persisted grants, full Season history, exact V5 audit fingerprints, full Rank/enrollment policy, capacity serialization, exact nominee/digest/read-back, contiguous command history and commit-before-success.

The V8 nullable Match provenance columns are metadata prerequisites for the existing strict evidence reader. No legacy Match is backfilled; NULL provenance remains unverified. No Match command, result, finalization or reset implementation is added.

## Remaining activation gate

The offline source/history helper is NOT an installed-schema verifier. Existing Membership/Tournament/Season runtime manifests and guards remain unchanged and do not accept this replacement lineage. No writer, account-enrollment hook or Tournament-binding hook is automatically registered. /api/workflows/v2/capabilities returns available=false; mutation/read routes return 503 with absent providers.

Before any runtime composition: independently review/pin this lineage; implement and review read-only V2 metadata verification preserving V5/V6/V7 capability checks; verify same EMF/DataSource/JpaTransactionManager, narrow repository registration and the actual same-unit coordinated Match evidence path; obtain separate MySQL acceptance/promotion/activation approval. No existing flag certifies these candidates.

## APPROVE-time official entries (offline owner-approved extension)
APPROVE atomically creates a generated tournament_teams entry plus one-to-one immutable tournament_official_entries mapping and OFFICIAL_ENTRY_V1 durable receipt. Exact retries reconcile only; missing/corrupt mappings conflict and are never recreated. Mapping binds exact APPROVE command, scope, version and frozen fingerprint. Existing legacy entries remain quarantined. Runtime remains OFF and NON-DEPLOYABLE pending MySQL acceptance/promotion.
