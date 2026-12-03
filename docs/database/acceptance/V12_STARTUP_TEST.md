# Explicit local V12 startup test (source promotion, not production rollout)

V12 runtime source is byte-identical to the reviewed candidate:
`sporthub-api/src/main/resources/db/migration/V12__unranked_match_workflow.sql`
SHA256 `dbec84379c95e16639522e35dd4f6529e74a795d404c9440d0ecbd604f8a91da`.

This is a new owner-authorized way to test a **fresh** local schema through the actual Spring Boot Flyway initializer. MySQL acceptance has not passed; a successful startup is not24/24 acceptance or complete Match/Result readiness. Do not point any of these commands at the existing ID3 database. No database is created by the code.

## Owner provisioning prerequisites

Create a new exclusively reserved empty schema named **sporthub_dev_v12_startup_test**, utf8mb4 / utf8mb4_0900_ai_ci. Existing tables, views, triggers, routines, events or partial/history installations reject. Owner attests freshness/reservation; code cannot prove a schema name has never existed in the past.

Use a dedicated non-root account, for example `v12_startup@localhost`. It must have only literal-schema privileges for this test database, without GRANT OPTION, global powers, roles or grants on other application databases. Schema-scoped ALL PRIVILEGES is the simplest complete metadata/migration grant; the privilege guard also supports the reviewed explicit set. With partial_revokes=0, use escaped underscores in the schema grant:

```text
`sporthub\_dev\_v12\_startup\_test`.*
```

The same configured DataSource/account is used by the one Boot Flyway and JPA in this isolated test; never substitute root or application credentials. Provision the private password separately; do not put it into SQL files, command-line arguments, reports or source control.

MySQL8.0.46, loopback host only. Choose the actual port of this test server (example3307 below; no automatic fallback). Trigger prerequisites must already hold: log_bin=0 OR log_bin_trust_function_creators=1. No GLOBAL setting is changed by this mode; do not grant SUPER to bypass it. CURRENT_ROLE()=NONE, no mandatory roles, partial_revokes0, strict SQL mode, FK/unique checks1 and exact charset/collation are verified. Missing privileges/trigger prerequisites stop before DDL; real SQL failures retain sanitized SQLState/version/type diagnostics.

## Exact first-start PowerShell command

Preferred copy/paste command from repository root (the script performs the full private-input setup below, invokes the same mvn spring-boot:run and restores the caller's environment afterward):

```powershell
& .\tools\v12-startup\Start-V12StartupTest.ps1 -Port 3307 -Username v12_startup
```

The script prompts privately for the dedicated account password. It does not provision a database, probe/start a MySQL server or retry startup. Port is mandatory; select only the already provisioned approved local listener. The schema is fixed and cannot be overridden. Root is rejected before prompting.

From the repository root, after owner provisioning and approval, run the following. The URL is explicit and points only to the fixed new schema. Change **only3307** if the independently selected local test listener differs. The encoded UTC offset and force=true establish session UTC; actual migration sessions are still verified, never assumed.

```powershell
Set-Location .\sporthub-api
$env:LOCAL_V12_STARTUP_TEST = 'true'
$env:DB_AUTO_MIGRATE_V11 = 'false'
$env:LOCAL_V11_WORKFLOW_ENABLED = 'false'
$env:DEMO_ACCOUNTS_ENABLED = 'false'
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3307/sporthub_dev_v12_startup_test?connectionTimeZone=%2B00%3A00&forceConnectionTimeZoneToSession=true&useSSL=false&allowPublicKeyRetrieval=true'
$env:DB_USERNAME = 'v12_startup'
$privatePassword = Read-Host 'Private password for the dedicated V12 test account' -AsSecureString
$privatePointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($privatePassword)
try {
    $env:DB_PASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($privatePointer)
    # Private ephemeral authentication key for this empty startup-only sandbox.
    $jwtBytes = New-Object byte[] 32
    $jwtRng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $jwtRng.GetBytes($jwtBytes) } finally { $jwtRng.Dispose() }
    $env:JWT_SECRET = [Convert]::ToBase64String($jwtBytes)
    mvn spring-boot:run '-Dspring-boot.run.arguments=--spring.profiles.active=dev --spring.flyway.target=12 --sporthub.team.membership.enabled=false --sporthub.team.membership.rollout-approved=false --sporthub.workflow.v2.local-v11-enabled=false --sporthub.tournament.start.local-v11-enabled=false --sporthub.workflow.v2.enabled=false --sporthub.workflow.v2.rollout-approved=false --sporthub.tournament.start.rollout-approved=false --sporthub.tournament.results.enabled=false --sporthub.tournament.results.rollout-approved=false --sporthub.tournament.registration.enabled=false --sporthub.rank.seasons.enabled=false --sporthub.rank.seasons.rollout-approved=false --sporthub.development-demo.enabled=false --app.demo-accounts.enabled=false --azure.storage.connection-string= --security.password-reset.enabled=false --notifications.support-email.enabled=false'
} finally {
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($privatePointer)
    $privatePassword.Dispose()
    Remove-Item Env:DB_PASSWORD -ErrorAction SilentlyContinue
    Remove-Item Env:JWT_SECRET -ErrorAction SilentlyContinue
}
```

These commands were **not executed** during implementation. Password/key never appear in Maven arguments. Do not paste private values into a shared terminal/transcript or commit environment files. This mode skips the application's dotenv loader; the explicit environment is required. Other independent backend prerequisites (for example an available HTTP port8080) still apply. Cloud storage is intentionally unset for startup testing, and no demo account is created. No login/business E2E success is implied.

## What the initializer does

1. Validate dev-only mode, fixed schema/non-root URL/user, mutually exclusive migration flags, SQL initialization OFF and all listed writers/seeders OFF **before migration selection**.
2. Authenticate all twelve repository SQL resources. Default legacy/V11 selection receives only its original prefix, never V12.
3. Verify actual connection URL/catalog, MySQL version/UUID/port/principal, UTC/session safety, literal schema-scoped privileges and complete object visibility.
4. Accept only empty history with zero objects, or a complete authenticated12-version installation for validate-only restart. Existing V1–V11/partial schemas are deliberately rejected in this fresh-test mode; it is not an upgrade path for existing application databases.
5. For empty schema, invoke the **same Boot Flyway instance/DataSource/history once**, target12. It executes V1–V11 in order. Immediately BEFORE V12 SQL, the guarded callback requires the ordered1–11 sequence and full installed V11 history/schema verification using that exact Flyway JDBC connection. Only then may V12 execute. Require exactly12 applied migrations, full V12 history/schema verification and validation afterward. The callback also verifies actual connection identity/session before every SQL migration. No second engine or mutation of Flyway's defensive configuration copy is used.
6. Continue normal JPA/Hibernate validation and HTTP startup. No readiness token or Match/Result/Court writer is registered by schema installation. Default DatabaseSeeder/TimeSlotSeeder beans are excluded in this mode; demo seeders remain OFF.

If all12 are already installed correctly, only full V12 verification/Flyway validation runs; nothing migrates again. A failure at any migration or verification phase stops startup, with **no automatic retry, repair, clean, baseline or history edits**. MySQL DDL is not fully transactional. A partial version set is rejected on a later start; do not rerun against it to force completion. Retain sanitized diagnostics/history and seek owner review. A finished12-version schema with unrelated startup failure may be validated again after the independent startup issue is resolved.

## Modes kept separate

- `DB_AUTO_MIGRATE_V11=true`: unchanged V1–V11 scope; promoted V12 cannot enter its ResourceProvider. Do not combine with LOCAL_V12_STARTUP_TEST.
- Default guarded startup and accepted-ten validation-only: unchanged prefixes/authority.
- Reserved production V12 upgrade operation: still blocked. LOCAL_V12_STARTUP_TEST does not authorize the ID3 database or runtime writers.
- Manual/Docker acceptance remains separate; its source scanners now authenticate the full repository12 inventory before explicitly constructing their historical11/9 prefixes. No acceptance scope is expanded by promotion.
