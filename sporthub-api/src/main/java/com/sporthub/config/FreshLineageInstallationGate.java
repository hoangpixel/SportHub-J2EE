package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.internal.command.DbMigrate.FlywayMigrateException;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

final class FreshLineageInstallationGate {
    static final String PREFIX = "sporthub.workflow.migrations.";
    static final String OPERATION = PREFIX + "operation";
    static final String INSTALL = "INSTALL_FRESH_V1_V11";
    static final String CONSENT = "INSTALL_FRESH_V1_V11_ON_APPROVED_EMPTY_TARGET";
    private static final Set<String> OWNER_SCHEMAS =
            Set.of(
                    "sporthub_dev_hoang",
                    "sporthub_demo_acceptance_2026",
                    "sporthub",
                    "sporthub_manual_test",
                    "sporthub_rs_e2e",
                    "sporthub_rs_e2e_phase143b");

    private FreshLineageInstallationGate() {}

    static boolean requested(Environment env) {
        return env.containsProperty(OPERATION);
    }

    static TournamentResultSchemaVerifier.Target approval(Environment env) {
        require(
                INSTALL.equals(env.getProperty(OPERATION))
                        && "11".equals(env.getProperty(RuntimeMigrationSelection.LINEAGE))
                        && "11".equals(env.getProperty("spring.flyway.target"))
                        && CONSENT.equals(env.getProperty(PREFIX + "consent"))
                        && env.getProperty(PREFIX + "fresh-install-approved", Boolean.class, false),
                "EXPLICIT_FRESH_ELEVEN_APPROVAL_REQUIRED");
        var configured = PortableDevelopmentGuard.configured(env);
        require(
                !OWNER_SCHEMAS.contains(configured.schema())
                        && configured.schema().equals(env.getProperty(PREFIX + "approved-schema"))
                        && Integer.toString(configured.port())
                                .equals(env.getProperty(PREFIX + "approved-server-port")),
                "FRESH_TARGET_APPROVAL_MISMATCH");
        require(
                "never".equals(env.getProperty("spring.sql.init.mode")),
                "SQL_INITIALIZERS_FORBIDDEN");
        require(
                "none".equals(env.getProperty("spring.main.web-application-type"))
                        && !env.getProperty(
                                "spring.main.lazy-initialization", Boolean.class, false),
                "NONWEB_EAGER_INSTALLATION_REQUIRED");
        for (String flag :
                List.of(
                        "sporthub.workflow.v2.enabled",
                        "sporthub.workflow.v2.rollout-approved",
                        "sporthub.tournament.start.rollout-approved",
                        "sporthub.tournament.results.enabled",
                        "sporthub.tournament.results.rollout-approved",
                        "sporthub.team.membership.enabled",
                        "sporthub.team.membership.rollout-approved",
                        "sporthub.rank.seasons.enabled",
                        "sporthub.rank.seasons.rollout-approved",
                        "sporthub.tournament.registration.enabled"))
            require(
                    !env.getProperty(flag, Boolean.class, false),
                    "INSTALLATION_REQUIRES_RUNTIME_OFF");
        require(
                !env.getProperty("sporthub.development-demo.enabled", Boolean.class, false)
                        && !env.getProperty("app.demo-accounts.enabled", Boolean.class, false)
                        && !env.getProperty("DEMO_ACCOUNTS_ENABLED", Boolean.class, false),
                "INSTALLATION_REQUIRES_DEMO_SEEDERS_OFF");
        var target =
                new TournamentResultSchemaVerifier.Target(
                        configured.schema(),
                        env.getRequiredProperty("spring.datasource.username"),
                        env.getRequiredProperty(PREFIX + "approved-server-uuid"),
                        env.getRequiredProperty(PREFIX + "approved-mysql-version"),
                        configured.port(),
                        configured.url(),
                        env.getRequiredProperty(PREFIX + "migrator-definer"));
        require(
                target.definer().startsWith(target.user() + "@"),
                "FRESH_DEFINER_IDENTITY_MISMATCH");
        approvedSources(env, RuntimeMigrationSelection.sources());
        return target;
    }

    static void approvedSources(Environment env, Map<String, byte[]> sources) {
        RuntimeMigrationSelection.inventory(
                sources.entrySet().stream()
                        .map(e -> new RuntimeMigrationSelection.Source(e.getKey(), e.getValue()))
                        .toList());
        for (var entry : sources.entrySet()) {
            String version = entry.getKey().substring(1, entry.getKey().indexOf("__"));
            String hash;
            try {
                hash = MembershipMigrationManifest.sha(entry.getValue());
            } catch (Exception unavailable) {
                throw failure("SOURCE_HASH_UNAVAILABLE");
            }
            require(
                    hash.equals(env.getProperty(PREFIX + "approved-v" + version + "-sha256")),
                    "FRESH_SOURCE_APPROVAL_MISMATCH_V" + version);
        }
    }

    static void configuration(Environment env, DataSource ds, Configuration config) {
        RuntimeMigrationSelection.requireSelection(env, config);
        require(
                config.getDataSource() == ds
                        && config.isCleanDisabled()
                        && !config.isBaselineOnMigrate()
                        && !config.isCreateSchemas()
                        && !config.isOutOfOrder()
                        && config.isValidateOnMigrate()
                        && !config.isSkipExecutingMigrations()
                        && !config.isMixed()
                        && !config.isGroup()
                        && (config.getInitSql() == null || config.getInitSql().isBlank())
                        && (config.getCherryPick() == null || config.getCherryPick().length == 0)
                        && config.getIgnoreMigrationPatterns().length == 0
                        && config.getConnectRetries() == 0
                        && config.getLockRetryCount() == 0
                        && config.getSchemas().length == 0
                        && config.getDefaultSchema() == null
                        && "flyway_schema_history".equals(config.getTable())
                        && config.getTarget() != null
                        && "11".equals(config.getTarget().getVersion())
                        && config.getLocations().length == 1
                        && "classpath:db/migration".equals(config.getLocations()[0].getDescriptor())
                        && !env.containsProperty("spring.flyway.init-sqls")
                        && !env.containsProperty("spring.flyway.ignore-migration-patterns")
                        && !env.getProperty(
                                "spring.flyway.skip-executing-migrations", Boolean.class, false),
                "FRESH_FLYWAY_CONFIGURATION_REJECTED");
    }

    static void identity(JdbcTemplate query, TournamentResultSchemaVerifier.Target target) {
        var rows = query.queryForList(TournamentResultSchemaVerifier.IDENTITY);
        require(
                rows.size() == 1
                        && List.of(
                                        "db",
                                        "uuid",
                                        "version",
                                        "port",
                                        "principal",
                                        "roles",
                                        "mandatory",
                                        "partial",
                                        "fk",
                                        "uk",
                                        "mode",
                                        "tz")
                                .stream()
                                .allMatch(
                                        k ->
                                                WorkflowSchemaVerifier.value(rows.getFirst(), k)
                                                        != null),
                "FRESH_IDENTITY_EVIDENCE_INCOMPLETE");
        TournamentResultSchemaVerifier.identity(rows, target);
        require(
                target.definer().equals(WorkflowSchemaVerifier.text(rows.getFirst(), "principal")),
                "FRESH_DEFINER_IDENTITY_MISMATCH");
        var schema =
                query.queryForList(
                        "SELECT DEFAULT_CHARACTER_SET_NAME AS charset,DEFAULT_COLLATION_NAME AS collation FROM information_schema.SCHEMATA WHERE SCHEMA_NAME=DATABASE()");
        require(
                schema.size() == 1
                        && "utf8mb4"
                                .equals(WorkflowSchemaVerifier.text(schema.getFirst(), "charset"))
                        && "utf8mb4_0900_ai_ci"
                                .equals(
                                        WorkflowSchemaVerifier.text(
                                                schema.getFirst(), "collation")),
                "FRESH_CHARSET_MISMATCH");
    }

    static void empty(JdbcTemplate query) {

        for (String[] scope :
                new String[][] {
                    {"TABLES", "TABLE_SCHEMA"},
                    {"TRIGGERS", "TRIGGER_SCHEMA"},
                    {"ROUTINES", "ROUTINE_SCHEMA"},
                    {"EVENTS", "EVENT_SCHEMA"}
                })
            require(
                    Integer.valueOf(0)
                            .equals(
                                    query.queryForObject(
                                            "SELECT COUNT(*) FROM information_schema."
                                                    + scope[0]
                                                    + " WHERE "
                                                    + scope[1]
                                                    + "=DATABASE()",
                                            Integer.class)),
                    "FRESH_SCHEMA_NOT_EMPTY_" + scope[0]);
    }

    static void privileges(JdbcTemplate query, TournamentResultSchemaVerifier.Target target) {
        developmentPrivileges(query, target, true);
    }

    static void developmentPrivileges(
            JdbcTemplate query, TournamentResultSchemaVerifier.Target target, boolean createsStoredPrograms) {
        var grants = query.query("SHOW GRANTS FOR CURRENT_USER()", (r, n) -> r.getString(1));
        boolean root = target.user().equals("root");
        var rights =
                PortableDevelopmentGuard.developmentPrivileges(grants, target.schema(), root, true);

        String tick = String.valueOf((char) 96);
        boolean visible =
                grants.stream()
                        .anyMatch(
                                g -> {
                                    int on = g.indexOf(" ON "), to = g.indexOf(" TO ");
                                    if (on < 0 || to < on) return false;
                                    String scope =
                                            g.substring(on + 4, to)
                                                    .replace(tick, "")
                                                    .replace("\\_", "_");
                                    var permissions =
                                            new HashSet<>(
                                                    Arrays.asList(
                                                            g.substring(6, on).split(",\\s*")));
                                    return (scope.equals(target.schema() + ".*")
                                                    || root && scope.equals("*.*"))
                                            && (permissions.contains("ALL PRIVILEGES")
                                                    || permissions.containsAll(
                                                            Set.of("ALTER ROUTINE", "EVENT")));
                                });
        require(visible, "FRESH_COMPLETE_METADATA_VISIBILITY_REQUIRED");
        if (createsStoredPrograms && !rights.contains("SUPER")) {
            Boolean logging = query.queryForObject("SELECT @@log_bin", Boolean.class);
            require(logging != null, "FRESH_BINARY_LOG_EVIDENCE_MISSING");
            require(
                    !logging
                            || Boolean.TRUE.equals(
                                    query.queryForObject(
                                            "SELECT @@log_bin_trust_function_creators",
                                            Boolean.class)),
                    "FRESH_TRIGGER_PRIVILEGES_UNAVAILABLE");
        }
    }

    static void pending(MigrationInfo[] rows, Map<String, byte[]> sources) {
        require(rows != null && rows.length == 11, "FRESH_EXACT_PENDING_INVENTORY_REQUIRED");
        int i = 0;
        for (var entry : sources.entrySet()) {
            var row = rows[i++];
            require(
                    row != null
                            && row.getVersion() != null
                            && Integer.toString(i).equals(row.getVersion().getVersion())
                            && entry.getKey().equals(row.getScript())
                            && row.getState() == MigrationState.PENDING
                            && row.getChecksum() != null
                            && row.getChecksum()
                                    == MembershipMigrationManifest.checksum(
                                            entry.getKey(),
                                            new String(entry.getValue(), StandardCharsets.UTF_8)),
                    "FRESH_PENDING_SOURCE_MISMATCH_V" + i);
        }
    }

    static void install(Environment env, DataSource ds, Flyway flyway, AtomicBoolean attempted) {
        require(
                attempted.compareAndSet(false, true),
                "FRESH_ATTEMPT_ALREADY_USED_STOP_WITHOUT_RETRY");
        String stage = "APPROVAL";
        try {
            var target = approval(env);
            var sources = RuntimeMigrationSelection.sources();
            configuration(env, ds, flyway.getConfiguration());
            var query = new JdbcTemplate(ds);
            stage = "CONNECTION_IDENTITY";
            PortableDevelopmentGuard.connection(env, ds, false);
            identity(query, target);
            stage = "PRIVILEGES";
            privileges(query, target);
            stage = "EMPTY_SCHEMA";
            empty(query);
            stage = "PENDING_INVENTORY";
            pending(flyway.info().all(), sources);
            require(flyway.info().applied().length == 0, "FRESH_EXISTING_HISTORY_REJECTED");

            stage = "FINAL_PREFLIGHT";
            identity(query, target);
            empty(query);
            configuration(env, ds, flyway.getConfiguration());
            approvedSources(env, sources);
            stage = "MIGRATE";
            require(flyway.migrate().migrationsExecuted == 11, "FRESH_MIGRATION_COUNT_MISMATCH");
            stage = "POSTFLIGHT";
            TournamentResultSchemaVerifier.verify(
                    query::queryForList,
                    sources,
                    sources.get(TournamentResultSchemaVerifier.SCRIPT),
                    target);
            flyway.validate();
        } catch (RuntimeException rejected) {
            throw diagnostic(stage, rejected);
        }

        throw new InstallationComplete();
    }

    static IllegalStateException diagnostic(String stage, Throwable error) {
        String version = "UNKNOWN",
                type = "UNKNOWN",
                site = "UNKNOWN",
                guard = "UNKNOWN",
                sqlState = "UNKNOWN";
        Set<String> verifiers =
                Set.of(
                        "WorkflowSchemaVerifier",
                        "WorkflowSchemaModel",
                        "WorkflowSqlExpression",
                        "TournamentResultSchemaVerifier",
                        "TournamentResultSchemaModel",
                        "TournamentStartSchemaVerifier",
                        "MembershipSchemaVerifier",
                        "TournamentSchemaVerifier",
                        "TournamentLocationCandidate",
                        "DevelopmentAutoMigration",
                        "LocalDevelopmentV11Upgrade",
                        "FreshLineageInstallationGate");
        Set<String> codes =
                Set.of(
                        "WORKFLOW_SCHEMA_REJECTED",
                        "UNSUPPORTED_V2_METADATA_EXPRESSION",
                        "UNRECOGNIZED_PINNED_SCHEMA_ITEM",
                        "Metadata view scope mismatch",
                        "Restricted metadata-view definer required",
                        "UNAPPROVED_ACCEPTED_LINEAGE_CONFIGURATION");
        for (int i = 0; error != null && i < 8; i++, error = error.getCause()) {
            String name = error.getClass().getName();
            if (name.matches("[A-Za-z0-9_.$]{1,180}")) type = name;
            if (error.getMessage() != null && codes.contains(error.getMessage()))
                guard = error.getMessage().replace(' ', '_');
            if (error instanceof java.sql.SQLException sql
                    && sql.getSQLState() != null
                    && sql.getSQLState().matches("[A-Z0-9]{5}")) sqlState = sql.getSQLState();
            if (site.equals("UNKNOWN") && error.getStackTrace() != null)
                for (var frame : error.getStackTrace()) {
                    String simple =
                            frame.getClassName()
                                    .substring(frame.getClassName().lastIndexOf('.') + 1);
                    if (frame.getClassName().startsWith("com.sporthub.config.")
                            && verifiers.contains(simple)
                            && !Set.of("require", "need", "diagnostic", "failure")
                                    .contains(frame.getMethodName())
                            && frame.getMethodName().matches("[A-Za-z0-9_$]{1,90}")
                            && frame.getLineNumber() > 0) {
                        site = simple + "." + frame.getMethodName() + ":" + frame.getLineNumber();
                        break;
                    }
                }
            if (error instanceof FlywayMigrateException migration) {
                var info = migration.getMigration();
                if (info != null
                        && info.getVersion() != null
                        && info.getVersion().getVersion().matches("(?:[1-9]|10|11)"))
                    version = info.getVersion().getVersion();
            }
        }

        return failure(
                stage
                        + ":VERSION="
                        + version
                        + ":TYPE="
                        + type
                        + ":AT="
                        + site
                        + ":GUARD="
                        + guard
                        + ":SQLSTATE="
                        + sqlState
                        + ":STOP_WITHOUT_RETRY");
    }

    static final class InstallationComplete extends IllegalStateException {
        InstallationComplete() {
            super("FRESH_V1_V11_INSTALLED_AND_VERIFIED_STOP_BEFORE_APPLICATION_STARTUP");
        }
    }

    private static IllegalStateException failure(String code) {
        return new IllegalStateException("FRESH_V1_V11:" + code);
    }

    private static void require(boolean ok, String code) {
        if (!ok) throw failure(code);
    }
}
