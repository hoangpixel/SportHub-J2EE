package com.sporthub.config;

import java.util.*;
import java.util.concurrent.atomic.*;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.*;
import org.flywaydb.core.api.callback.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

public final class LocalV12StartupTest {
    public static final String ENABLED = "sporthub.development.v12-startup-test";
    public static final String SCHEMA = "sporthub_dev_v12_startup_test";

    private LocalV12StartupTest() {}

    public static boolean enabled(Environment env) {
        return env.getProperty(
                ENABLED,
                Boolean.class,
                env.getProperty("LOCAL_V12_STARTUP_TEST", Boolean.class, false));
    }

    static PortableDevelopmentGuard.Target configured(Environment env) {
        require(enabled(env), "MODE_OFF");
        require(
                !DevelopmentAutoMigration.enabled(env)
                        && !FreshLineageInstallationGate.requested(env)
                        && !env.containsProperty(RuntimeMigrationSelection.LINEAGE)
                        && !env.containsProperty(V12RolloutPreparation.OPERATION),
                "CONFLICTING_MIGRATION_MODE");
        var target = PortableDevelopmentGuard.configured(env);
        require(
                SCHEMA.equals(target.schema())
                        && !"root".equalsIgnoreCase(env.getProperty("spring.datasource.username")),
                "EXACT_NEW_SCHEMA_AND_NONROOT_USER_REQUIRED");
        require(
                target.url().contains("connectionTimeZone=%2B00%3A00")
                        && target.url().contains("forceConnectionTimeZoneToSession=true"),
                "ENCODED_UTC_SESSION_OPTIONS_REQUIRED");
        require(
                "never".equals(env.getProperty("spring.sql.init.mode"))
                        && (!env.containsProperty("spring.flyway.target")
                                || "12".equals(env.getProperty("spring.flyway.target"))),
                "TARGET12_AND_SQL_INIT_OFF_REQUIRED");
        for (String flag :
                List.of(
                        "sporthub.team.membership.enabled",
                        "sporthub.team.membership.rollout-approved",
                        "sporthub.workflow.v2.local-v11-enabled",
                        "sporthub.tournament.start.local-v11-enabled",
                        "sporthub.workflow.v2.enabled",
                        "sporthub.workflow.v2.rollout-approved",
                        "sporthub.tournament.start.rollout-approved",
                        "sporthub.tournament.results.enabled",
                        "sporthub.tournament.results.rollout-approved",
                        "sporthub.tournament.registration.enabled",
                        "sporthub.rank.seasons.enabled",
                        "sporthub.rank.seasons.rollout-approved",
                        "sporthub.development-demo.enabled",
                        "app.demo-accounts.enabled",
                        "DEMO_ACCOUNTS_ENABLED"))
            require(
                    !env.getProperty(flag, Boolean.class, false),
                    "WRITERS_AND_SEEDERS_MUST_STAY_OFF");
        return target;
    }

    static TournamentResultSchemaVerifier.Target identity(
            Environment env, DataSource ds, JdbcTemplate q) {
        var configured = configured(env);
        PortableDevelopmentGuard.connection(env, ds, false);
        var rows = q.queryForList(TournamentResultSchemaVerifier.IDENTITY);
        require(rows.size() == 1, "IDENTITY_REQUIRED");
        var row = rows.getFirst();
        var target =
                new TournamentResultSchemaVerifier.Target(
                        SCHEMA,
                        env.getRequiredProperty("spring.datasource.username"),
                        WorkflowSchemaVerifier.text(row, "uuid"),
                        WorkflowSchemaVerifier.text(row, "version"),
                        configured.port(),
                        configured.url(),
                        WorkflowSchemaVerifier.text(row, "principal"));
        require(
                "8.0.46".equals(target.version())
                        && target.definer().startsWith(target.user() + "@"),
                "MYSQL_VERSION_OR_PRINCIPAL_MISMATCH");
        FreshLineageInstallationGate.identity(q, target);
        return target;
    }

    static void privileges(JdbcTemplate q, TournamentResultSchemaVerifier.Target target) {
        require(!target.user().equalsIgnoreCase("root"), "ROOT_FORBIDDEN");
        String scope = "`" + SCHEMA.replace("_", "\\_") + "`.*";
        for (String grant : q.query("SHOW GRANTS FOR CURRENT_USER()", (r, n) -> r.getString(1))) {
            int on = grant.indexOf(" ON "), to = grant.indexOf(" TO ");
            require(
                    on > 0 && to > on && !grant.contains("WITH GRANT OPTION"),
                    "UNVERIFIABLE_PRIVILEGES");
            String permissions = grant.substring(6, on), object = grant.substring(on + 4, to);
            require(
                    grant.startsWith("GRANT ")
                            && (object.equals(scope)
                                    || object.equals("*.*") && permissions.equals("USAGE")),
                    "PRIVILEGES_OUTSIDE_EXACT_TEST_SCHEMA");
        }
        FreshLineageInstallationGate.privileges(q, target);
    }

    static int history(JdbcTemplate q, Map<String, byte[]> all) {
        var rows = DevelopmentAutoMigration.history(q);
        require(rows.isEmpty() || rows.size() == 12, "PARTIAL_HISTORY_STOP_WITHOUT_RETRY");
        if (!rows.isEmpty())
            TournamentUnrankedSchemaVerifier.history(
                    eleven(all), all.get(TournamentUnrankedSchemaVerifier.SCRIPT), rows);
        return rows.size();
    }

    static Map<String, byte[]> eleven(Map<String, byte[]> all) {
        var prefix = new LinkedHashMap<>(all);
        prefix.remove(TournamentUnrankedSchemaVerifier.SCRIPT);
        return prefix;
    }

    static void verify(
            JdbcTemplate q,
            Map<String, byte[]> all,
            TournamentResultSchemaVerifier.Target target,
            int stage) {
        if (stage == 11)
            TournamentResultSchemaVerifier.verify(
                    q::queryForList,
                    eleven(all),
                    all.get(TournamentResultSchemaVerifier.SCRIPT),
                    target);
        else {
            require(stage == 12, "UNSUPPORTED_VERIFICATION_STAGE");
            TournamentUnrankedSchemaVerifier.verify(
                    q::queryForList,
                    eleven(all),
                    all.get(TournamentUnrankedSchemaVerifier.SCRIPT),
                    target);
        }
    }

    static void execute(Environment env, DataSource ds, Flyway flyway, AtomicBoolean attempted) {
        require(attempted.compareAndSet(false, true), "ATTEMPT_USED_STOP_WITHOUT_RETRY");
        String stage = "CONFIGURATION";
        try {
            configured(env);
            RuntimeMigrationSelection.requireSelection(env, flyway.getConfiguration());
            var c = flyway.getConfiguration();
            require(
                    c.getDataSource() == ds
                            && c.isCleanDisabled()
                            && !c.isBaselineOnMigrate()
                            && !c.isCreateSchemas()
                            && !c.isOutOfOrder()
                            && c.isValidateOnMigrate()
                            && !c.isSkipExecutingMigrations()
                            && !c.isMixed()
                            && !c.isGroup()
                            && c.getSchemas().length == 0
                            && c.getDefaultSchema() == null
                            && "flyway_schema_history".equals(c.getTable())
                            && "12".equals(c.getTarget().getVersion())
                            && c.getConnectRetries() == 0
                            && c.getLockRetryCount() == 0
                            && c.getIgnoreMigrationPatterns().length == 0
                            && (c.getInitSql() == null || c.getInitSql().isBlank())
                            && (c.getCherryPick() == null || c.getCherryPick().length == 0)
                            && c.getLocations().length == 1
                            && "classpath:db/migration".equals(c.getLocations()[0].getDescriptor()),
                    "FLYWAY_CONFIGURATION_CHANGED");
            var q = new JdbcTemplate(ds);
            var all = RuntimeMigrationSelection.repositorySources();
            stage = "IDENTITY";
            var target = identity(env, ds, q);
            stage = "PRIVILEGES_AND_TRIGGER_PREREQUISITES";
            privileges(q, target);
            stage = "HISTORY";
            int installed = history(q, all);
            if (installed == 12) {
                stage = "VERIFY12";
                verify(q, all, target, 12);
                flyway.validate();
                return;
            }
            stage = "EMPTY_SCHEMA";
            FreshLineageInstallationGate.empty(q);
            FreshLineageInstallationGate.identity(q, target);
            var callback = (ConnectionCheck) c.getCallbacks()[0];
            callback.bind(target);

            stage = "MIGRATE_V1_V12";
            require(flyway.migrate().migrationsExecuted == 12, "EXPECTED_TWELVE_MIGRATIONS");
            require(callback.verifiedEleven.get(), "V11_CHECKPOINT_NOT_VERIFIED");
            stage = "VERIFY12";
            verify(q, all, target, 12);
            flyway.validate();
        } catch (RuntimeException failure) {
            var safe = FreshLineageInstallationGate.diagnostic("LOCAL_V12_" + stage, failure);
            String guard = "UNKNOWN";
            for (Throwable t = failure; t != null; t = t.getCause())
                if (t.getMessage() != null
                        && t.getMessage()
                                .matches("(?:LOCAL_V12_STARTUP|FRESH_V1_V11):[A-Z0-9_]+")) {
                    guard = t.getMessage();
                    break;
                }
            throw new IllegalStateException(
                    safe.getMessage()
                            + ":LOCAL_GUARD="
                            + guard
                            + ":TRIGGER_PREREQUISITE=SCOPED_TRIGGER_PRIVILEGE_AND_LOG_BIN_OFF_OR_TRUST_CREATORS_ON");
        }
    }

    static Callback callback(Environment env) {
        return new ConnectionCheck(configured(env));
    }

    static boolean callbackMatches(Callback[] callbacks, Environment env) {
        return callbacks.length == 1
                && callbacks[0] instanceof ConnectionCheck check
                && check.configured.equals(configured(env));
    }

    private static final class ConnectionCheck implements Callback {
        final PortableDevelopmentGuard.Target configured;
        final AtomicReference<TournamentResultSchemaVerifier.Target> target =
                new AtomicReference<>();
        final AtomicInteger nextVersion = new AtomicInteger();
        final AtomicBoolean verifiedEleven = new AtomicBoolean();

        ConnectionCheck(PortableDevelopmentGuard.Target configured) {
            this.configured = configured;
        }

        void bind(TournamentResultSchemaVerifier.Target actual) {
            require(
                    configured.url().equals(actual.url()) && target.compareAndSet(null, actual),
                    "CALLBACK_TARGET_ALREADY_BOUND");
        }

        public boolean supports(Event event, Context context) {
            return event == Event.BEFORE_EACH_MIGRATE;
        }

        public boolean canHandleInTransaction(Event event, Context context) {
            return true;
        }

        public String getCallbackName() {
            return "isolated-v12-startup-verified-session";
        }

        public void handle(Event event, Context context) {
            var actual = target.get();
            require(actual != null && supports(event, context), "UNBOUND_MIGRATION_CONNECTION");
            var info = context.getMigrationInfo();
            require(
                    info != null
                            && info.getVersion() != null
                            && info.getVersion().getVersion().matches("[1-9]|10|11|12")
                            && info.getScript().startsWith("V" + info.getVersion() + "__")
                            && RuntimeMigrationSelection.repositorySources()
                                    .containsKey(info.getScript()),
                    "UNAPPROVED_MIGRATION");
            int version = Integer.parseInt(info.getVersion().getVersion());
            require(version == nextVersion.incrementAndGet(), "MIGRATION_ORDER_CHANGED");
            LocalDevelopmentV11Upgrade.verifyMigrationConnection(context.getConnection(), actual);
            if (version == 12) {

                var query =
                        new JdbcTemplate(
                                new org.springframework.jdbc.datasource.SingleConnectionDataSource(
                                        context.getConnection(), true));
                verify(query, RuntimeMigrationSelection.repositorySources(), actual, 11);
                require(verifiedEleven.compareAndSet(false, true), "V11_CHECKPOINT_REPEATED");
            }
        }
    }

    private static void require(boolean condition, String code) {
        if (!condition) throw new IllegalStateException("LOCAL_V12_STARTUP:" + code);
    }
}
