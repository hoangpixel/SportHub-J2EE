# V12 disposable MySQL acceptance and rollout preparation

**Prepared, NOT executed. No approval to migrate an application database.**

Candidate: `docs/database/drafts/unranked-match/V12__unranked_match_workflow.READY-FOR-REVIEW.sql`.
SHA256: `dbec84379c95e16639522e35dd4f6529e74a795d404c9440d0ecbd604f8a91da`.

## Isolation contract

`V12MysqlAcceptanceTest` is independent of the historical V1–V9 harness. It creates a new, non-reusable `mysql:8.0.46` Testcontainers instance. The only application schema allowed is **sporthub_dev_v12_disposable**. The listener inside that container is 3306; the published loopback endpoint must be a random port other than 3306. A running owned container ID, image, schema, server UUID, version, principal, UTC and connection identity are checked. No external JDBC URL, username/password, existing container ID, host/port override or reuse is accepted.

The application database `sporthub_dev_rank_v11_acceptance`, `sporthub_dev_hoang`, other developer databases and historical harness schema names are rejected. There is no Workbench, .env, saved-credential or root-password fallback. Ephemeral credentials are generated privately for this container; they are never execution arguments or report values.

Preflight authenticates the full twelve-resource repository SQL inventory against existing pins, then explicitly selects the reviewed V1–V11 baseline and exact LF V12 for the staged acceptance. Checkout/classpath identity remains required. Only the reviewed `.gitattributes` non-SQL resource is allowed. Missing/unknown/duplicate/modified sources reject before container construction. Promotion does not expand the historical V1–V9 harness scope.

The disposable container starts with UTC, utf8mb4/utf8mb4_0900_ai_ci and the trigger prerequisites configured for that container only. The host MySQL global configuration is not changed. Every connection checks its own identity/UTC. A Flyway callback checks actual schema, UUID and UTC on its migration connection before each migration.

The harness provisions two private disposable accounts: a schema-scoped migrator and a runtime account. The runtime account has SELECT/INSERT/UPDATE/DELETE/SHOW VIEW and TRIGGER on this schema only. TRIGGER is needed for complete MySQL trigger-metadata visibility; this is a harness account, not a recommendation to change application grants. The initial root connection is container-generated bootstrap only and is retired after installation.

## Installation sequence

1. Check exact consent/source pins before constructing any container or DataSource.
2. Create a new owned container; verify the exact target and absence of tables/views, triggers, routines and events. Never select another schema.
3. Use normal Flyway with an explicit eleven-source ResourceProvider and target11. No custom SQL migration engine, Java migrations, default callbacks or alternate history.
4. Require exactly eleven successful migrations, validate, and run the complete V11 installed-schema verifier against actual metadata. Save the exact history prefix.
5. Reverify V11, select authenticated V1–V12 sources, target12, and require exactly one forward migration. Validate and run the complete V12 installed-schema verifier. The first eleven history records must be unchanged.
6. Build one explicit JPA persistence unit, actual repositories, shared EntityManager proxy and one JpaTransactionManager. The production V12 factory must verify actual connection/unit/schema before minting Ready. No mock readiness or fake history is used in live cases.
7. Run the cases below, stopping after the first failure. Teardown destroys only the newly owned container. There is no DROP SCHEMA, Flyway clean/repair/baseline or SQL cleanup of an application database.

## Live case inventory — 24 cases, all NOT RUN

| Method / variants | Expected evidence |
|---|---|
| exactHistoryCheckReplacementTriggerBodiesAndActionOrders | V11 prefix unchanged; full V12 history/checksum/model verification; old V10 guard absent; new mode guard order3; exact CHECK/trigger bodies and remaining inventory |
| installedV12DoesNotBypassProductionCourtArbitration | Real lifecycle adapter rejects scheduling without Court policy; no command or Match mutation |
| unrankedNullRankWinExactRetryConflictAndReadback | Frozen Rank/enrollment/rating NULL accepted; one result/receipt; same command returns original; changed payload rejects; persisted readback; no rating writes |
| groupDrawAndCompleteRoundRobinUseNullWinnerAndPersistAllReceipts [UNRANKED, RANKED] | All three GROUP results persist with null winner; authentic ledger/readback. Unranked rating tables unchanged; ranked produces genuine DRAW histories |
| winnerLoserBronzeProgressionKeepsUniqueOriginalDestination [UNRANKED, RANKED] | Real Result Store writes Winner/Loser and bronze effects plus receipts; vacant same-generation slots only; occupied rewrite rejects |
| rankedStillRequiresEnrollmentAndGenuineRatingHistory | Existing ranked guards retained; two real participant rating histories/sequence; attempts to remove frozen ranked evidence/enrollment reject |
| completedGroupsCreateOnlyOriginalQualificationReferencesAndReceipts | Six-team GROUP results create original qualifiers and derived qualification-slot effects with genuine result receipts |
| persistedActorScopeAndRosterRejectForgedResult [ACTOR, GRANT, ROSTER, TOURNAMENT] | Actual production persisted authorization/scope/selection rejects, with zero RESULT commands |
| originalSeasonGenerationAndStartIdentityAreImmutable [season_id, generation_fingerprint, start_command_id] | Database rejects altered original state identity |
| fairPlaySealsAndReceiptsAreImmutableAndExactRetriesAuthenticated | Explicit zero/negative totals, original exact retry; changed payload and report/receipt rewrite/delete reject |
| unrankedRejectsFabricatedRatingHistoryAndRankedPolicyRewrite | Fake participant/rating provenance cannot be inserted or substituted |
| triggerFailureRollsBackPreparedScheduleAndReceiptPhysically | Real trigger SQLState45000 aborts; explicit rollback restores CREATED/version1 and removes uncommitted command/receipt |
| resultCommitFailureLeavesNoPartialRowsAndExplicitRetryCanCommit | Failure injected at real non-read-only commit; no partial result/selection/history; explicit confirmed-rollback retry may commit |
| lostAcknowledgmentReconcilesOriginalCommittedReceiptWithoutSecondSettlement | Real commit followed by injected lost acknowledgment propagates; explicit same-command reconciliation returns one original receipt |
| concurrentSameOrConflictingCommandsUseIndependentTransactions [SAME, CONFLICT, ROLLBACK] | Two worker transactions contend under the actual Sport lock, with disjoint physical MySQL session IDs. Same command returns original; conflicting command loses; rollback releases the winner path for the other command. Exactly one RESULT persists |

### Fixture versus production acceptance

Season creation/activation, Membership invite/accept, Registration submit/approve/close, Tournament START, final fair-play attestation, result settlement, retry and readback use the actual source adapters and real JPA repositories. No fake repository or broad component scan is used.

Court arbitration is **not available**. SCHEDULE/START prerequisites for SQL-result cases are deliberately named `startedSqlFixture`: they build canonical, versioned SQL ledger fixtures in the disposable container, through the real V11/V12 database guards. They do not register a permissive MatchSchedulePolicy, create a fake booking, call the production SCHEDULE/START API or prove venue availability. A separate live negative case confirms production scheduling stays blocked. Passing these cases would certify the SQL/Result integration under explicit fixture prerequisites, not production scheduling or end-to-end Tournament ID3 readiness.

## Operator command — requires separate owner execution approval

Do **not** run this command merely because the source is present. Required approval must explicitly cover creating and destroying a new disposable Docker/MySQL container, installing V1–V12 there, private in-container accounts/grants, fixture writes and the 24 live cases. No consent here covers an existing database.

Prerequisites to verify separately: running compatible Docker daemon, ability to pull/use `mysql:8.0.46`, ephemeral published ports, Testcontainers/Ryuk permissions, Java/Maven dependencies. This source-preparation task did not check or start Docker.

After approval only, from `sporthub-api`:

```powershell
mvn -o `
  '-Dtest=V12MysqlAcceptanceTest' `
  '-Dsporthub.v12.mysql.acceptance=CREATE_DISPOSABLE_MYSQL_AND_VERIFY_V11_TO_V12' `
  '-Dsporthub.v12.mysql.acceptance.schema=sporthub_dev_v12_disposable' `
  '-Dsporthub.v12.mysql.acceptance.image=mysql:8.0.46' `
  '-Dsporthub.v12.mysql.acceptance.sha256=dbec84379c95e16639522e35dd4f6529e74a795d404c9440d0ecbd604f8a91da' `
  test
```

Do not pass connection settings or credentials. The command cannot target the owner server. An unavailable offline dependency is a STOP condition; do not change the target to make it run.

Expected full completion: `Tests run: 24, Failures: 0, Errors: 0, Skipped: 0` for this class and Maven BUILD SUCCESS, with all setup history/model assertions satisfied. Inspect the actual Surefire class report; an all-skipped result, zero cases after setup failure or only a green unrelated workflow is not acceptance.

## Partial DDL failure and recovery

MySQL cannot roll back all migration DDL as a unit. `Attempts` permits only the initial11 stage followed once by12. Any stage exception poisons that run. No retry, clean, repair, baseline, history edit or attempt to resume the partial schema is implemented.

Capture the sanitized phase, last attempted migration version, exception type and SQLState from Surefire. Do not log connection credentials or raw exception causes. Stop all cases. Close the JPA unit, retire DataSources and remove only the owned container. If Docker teardown fails, stop and identify the newly created container manually by its test run; do not drop a database or clean arbitrary containers. A separately approved new run creates a new container from zero and authenticates sources again; it does not reuse the partial database.

## Read-only Docker discovery diagnostic

Before requesting a separate live acceptance run, the following opt-in probe may be used from `sporthub-api` under read-only Docker authorization:

```powershell
mvn -o '-Dtest=V12DockerReadOnlyDiagnosticTest' '-Dsporthub.v12.docker.diagnostic=READ_ONLY_METADATA' test
```

This Windows-only probe validates the local named-pipe provider and reads Docker `/info` and `/version`. It does not call `DockerClientFactory.client()` or `isDockerAvailable()`, resolve images, persist provider configuration, create containers, or run SQL. Success establishes current metadata connectivity only; it does not certify container startup, Ryuk, image startup or MySQL acceptance. An API fallback value alone is not evidence of a failed API request.

On setup failure before container creation, cleanup reads only the container ID field and performs no Docker/image lookup. Cleanup stops a container only with the exact previously verified Target, container object, ID and disposable schema. If an ID exists without verified ownership, cleanup rejects deletion and reports an ownership-review requirement; the original setup exception remains primary. Never remove an existing container to work around this guard.

## Production rollout remains disabled

- V12 is now promoted byte-identically into `db/migration`. Default and auto-V11 execution still exclude V12. Only the separate fixed-schema [local startup test](V12_STARTUP_TEST.md) or explicit acceptance tooling selects it; production rollout remains blocked.
- DB_AUTO_MIGRATE_V11 still only selects through11. Default historical selection and accepted-ten validation-only behavior are unchanged.
- The reserved explicit operation `sporthub.workflow.migrations.v12.operation=UPGRADE_VERIFIED_V11_TO_V12` always stops with `V12_ACCEPTANCE_PENDING_EXECUTABLE_ROLLOUT_DISABLED` before selection/migration. No approval flag makes it executable yet. Leave the property absent for current V11 operation.
- V12 installed readiness is genuine twelve-version readiness. It cannot be supplied by the V11 token. Its additional sealed TournamentStartReadiness implementation lets the explicitly composed acceptance unit reuse the actual TournamentStartWriter after full V12 verification; it does not register a production bean or enable Match/Result writers.
- A separately approved future rollout must bind exact target/schema, server UUID/version/listener port, endpoint URL, unit, source/artifact hashes, V11 baseline and twelve-version postflight. The server listener port can differ from a published container endpoint only when independently approved and actually verified; existing direct-local constructors retain the previous same-port contract.
- No runnable V12 production upgrade, activation flag, default permission change or Court-policy substitute is shipped by this preparation.

Even a future 24/24 MySQL result is not approval to upgrade `sporthub_dev_rank_v11_acceptance`, change ID3/Season1, enable Result V2 or bypass Court/Booking. Those require separate rollout authorization and completed runtime prerequisites. Ranked Season closure replay for bound UNRANKED Matches also remains a separate fail-closed boundary.
