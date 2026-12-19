# Membership REST contract — Phase 2 (2026-11-28)

Phase 3 update: all six HTTP routes below are REGISTERED, including trailing-slash aliases.
Authenticated valid requests receive sanitized HTTP 503 while runtime is blocked; no writer is resolved.
V10/V11 remain
READY-FOR-REVIEW and NON-DEPLOYABLE. Membership runtime stays disabled by default;
both membership flags still fail closed pending approved schema/runtime verification.

## Registered routes (runtime remains blocked)

Six POST routes under `/api/teams/{teamId}/memberships/{userId}`:
`/invite`, `/accept`, `/decline`, `/cancel`, `/leave`, `/remove`.
The server route selects INVITE, ACCEPT, DECLINE, CANCEL, LEAVE or REMOVE;
the body never selects operation, actor, owner, grants, teamId or userId.

Request: `TeamMembershipCommandRequest(commandId, invitationGeneration, expectedVersion, reason)`.
Canonical lowercase UUID is required. Both preconditions are required nonnegative longs;
zero remains valid transport input for initial invitation, while the policy decides each
legal state transition. Reason is optional except REMOVE, nonblank when present, valid
UTF-16 and at most 500 Unicode code points. No trimming or case normalization occurs.
Unknown JSON fields are rejected, including with Boot's permissive unknown-field setting.

## Controller contract (offline HTTP evidence only; no MySQL acceptance)

- Require an authenticated, enabled `CustomUserDetails` with positive ID. Do not accept
  actor IDs or use ADMIN/JWT authorities as owner/self proof. The existing writer reads
  server security context and rechecks persisted ACTIVE actor and current owner/self.
- Use `request.toCommand(serverOperation, teamId, userId)` and the existing writer.
  Return its unchanged `JpaTeamMembershipWriter.Receipt` after `execute()` returns;
  no controller transaction, synthetic receipt, retry flag or precommit success.
- Proposed success status: 200 for all commands, including exact retries. Receipt has
  no reliable create-versus-retry flag; do not invent a 201 distinction. Same UUID/payload
  retains original audit receipt; changed payload and stale state remain conflicts.
- Proposed errors: 400 invalid JSON/DTO/scope; 401 missing/invalid principal; 403
  persisted authorization denial; 404 absent Team/user; 409 state/command/constraint
  conflict; 503 unavailable runtime/schema/deadlock/lock timeout; 500 other persistence
  failure. Use fixed public error codes and existing ErrorResponse shape; never expose
  SQL, exception chains, credentials or raw internal messages. Do not change shared advice.
- Authenticate before resolving writer or persistence dependencies. Disabled/unapproved
  runtime returns 503 through the registered Membership-scoped error handler. Both flags=true
  still cannot bypass the unchanged V10/V11 guard. There is no operational membership mutation.

## Remaining gates

The post-VARCHAR-remediation MySQL membership scenarios have not run. Isolated DDL
success is not runtime approval. A reviewed V10/V11 deployment manifest, read-only
schema/privilege verifier, shared-unit compatibility and an approved evolution of the
Season V1-V9-only history guard are required before enabling registered controller mutations.
No alternate JPA unit, schema fallback, permission provisioning or migration promotion.
Phase 3 scoped HTTP/security/error tests exist, with explicit MOCK success/delegation coverage.
Separately approved HTTP-to-MySQL acceptance remains pending. Offline tests do not prove
persisted authorization, transaction commit or durable idempotency.
