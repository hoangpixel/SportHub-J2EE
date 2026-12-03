> Current integrated backend setup is documented in [TEAM_SETUP_J2EE.md](TEAM_SETUP_J2EE.md). Select its V15 mode for Venue/Court integration. The V5 workflow below describes the earlier baseline.

# Local development: one MySQL account, Spring Boot + Flyway V1–V5

Use the existing local MySQL account (including root) only with the default **dev** profile and a developer-owned schema named sporthub_dev_<name> on localhost or 127.0.0.1. No extra MySQL account is required. Only application.properties and application-dev.properties are used; spring.profiles.default=dev remains.

## Configure once

Create a genuinely NEW empty database yourself in your private MySQL session, using utf8mb4 / utf8mb4_0900_ai_ci. Recommended server: MySQL 8.0.46 (minimum 8.0.16 for enforced CHECK constraints), strict SQL mode, InnoDB, foreign_key_checks=unique_checks=1. No database was accessed or created in this task.

Set these private variables in your shell/IDE or the existing ignored sporthub-api/.env; never commit or paste secrets:

- DB_URL: jdbc:mysql://localhost:3306/sporthub_dev_hoang?connectionTimeZone=UTC (use your own suffix).
- DB_USERNAME: your existing local account, for example root.
- DB_PASSWORD: your private local MySQL password, no repository default.
- JWT_SECRET: a private Base64 signing key compatible with JwtService, at least 256 bits.

Do not set spring.flyway.url/user/password or DEV_FLYWAY_* settings. Flyway uses the SAME application DataSource and credentials. Normal default dev startup loads the original DB_URL, DB_USERNAME, DB_PASSWORD, JWT_SECRET/JWT_EXPIRATION, AZURE_STORAGE_CONNECTION_STRING/AZURE_STORAGE_CONTAINER, GOOGLE_CLIENT_ID, MAIL_USERNAME/MAIL_APP_PASSWORD, PASSWORD_RESET_ENABLED/PASSWORD_RESET_HMAC_SECRET, SUPPORT_EMAIL_ENABLED and DEMO_ACCOUNTS_ENABLED/DEMO_DEFAULT_PASSWORD and DEVELOPMENT_DEMO_SHARED_PASSWORD from the existing .env in the sporthub-api working directory, as lowest-precedence defaults. Explicit OS variables, JVM properties and command-line settings override them. Production, mixed profiles, local-e2e and explicit owner migration-consent startup do not load .env. The file cannot select profiles, grant rollout approval or override migration settings. No profile variable is needed. Mixing dev with another profile fails closed.

From sporthub-api, run later when local execution is authorized:

~~~powershell
.\mvnw.cmd spring-boot:run
~~~

## Startup rules

| Target state | Behavior |
|---|---|
| Fresh schema, no tables/views/triggers/routines/events or history | Apply exactly V1–V5, validate history, verify Membership schema, then insert missing defaults |
| Exact successful V1–V5 and matching checksums | Validate only; no migrate call; verify schema and seed only missing defaults |
| Exact V1–V4 | Reject unless DEV_V5_UPGRADE_APPROVED=true is explicitly provided |
| Unknown populated/partial/failed/foreign history, checksum drift | Reject; never clean/repair/baseline/outOfOrder/automatic retry |

Remove upgrade consent after a separately authorized upgrade. The owner database sporthub_demo_acceptance_2026 and existing application schemas are rejected by normal dev and still require their separate approval path. Production cannot use this local root exception.

## Privileges and integrity

The existing account must have SELECT/INSERT/UPDATE/DELETE/SHOW VIEW, plus CREATE/ALTER/INDEX/REFERENCES/TRIGGER/CREATE VIEW for fresh or approved V4 upgrade. Local root global privileges are accepted ONLY after dev/loopback/schema/actual connection identity checks. No code changes MySQL accounts, grants or global settings. A trigger-creation privilege error is a STOP, not permission to alter server settings automatically.

With this shared-account workflow, the metadata view definer must equal CURRENT_USER(). Root definer is permitted only through the guarded dev verifier. History/source hashes, Membership columns, FK/UNIQUE/CHECK constraints, immutable audit and no-delete triggers, and exact metadata-view definition remain mandatory. Runtime root is NOT a production least-privilege design. Outside guarded dev, the restricted identity/definer/grant rules remain unchanged.

## Defaults and optional demos

RoleSeeder/PermissionSeeder, the existing DevelopmentSeeder sports helper, and TimeSlotSeeder insert missing defaults only. Existing role permissions, accounts/passwords and application records are not overwritten. Demo accounts are OFF by default. Set DEMO_ACCOUNTS_ENABLED=true and a private DEVELOPMENT_DEMO_SHARED_PASSWORD in the existing ignored .env. Normal dev startup delegates to the EXISTING 23-account seeder at order4, after base data (order1) and time slots (order3). No separate approval variable or command is needed. It creates user01–user20 (USER), admin01 (ADMIN), owner01 (OWNER), staff01 (STAFF), retaining original @example.com emails/full names. Password policy remains the existing public registration policy (minimum 8 characters) plus the BCrypt 72-byte UTF-8 bound. Existing compatible users/hashes/roles/profiles are preserved; conflicting identities stop without overwrite. The legacy four-account DemoAccountSeeder is no longer component-scanned, so it cannot run alongside the 23-account path in normal startup. DEMO_DEFAULT_PASSWORD remains a recognized legacy variable but is not the shared password used by these 23 accounts. Automatic execution rejects the owner database, non-dev/mixed profiles and non-local targets; the same reused writer now rejects owner/demo schemas as well.

Membership becomes available only after real schema/mapping/verifier checks pass. Owner/self authorization and durable invitation/audit behavior are unchanged. Season, Elo reset and tournament registration are not activated.

## Acceptance still required

No MySQL, migration, startup, seeder or browser execution occurred in this source task. After a separately authorized startup, test login → create team → invite exact email → accept → refresh actual ACTIVE member list, then decline/cancel/leave/remove. Offline mocks cannot prove real commits or MySQL trigger behavior.

V5 SHA256 remains 03f858bf51add8f645370f9442f5e60150b4df230fa80191d7fa08734813b1e4. V1–V5 SQL bytes were not changed for this task. If an older different V5 checksum was deployed, STOP; never repair history to match. Rank/Season V5–V11 drafts are an alternative lineage and must not be loaded.
