# Shared Spring Batch — Account and Sport Integration

Branch: `feat/spring-batch-accounts`, baseline `0a88b3a3eae2f416965ca70fcd80f73b076dc974`.
Spring Boot 3.2.5 manages Spring Batch **5.1.1**. The dependency is not independently version-overridden.

## Normal Development startup (current contract)

Run from sporthub-api with the existing private .env:

~~~powershell
mvn spring-boot:run
~~~

SporthubApiApplication.developmentStartupDefaults supplies the existing guarded V13 bootstrap and team runtime defaults plus sporthub.batch.enabled=true for ordinary dev startup. No additional Batch argument or migration-selection variables are required. These are low-precedence entrypoint defaults, not a new engine or approval bypass. Explicit CLI/JVM/OS/ConfigData overrides retain precedence; Spring test contexts do not invoke main and retain their isolated test configuration. The actual dotenv loader/allowlist and credential precedence remain unchanged.

Profile dev alone, exact loopback JDBC target, selected schema identity, real session UTC, schema-scoped grants, full source/history/checksum/schema verification and the one existing DataSource/EMF/JpaTransactionManager remain mandatory. No database name or server UUID is hardcoded by this default. Production/mixed profiles never receive these defaults; production migration remains separately guarded and demo seeding remains dev-only and explicit.

| Existing target | Guarded behavior |
|---|---|
| Empty, no objects/history | Install selected V1-V15 once in order |
| Authentic complete V14 | Verify V14 metadata/history, apply only V15, then verify V15 |
| Authentic complete V15 | Verify + Flyway validate only; no migrate or Job replay |
| Partial/failed/unknown/changed history or drift | Stop without retry/repair/clean/baseline |

The existing authentic V13 forward path remains supported. Prefix checks are never bypassed. All 49 historical SQL plus corrected V15 remain byte-identical. V15 raw SHA256 f786dd2955dafdef8f9c1f9ef1536c00493b3477e9dab1d12430e647f97eefeb, Flyway checksum 614510414. Its source remains db/batch and is selected exactly once by the existing provider, never duplicated in default scanner locations.

Legacy/testing operations explicitly selecting fresh-V11/local-V11/V12/accepted-ten/Rank demo/target versions keep their original bounded selection. DB_AUTO_MIGRATE_V13=false selects the earlier guarded path; TEAM_RANK_RUNTIME_ENABLED=false avoids default Batch composition. An explicit --sporthub.batch.enabled=false with the V13 bootstrap retains V14 selection; a V15 database cannot run through that V14-only mode. Do not use these legacy overrides in normal teammate setup. No automatic Batch Job execution (spring.batch.job.enabled=false) or automatic metadata DDL (spring.batch.jdbc.initialize-schema=never).

### Minimal private configuration and MySQL prerequisites

Use sporthub-api/.env.example, configure DB_URL/DB_USERNAME/DB_PASSWORD and a private Base64 JWT_SECRET (at least 32 decoded random bytes). Declare AZURE_STORAGE_CONNECTION_STRING blank if uploads are not configured. Default dev port8080; frontend localhost5173. Do not disclose passwords or commit .env.

Owner/DBA creates an empty developer-owned schema before startup, MySQL 8.0 with enforced CHECKs and utf8mb4 / utf8mb4_0900_ai_ci. Use a dedicated account with exact schema privileges and no GRANT OPTION. Example administrative setup (replace identifiers and private password; this guide does not execute it):

~~~sql
CREATE DATABASE my_database CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER 'my_dev_user'@'localhost' IDENTIFIED BY '<private-password>';
GRANT ALL PRIVILEGES ON `my\_database`.* TO 'my_dev_user'@'localhost';
~~~

Escape underscores and percent signs in GRANT scope; no global privileges for the non-root account. ALL here is restricted to the exact schema and proves routine/event metadata visibility required by the guard. Existing compatibility still allows local root in dev on port3306, but schema-scoped non-root is recommended. JDBC connectionTimeZone=%2B00%3A00&forceConnectionTimeZoneToSession=true establishes the session; every migration connection still verifies actual UTC. Binary logging requires appropriate trigger prerequisites: a non-SUPER migrator is rejected if log_bin=1 and log_bin_trust_function_creators is not1. Only a DBA may separately approve that server-wide setting; startup never changes GLOBAL or grants SUPER.

Seeder: DEMO_ACCOUNTS_ENABLED=false by default. To create existing documented demo accounts, enable it and privately configure DEVELOPMENT_DEMO_SHARED_PASSWORD. Existing account/Rank data is never overwritten/reset. Missing Rank follows AccountRankInitialization and Sport/Season eligibility. Do not seed production. Missing/invalid private inputs or readiness failures stop startup.

For an already populated V14 schema, back it up and approve the exact target before normal startup applies V15. If migration fails, preserve evidence and stop; do not retry partial DDL. No live fresh-install or V14-upgrade result is inferred from offline source tests. The previous isolated sporthub_batch_test V15 import/export acceptance is recorded in local reports; the current normal-main startup validation is reported separately.

## Implemented source

`sporthub-api/src/main/java/com/sporthub/batch/`:

- `shared/BatchResource.java`: typed extension interface, resource ID, CSV columns, import/export permission, validation, business writer and paged export provider.
- `shared/BatchRegistry.java`: explicit resource beans; rejects duplicate identifiers and unknown resources. ACCOUNT and SPORT are registered implementations. Their shared endpoints/executor remain gated by `sporthub.batch.enabled` and verified V15 readiness.
- `shared/BatchCsv.java`: bounded UTF-8 CSV parser, quoted commas/newlines/doubled quotes, maximum 2MB/1000 rows; export quoting and formula neutralization.
- `shared/BatchAccess.java`: ACTIVE persisted User plus persisted permission; also used by workers instead of inheriting an HTTP SecurityContext.
- `shared/BatchConfiguration.java`: JDBC Batch JobRepository/JobExplorer via EnableBatchProcessing and the existing `dataSource`/`transactionManager`; bounded executor 1–2 workers, queue 8. Boot automatic Batch configuration is excluded so the explicit configuration cannot silently be replaced. Startup jobs and automatic Batch DDL are disabled.
- `shared/BatchService.java`: preview, actor/resource/input binding, UUIDv4 commands, programmatic Job/Step/Reader/Processor/Writer, import chunks of one, paged export tasklet, JobExplorer progress and history, actor-scoped downloads. Jobs are nonrestartable; no automatic POST/uncertain-commit retry.
- `shared/BatchController.java`: shared API surface, opted in together with the service/configuration, behind complete V15 readiness.
- `shared/BatchReports.java`: durable original CSV row outcomes/counts and expired-artifact cleanup; no input row/password storage.
- `shared/BatchLineageGate.java`: complete verified V15 and shared DataSource/EMF/JpaTransactionManager identity prerequisite.
- `sporthub-api/src/main/java/com/sporthub/config/BatchSchemaVerifier.java`: exact V15 source/history/metadata extension; uses the existing complete V1–V14 verifiers.
- `accounts/AccountBatchResource.java`: mandatory CSV header `username,email,fullName,password`, validation through the existing CreateAdminUserRequest Bean Validator and duplicate account queries; fixed ACTIVE/USER, `UserService.createUser()` writer. That business service already creates Profile, Role and calls the existing AccountRankInitialization in its owning READ_COMMITTED transaction. Export allowlist: username, email, fullName, roles, status. Creation date is not supplied by the current UserResponse contract.

Password is the explicit required CSV input approved by the owner. It is never returned in preview, JobParameters, ExecutionContext, job errors or export. Preview input is read as bounded raw `text/csv` bytes, avoiding multipart temporary files. The byte array is overwritten after parsing. Parsed rows reside only in a bounded in-memory preview cache; they are removed after import/expiry. Java Strings cannot guarantee physical memory erasure. No server plaintext input file is written. The browser/operator's original local CSV is outside server deletion authority. A process restart loses previews: upload again; do not restart an old import blindly. This is not durable input/restart support.

## SPORT reference adapter (resource extension, no schema change)

Backend: `sporthub-api/src/main/java/com/sporthub/batch/sports/SportBatchResource.java`.
Frontend: `sporthub-user/src/admin/pages/sports.jsx` reuses `BatchImportExportButton` next to the existing create button.

Required CSV header (UTF-8, exact order):

~~~csv
name,description,defaultMatchDurationMinutes
Demo Sport,Optional description,15
~~~

- Name is required, trimmed, maximum 100 characters. Description is optional, maximum 500 characters.
- Duration is a required decimal integer from 1 through 2147483647; fractions, negative values and integer overflow are rejected. This is the existing SportRequest storage contract, not permission to bypass downstream Match scheduling limits.
- Duplicate keys in the file use trimmed, case-insensitive names. Existing names are checked with `SportRepository.existsByNameIgnoreCase`, repeated in the worker and again by the existing `SportService.createSport()` business writer. Database uniqueness failures still stop/roll back the row; import never upserts.
- Sport permissions have global catalog scope: import `CREATE_SPORT`, export `VIEW_SPORTS`. All three actor-scope hooks explicitly delegate to this global contract; the shared worker still rechecks the ACTIVE persisted actor and operation permission. Configuration/history retain the existing shared read-permission requirement. Export-only users do not need CREATE_SPORT; import controls are disabled by server configuration.
- Creates ACTIVE sports with no icon URL, no image download/upload and no new Rank initialization behavior. No change to Account, Season or Elo policies.
- Export columns: `name`, `description`, `defaultMatchDurationMinutes`, `status`, `iconUrl`, `createdAt`, `updatedAt`. Only `keyword` is accepted as a filter, with the exact `SportService.getAllSports(keyword,page,size)` semantics. No UI page/sort/status filters are invented. Shared export requests successive pages of 100 until the final short/empty page, with existing CSV escaping, formula neutralization and output bounds.
- SPORT presentation sets optional `exportScope: 'all'` and `exportDescription` in `src/components/batch/batchLabels.js`: the shared modal hides export scope/filter summaries and always sends `filters: {}` for SPORT, even while the list is searched. Users still select export columns. Backend keyword-filter support remains available and unchanged; ACCOUNT and future VENUE/COURT keep the normal filtered/all choices unless their presentation explicitly opts in. Vietnamese row validation messages are presentation-only; backend codes and integer validation are unchanged.
- The shared `onImportComplete(job)` prop is optional and backward-compatible: it fires once per observed COMPLETED import with positive server-committed success count, and never submits another command. SPORT uses it to reload the current list; existing ACCOUNT integration needs no change. Closing the dialog stops its polling; history remains available for later reconciliation. Shared row reports distinguish SUCCESS (green/check), REJECTED (amber/alert), FAILED (red/cross) and UNRESOLVED (blue/clock), preserving persisted outcomes and reasons.

Manual acceptance on an approved V15 development target: open Admin → Môn thể thao → Nhập / Xuất, download the template, preview new/duplicate/invalid rows, confirm once, inspect actual committed row reports and refreshed list. Test a VIEW_SPORTS-only actor (export available, import disabled), all-sports export spanning more than one page even while a list keyword is applied, and persisted Job history/download. Confirm no icons or existing sports are modified.

SPORT runtime evidence on owner-approved `messi`: owner exercised import Job #2; read-only inspection confirms COMPLETED, 3 SUCCESS and 2 REJECTED persisted reports (5 processed in the report-based API; the Batch step reads/writes only the 3 preview-accepted rows). Sport inventory is now 9, existing Account and Rank counts remain 26 and 144. The refined export presentation has frontend test/build evidence; no additional export/import was submitted during polish.

Sport icon contract: `PUT /api/admin/sports/{id}/icon` requires UPDATE_SPORT and multipart `file`; the existing Azure uploader permits JPEG/PNG/WEBP up to 5 MB, writes `<folder>/<UUID><extension>` under the configured container (`sports/…` for Sport), sets content type and stores the returned blob URL through `SportService.updateIcon()`. No SAS is generated by this code. Private containers would need a separately designed authorized read mechanism; the uploader alone does not grant browser access. CSV import leaves iconUrl null. On the inspected target, the six old icon URLs are missing local `/images/sports/*.png` seed assets, not Azure URLs; the three imported sports have no icon. Azure container metadata was readable, with blob-level public access, but no actual blob upload was tested or individual blob existence inferred. The Sports page now falls back on image load errors, including in edit preview. Existing URLs/data and Azure policies were not changed. A real image upload or correction of old URLs requires separate owner approval.

Final checkpoint: owner subsequently reported Sport image display working again. This is owner UI feedback, not independently captured Azure upload evidence. Final SPORT export-all presentation has focused frontend test/build evidence; a live export of that final presentation was not executed in this checkpoint. Accepted verification reused: backend focused 39 PASS and package PASS; latest frontend focused 25 PASS and production build PASS. No additional database/Azure writes or runtime restart were performed for the Git checkpoint.

## Forward migration source

`sporthub-api/src/main/resources/db/batch/V15__shared_spring_batch.sql` stays outside the default migration scanner and is selected by the explicit guarded V15 mode. The MySQL metadata portion is extracted from the resolved `spring-batch-core-5.1.1.jar!/org/springframework/batch/core/schema-mysql.sql`; a separate artifact table is appended.

Tables: BATCH_JOB_INSTANCE, BATCH_JOB_EXECUTION, BATCH_JOB_EXECUTION_PARAMS, BATCH_STEP_EXECUTION, BATCH_STEP_EXECUTION_CONTEXT, BATCH_JOB_EXECUTION_CONTEXT, BATCH_STEP_EXECUTION_SEQ, BATCH_JOB_EXECUTION_SEQ, BATCH_JOB_SEQ, sporthub_batch_artifacts, sporthub_batch_row_reports. No existing SQL is modified. The artifact table stores only allowlisted export CSV, actor/resource, expiration and execution identity, never account input/passwords. The current V15 raw SHA256 is `f786dd2955dafdef8f9c1f9ef1536c00493b3477e9dab1d12430e647f97eefeb`; its source includes the newly added durable row-report table and intentionally supersedes the earlier uninstalled preparation pin. All 49 historical SQL files are unchanged. Download expires after 24 hours; hourly cleanup deletes expired output artifacts. Row reports and Job metadata remain as durable history.

## Shared API contracts

### V15 MySQL identifier correction (2026-12-02)

The unreleased V15 row-report column and composite primary key now use `csv_row_number`; all JDBC report SQL uses that name. The API field remains `rowNumber`. The earlier V15 attempted on `sporthub_batch_test` failed because the unquoted name `row_number` is reserved in MySQL 8.0. That partial installation and its old checksum are historical failure evidence, not a supported installed V15. The current source pin above is for the corrected source only. Do not restart auto-migration on the partial schema, repair history, manually create its missing table or silently accept its old checksum. A separately approved fresh sandbox installation is required for runtime verification. No runtime database was accessed while making this correction.

Corrected V15 Flyway checksum: `614510414` (computed by the existing Flyway checksum utility; explicitly asserted by the source regression). The previous failed attempt used checksum `1698928653`; it must not be accepted as the corrected source. All 60 distinct V15 table, column and constraint identifiers were checked against the [MySQL 8.0 reserved-word list](https://dev.mysql.com/doc/refman/8.0/en/keywords.html), with no remaining conflict. This source review is not a fresh MySQL migration PASS.

Correction verification: 54 distinct focused backend tests PASS, including the new exact column/composite-key/checksum and report round-trip regressions; backend isolated package PASS; packaged V15 bytes match the current source SHA256; all 49 historical SQL unchanged. This supersedes the earlier source pin, while the original failed-installation evidence remains untouched.

All routes are under `/api/admin/batch`. Batch OFF has no registered Batch endpoints. Every operation uses a current ACTIVE persisted actor and resource permission; clients cannot select the actor.

| Method/path | Contract |
|---|---|
| GET `/{resource}/configuration` | Columns, secret-column names, permissions, bounds and resource instructions; never row secrets |
| GET `/{resource}/template` | Authorized resource CSV header |
| POST `/{resource}/preview` | Raw `text/csv` body; response token, digest, counts, public preview fields and sanitized row codes; password omitted |
| POST `/{resource}/import` | `{previewToken,digest,commandId}`; response `{id}` |
| POST `/{resource}/export` | `{filters,columns,commandId}`; response `{id}` |
| GET `/jobs?resource=ACCOUNT&page=0` | Actor-scoped execution history, 20 per page |
| GET `/jobs/{id}` | Actual Batch status/read/write counts |
| GET `/jobs/{id}/download` | Completed, unexpired actor-owned export |
| GET `/jobs/{id}/errors` | Sanitized execution error codes |

Import requires CREATE_USER. Reading the ACCOUNT configuration and history, and requesting an export, require the persisted ADMIN role and VIEW_USERS, matching the account inventory API. Job detail and download also verify the recorded actor and the authorization for the recorded operation. No CSV role is accepted. Exports use the existing UserService filters and page through the authorized inventory. Concurrent updates are visible during an export.

### Example contracts (illustrative, not runtime evidence)

~~~json
POST /api/admin/batch/ACCOUNT/import
{"previewToken":"server-preview-token","digest":"server-preview-digest","commandId":"00000000-0000-4000-8000-000000000001"}
~~~

Response: `{"id":"123"}`. A read of that Job exposes actual status/committed counters and row codes, for example `{"id":"123","operation":"IMPORT","status":"COMPLETED","processed":2,"success":1,"rejected":1,"total":2,"restartable":false}`. No password is submitted again in the confirmation body. The digest alone is never sufficient: the server verifies its bounded preview token, actor, resource, expiration and original validated bytes.

~~~json
POST /api/admin/batch/ACCOUNT/export
{"filters":{"status":"ACTIVE","role":"USER"},"columns":["username","fullName","email"],"commandId":"00000000-0000-4000-8000-000000000002"}
~~~

An unknown resource, unauthorized actor or unimplemented actor-scope hook rejects; there is no fallback to ACCOUNT/Venue/Court data.

## Transactions, reports and interrupted execution

Import uses a one-row READ_COMMITTED chunk on the application's existing manager. ACCOUNT delegates to UserService.createUser; Account/Profile/USER link/required Rank initialization and its success report commit or roll back together. Existing Sport/Season/User lock ordering and deferred Rank rules are retained. Validation is repeated inside each worker chunk; definite revalidation conflicts are reported REJECTED. Business failures stop the Job: prior committed rows remain, the stopped row is marked UNRESOLVED when that report can be safely recorded, and no success is fabricated. No retry/skip policy replays a possibly committed account write.

Reports persist only original CSV row number, controlled status/code and execution identity; no password, full raw row or validation exception value. Progress uses durable row reports for import success/rejection counts and actual Step counts for export. Preview-invalid rows are included as rejected report entries when the Job begins. JobParameters contain actor/resource/operation/UUID/input digest/total/permission only. ExecutionContext contains only framework metadata or numeric export page. Raw failure exceptions are not exposed through the public APIs.

UUIDv4 commands are actor/resource/operation scoped; exact retries return the original execution and changed digest/payload rejects. Spring Batch's unique Job instance key protects concurrent server instances. Import Jobs are nonrestartable, and there is no restart endpoint. A restarted server reads existing JobRepository history but cannot recover password input. For a stale/running/UNKNOWN execution, reconcile committed row reports and account state, then submit a NEW preview for remaining rows. Do not force-mark the old Job successful. A local server cannot prove another replica's worker has stopped; reconciliationRequired is deliberately conservative.

Previews expire after ten minutes, are bounded globally to twenty inputs and cleared by a minute cleanup task or after import. Input is streamed directly as bounded text/csv; it never uses multipart temporary files or plaintext input storage. JVM Strings cannot promise physical memory erasure, and the operator's original CSV remains their responsibility. Use a private local file and delete it through the operator's normal secure storage procedure after use; never commit it.

Exports use selected allowlisted columns, CSV quoting and formula neutralization, and bounded pages through the existing resource query. Maximum output is 2MB UTF-8 / at most 10,000 records. A limit failure does not make a partial output downloadable. Exports use read-committed page reads, **not a frozen cross-page business snapshot**; avoid modifying the dataset during export if exact point-in-time completeness is needed. Do not claim snapshot consistency. Downloads require the original actor, current operation permission, matching resource/ownership, completed status and unexpired artifact.

## Shared React integration

### Final shared presentation (2026-12-02)

Final refinement: `BatchJobDetailDialog.jsx` renders Job details in a nested 700px Dialog (overlay z60, popup z70) above the still-mounted Batch dialog. Base UI retains modal focus trapping and nested Escape behavior; final focus returns to the original detail button without scrolling. Closing details does not reset the parent's selected tab, history page or body scroll. The existing selected Job continues real GET polling, and completed export/report buttons retain the same authenticated service calls. There is no inline detail section; the footer can reopen the current Job. Shared `DialogContent` now accepts an optional `overlayClassName` without changing its existing defaults.

`batchFilterChips(filters, presentation)` in `batchLabels.js` excludes pagination/sort metadata from the display only. The export payload still includes the same original filter/sort parameters. ACCOUNT's `filterLabels` and `filterValues` translate known status/role values; another resource can supply its own maps, for example `filterValues: { status: { ACTIVE: 'Đang hoạt động' }, venueId: { '12': 'Cơ sở trung tâm' } }`. Unmapped numeric IDs/enumeration codes get a neutral “Đã chọn” display instead of raw technical codes; actual IDs remain unchanged in the request. A sorting-only selection displays “Chưa áp dụng bộ lọc. Kết quả xuất giống với tất cả dữ liệu được phép”. No new query API is used to resolve labels.

The one reusable modal is `src/components/batch/BatchImportExportButton.jsx`: 840px desktop maximum, 85dvh maximum height, fixed header/tabs/footer with a single scrolling body. Shared controls use existing Dialog/Tabs/Button/Input and a small Base UI Checkbox wrapper at `src/components/ui/checkbox.jsx` (no new dependency). `BatchPresentation.jsx` provides summary cards, keyboard/hover text tooltips, localized Job cards/statuses and row reports. `batchLabels.js` supplies presentation-only labels, error translations and timestamp formatting.

Resource-specific UI is configured in the `batchPresentations` registry or an optional `presentation` prop, independently of the server's resource/column/permission policy:

~~~jsx
<BatchImportExportButton
  resource="VENUE"
  filters={currentVenueFilters}
  presentation={{
    title: 'Nhập / Xuất địa điểm',
    description: 'Nhập CSV và theo dõi dữ liệu địa điểm được phép.',
    fields: { name: 'Tên địa điểm' },
    filterLabels: { keyword: 'Tìm kiếm' },
    policyTitles: ['Chính sách nhập địa điểm'],
  }}
/>
~~~

`fields` maps labels only: actual API/CSV keys remain unchanged. Unknown fields fall back to their actual key. `policyTitles` label existing server-provided instructions without replacing them. Optional `catchUp` presentation contains title/targetLabel/placeholder/description; the action itself is rendered only when the server supplies its path and the actor retains the required permission. ACCOUNT uses a labeled ID input in a collapsed section; there is no existing reusable authorized searchable account picker in this modal, and this polish introduces no account query API or bulk catch-up.

The upload dropzone supports real drop/file selection, configured byte/row bounds, file removal and template download. Public preview fields exclude secret columns; zero valid rows cannot be confirmed. Error translations are deduplicated only for display, leaving the original server report intact. Exports retain real filter/column keys, exclude secret columns and offer styled select-all/none. No new business operation or automatic POST retry is introduced. UUID intents, reconciliation, real polling and the original service remain in use.

Offset-less `createdAt` values are displayed as server wall time with an explicit label, without assuming UTC or converting them. Only timestamps with an explicit offset/Z are converted to Vietnam time. History and reports reflect persisted counts, and current-actor artifact authorization remains server-controlled. Existing-account import and Job histories were not replayed during UI polish.

Shared files already implemented:

- `sporthub-user/src/services/batchService.js`: shared HTTP operations, sanitized errors and Blob download helper.
- `sporthub-user/src/components/batch/BatchImportExportButton.jsx`: reusable button/840px modal, Import/Export/History tabs, configuration-driven columns/instructions, preview confirmation, actual Job polling, row reports/download, filtered export and history pagination.
- `sporthub-user/src/components/batch/BatchJobDetailDialog.jsx`: nested 700px Job detail using persisted Job data.
- `sporthub-user/src/components/batch/BatchPresentation.jsx`: summary/status/history/report presentation.
- `sporthub-user/src/components/batch/batchLabels.js`: field/filter/error/status/time presentation and resource overrides.
- `sporthub-user/src/admin/pages/users.jsx`: ACCOUNT button next to existing create button, passes actual table keyword/status/role/order filters.

~~~jsx
<BatchImportExportButton resource="ACCOUNT" filters={{keyword,status,role,sortBy,direction}} />
~~~

There are no fabricated jobs/progress percentages. The client stores only the command UUID/operation intent in sessionStorage for uncertain POST outcomes, never a password or CSV. It never automatically retries a POST. Read-only Job polling/reconciliation uses GET. Closing/remounting preserves the unknown command marker; only exact original-command history readback resolves it. The server still independently authorizes every action.

ACCOUNT configuration also supplies a separate Rank action: POST /api/admin/batch/ACCOUNT/rank-catch-up with {userId}. Both UI and backend require MANAGE_RANK_SEASONS (persisted backend grant, not only frontend claims). It accepts one explicit ACTIVE USER-only account, uses existing AccountRankInitialization preparation/locks/initialize/defer behavior in the same transaction, and never resets existing Elo. CREATE_USER or VIEW_USERS alone cannot grant this operation. No catch-up runs because a CSV row is a duplicate. This adapter reuses the same existing initialization participant; it does not implement Elo or Season rules again.

## Teammate extension recipe: VENUE or COURT

Create only resource-specific source and tests, for example com.sporthub.batch.venues.VenueBatchResource implementing BatchResource. Register it with @Component and id() returning VENUE. No controller/JobRepository/history/progress/dialog rewrite is necessary. Do not register it until its real permission/scope, validation and business writer are ready. VENUE and COURT are currently unregistered and reject.

Required methods of the actual interface:

~~~java
String id();
List<String> importColumns();
Set<String> exportColumns();
String importPermission();
String exportPermission();
List<String> validate(List<String> row);
void write(List<String> row);
List<Map<String,Object>> exportPage(Map<String,String> filters,int page,int size);
~~~

Actor-scope hooks MUST be implemented for a usable resource: validateForActor(Actor actor,List<String> row), writeForActor(Actor actor,List<String> row), exportForActor(Actor actor,Map<String,String> filters,int page,int size). The shared service supplies Actor from current persisted authorization and binds its ID again in the worker; it never trusts client actor fields or a copied HTTP SecurityContext. The default hooks throw RESOURCE_SCOPE_NOT_IMPLEMENTED. ACCOUNT explicitly delegates these hooks to its global-permission adapter.

Other optional/default methods: secretColumns(), duplicateKeys(row), instructions(), catchUpAction(), validateFilters(filters). Return controlled uppercase error codes from validate, never raw values. duplicateKeys defines normalized per-resource duplicate identities (ACCOUNT uses username/email); do not put secrets in them. secretColumns excludes those fields from preview. Export maps must contain only explicitly permitted fields, never entity reflection or password hashes. Validate all filters and apply the actor's real resource scope in the adapter: shared permission alone is insufficient for scoped Venue/Court resources. Such an adapter must implement and test those verified actor-scope hooks before registration; current ACCOUNT has global VIEW_USERS/CREATE_USER scope.

The shared import supplies ItemReader, ItemProcessor and chunk ItemWriter; write must call the existing domain service and join the existing owning chunk transaction (no REQUIRES_NEW, second manager or raw business INSERT). Resource adapters with incompatible lock/transaction contracts must reject registration/readiness until integrated safely. The shared export supplies a paged Spring Batch tasklet Job. For specialized jobs, add resource-specific Job/Step source only after extending the interface deliberately; never duplicate shared HTTP/history/artifact authorization. Add your own resource columns/labels and guidance through configuration, then reuse:

~~~jsx
<BatchImportExportButton resource="VENUE" filters={currentVenueFilters} />
~~~

This example is an extension contract, not an implemented Venue job. Teammates need their adapter, business-service integration, scope bridge, schema/CSV/filter/rollback tests and page button. They do not recreate BatchConfiguration, BatchRegistry, BatchAccess, BatchReports, BatchController, shared dialog or batchService. No Venue/Court domain code is implemented here.

Suggested teammate file checklist (create only for the resource you own):

| Resource | Backend adapter | Adapter tests | Frontend integration |
|---|---|---|---|
| VENUE | `sporthub-api/src/main/java/com/sporthub/batch/venues/VenueBatchResource.java` | `sporthub-api/src/test/java/com/sporthub/batch/VenueBatchResourceTest.java` | Add the shared button to the existing Venue management page and provide VENUE presentation/filter labels |
| COURT | `sporthub-api/src/main/java/com/sporthub/batch/courts/CourtBatchResource.java` | `sporthub-api/src/test/java/com/sporthub/batch/CourtBatchResourceTest.java` | Add the shared button to the existing Court management page and provide COURT presentation/filter labels |

These are proposed files, not existing business adapters. Test actor/resource scope denial, validation, exact CSV header/duplicates, domain-service integration, owning transaction rollback, export field/filter allowlists and secret exclusion. Reuse the ACCOUNT reference at `sporthub-api/src/main/java/com/sporthub/batch/accounts/AccountBatchResource.java` and its tests without copying ACCOUNT-specific permissions or Rank behavior into another resource. `AccountRankCatchUp.java` and `AccountRankCatchUpController.java` are ACCOUNT-only, separately protected by MANAGE_RANK_SEASONS.

Do not recreate the shared registry/API/JobRepository/JobExplorer/executor, artifact store/row reports, V15 migration or frontend service/modal/Job detail. Do not create tables or run migrations from an adapter. Register with `@Component` only after all mandatory Actor hooks enforce the existing domain ownership/scope; no interface default grants scope. Existing explicit migration/production guards remain outside teammate adapters.

## Verification and runtime acceptance

Accepted checkpoint evidence (reused, no suite/runtime rerun for commit): frontend full **724 PASS**; backend full run **2074 total / 1 failure / 0 errors / 88 skips**, followed by correction of MailDotenvBootstrapTest's stale exact-default-map expectation and **2/2 targeted PASS**. Latest distinct per-class reports are **1986 PASS / 88 SKIP / 0 remaining failure/error**. This is combined latest evidence, not a single clean full backend execution. Backend package, frontend production build and diff check PASS. Skipped live MySQL cases are not claimed as successful.

Actual installed-V15 normal `mvn spring-boot:run` validation completed startup runners; Admin login and Batch configuration/history GETs passed. Readback before/after was identical: **28 accounts, 162 Rank rows, 8 Jobs, 9 reports**. The final default-startup task did not run new business import/export writes. Existing MySQL V1–V15 installation and previous Account import/export/login/Rank initialization acceptance remain separate actual evidence. Owner accepted the shared UI and leaderboard highlight.

**Fresh installation and V14 upgrade through the new default startup selection have source/test evidence, but were not separately exercised live in the final startup task.** Those runtime checks require separately approved isolated targets, not recreation or downgrading of the accepted database. This is a development integration checkpoint, not a production release or proof that every domain workflow has passed E2E.

See the current final checkpoint report under .audit-local/default-v15-startup/ for exact focused/full-suite/build results and normal-entrypoint runtime evidence. Offline H2/mock tests validate the registry, CSV redaction, exact lineage, transaction participation, permissions, nonrestartable Job progress/history and frontend recovery. They are not fresh-MySQL or V14-upgrade acceptance.

Previously completed isolated API/MySQL acceptance: 3 imported USER accounts, 18 missing zero/IRON Rank records, unchanged 126 baseline Rank rows, original-command same Job, all/filtered export, login and persistent history after restart. Owner also accepted the UI. Other teammates' adapters and production rollout are not implied by ACCOUNT acceptance.

Source preserves nonrestartable interrupted imports, volatile password previews, bounded output and read-committed (not frozen snapshot) export. Real fresh V15 installation and V14 upgrade with the new ordinary startup path require separately authorized empty/isolated schemas. No existing business dataset may be recreated for validation.
