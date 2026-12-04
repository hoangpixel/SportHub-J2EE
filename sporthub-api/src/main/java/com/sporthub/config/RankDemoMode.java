package com.sporthub.config;

import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.callback.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

public final class RankDemoMode {
    public static final String SCHEMA = "sporthub_rank_demo",
            ENABLED = "sporthub.development.rank-demo";

    private RankDemoMode() {}

    public static boolean enabled(Environment env) {
        return env.getProperty(ENABLED, Boolean.class, false);
    }

    public static boolean install(Environment env) {
        return enabled(env)
                && env.getProperty("sporthub.development.rank-demo-install", Boolean.class, false);
    }

    static void configured(Environment env) {
        var t = PortableDevelopmentGuard.configured(env);
        require(
                enabled(env) && SCHEMA.equals(t.schema()) && t.port() == 3306,
                "EXACT_DEMO_TARGET_REQUIRED");
        require(
                (install(env) ? "rank_demo_migrator" : "rank_demo_runtime")
                        .equals(env.getProperty("spring.datasource.username")),
                "EXACT_DEMO_PRINCIPAL_REQUIRED");
        require(
                !install(env)
                        || !env.getProperty("app.demo-accounts.enabled", Boolean.class, false)
                                && !LocalV11WorkflowConfiguration.enabled(env)
                                && !env.getProperty(
                                        "sporthub.team.membership.enabled", Boolean.class, false),
                "BOOTSTRAP_WRITERS_MUST_BE_OFF");
    }

    static void install(Environment env, DataSource ds, Flyway flyway) {
        configured(env);
        var q = new JdbcTemplate(ds);
        var sources = RuntimeMigrationSelection.repositorySources();
        var target = LocalV12Application.target(env);
        PortableDevelopmentGuard.connection(env, ds, false);
        FreshLineageInstallationGate.identity(q, target);
        FreshLineageInstallationGate.privileges(q, target);
        var history = DevelopmentAutoMigration.history(q);
        if (RankTerminalSchemaVerifier.enabled(env)) {
            require(
                    history.size() == 12 || history.size() == 13,
                    "V13_REQUIRES_COMPLETE_V12_OR_V13");
            if (history.size() == 13) {
                RankTerminalSchemaVerifier.history(
                        RuntimeMigrationSelection.sources(),
                        sources.get(TournamentUnrankedSchemaVerifier.SCRIPT),
                        history);
                return;
            }
            TournamentUnrankedSchemaVerifier.verify(
                    q::queryForList,
                    RuntimeMigrationSelection.sources(),
                    sources.get(TournamentUnrankedSchemaVerifier.SCRIPT),
                    target);
            require(flyway.migrate().migrationsExecuted == 1, "EXACT_FORWARD_V13_REQUIRED");
            return;
        }
        if (history.size() == 12) {
            TournamentUnrankedSchemaVerifier.history(
                    RuntimeMigrationSelection.sources(),
                    sources.get(TournamentUnrankedSchemaVerifier.SCRIPT),
                    history);
            return;
        }
        if (history.size() == 11) {
            TournamentResultSchemaVerifier.verify(
                    q::queryForList,
                    RuntimeMigrationSelection.sources(),
                    sources.get(TournamentResultSchemaVerifier.SCRIPT),
                    target);
        } else {
            require(history.isEmpty(), "PARTIAL_HISTORY_STOP_WITHOUT_RETRY");
            FreshLineageInstallationGate.empty(q);
        }
        require(
                flyway.getConfiguration().getDataSource() == ds
                        && flyway.getConfiguration().getConnectRetries() == 0
                        && flyway.getConfiguration().getLockRetryCount() == 0,
                "SINGLE_OWNER_NO_RETRY_REQUIRED");
        require(
                flyway.migrate().migrationsExecuted == 12 - history.size(),
                "EXACT_REMAINING_MIGRATIONS_REQUIRED");
    }

    static Callback callback(Environment env) {
        return new MigrationSession(env);
    }

    static boolean callbackMatches(Callback[] callbacks, Environment env) {
        return install(env)
                ? callbacks.length == 1 && callbacks[0] instanceof MigrationSession
                : callbacks.length == 0;
    }

    private static final class MigrationSession implements Callback {
        private final Environment env;
        private int next;
        private final AtomicBoolean attempted = new AtomicBoolean();

        MigrationSession(Environment env) {
            this.env = env;
        }

        public boolean supports(Event event, Context context) {
            return event == Event.BEFORE_MIGRATE || event == Event.BEFORE_EACH_MIGRATE;
        }

        public boolean canHandleInTransaction(Event event, Context context) {
            return true;
        }

        public String getCallbackName() {
            return "exact-rank-demo-migration-session";
        }

        public void handle(Event event, Context context) {
            var target = LocalV12Application.target(env);
            if (event == Event.BEFORE_MIGRATE) {
                require(attempted.compareAndSet(false, true), "ATTEMPT_USED_STOP_WITHOUT_RETRY");
                next =
                        DevelopmentAutoMigration.history(
                                        new JdbcTemplate(
                                                new org.springframework.jdbc.datasource
                                                        .SingleConnectionDataSource(
                                                        context.getConnection(), true)))
                                .size();
                require(
                        next == 0
                                || next == 11
                                || (RankTerminalSchemaVerifier.enabled(env) && next == 12),
                        "PARTIAL_HISTORY_STOP_WITHOUT_RETRY");
                return;
            }
            require(
                    context.getMigrationInfo() != null
                            && Integer.toString(++next)
                                    .equals(context.getMigrationInfo().getVersion().getVersion()),
                    "MIGRATION_ORDER_CHANGED");
            LocalDevelopmentV11Upgrade.verifyMigrationConnection(context.getConnection(), target);
            if (next == 13)
                TournamentUnrankedSchemaVerifier.verify(
                        new JdbcTemplate(
                                        new org.springframework.jdbc.datasource
                                                .SingleConnectionDataSource(
                                                context.getConnection(), true))
                                ::queryForList,
                        RuntimeMigrationSelection.sources(),
                        RuntimeMigrationSelection.repositorySources()
                                .get(TournamentUnrankedSchemaVerifier.SCRIPT),
                        target);
            if (next == 12) {
                var q =
                        new JdbcTemplate(
                                new org.springframework.jdbc.datasource.SingleConnectionDataSource(
                                        context.getConnection(), true));
                TournamentResultSchemaVerifier.verify(
                        q::queryForList,
                        RuntimeMigrationSelection.sources(),
                        RuntimeMigrationSelection.sources()
                                .get(TournamentResultSchemaVerifier.SCRIPT),
                        target);
            }
        }
    }

    private static void require(boolean value, String reason) {
        if (!value) throw new IllegalStateException("RANK_DEMO:" + reason);
    }
}
