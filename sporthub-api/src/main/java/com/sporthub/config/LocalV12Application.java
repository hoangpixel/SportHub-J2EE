package com.sporthub.config;

import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

public final class LocalV12Application {
    public static final String ENABLED = "sporthub.development.v12-application";
    public static final String SCHEMA = "sporthub_dev_v12_manual_sandbox";

    private LocalV12Application() {}

    public static boolean enabled(Environment env) {
        return env.getProperty(ENABLED, Boolean.class, false) || RankDemoMode.enabled(env);
    }

    static void configured(Environment env) {
        require(
                enabled(env)
                        && !DevelopmentAutoMigration.enabled(env)
                        && !LocalV12StartupTest.enabled(env)
                        && !FreshLineageInstallationGate.requested(env)
                        && !env.containsProperty(RuntimeMigrationSelection.LINEAGE)
                        && !env.containsProperty(V12RolloutPreparation.OPERATION),
                "MODE_CONFLICT");
        var target = PortableDevelopmentGuard.configured(env);
        require(
                RankDemoMode.enabled(env)
                        || !env.getProperty("app.demo-accounts.enabled", Boolean.class, false),
                "DEMO_ACCOUNTS_UNAPPROVED");
        if (RankDemoMode.enabled(env)) RankDemoMode.configured(env);
        else
            require(
                    SCHEMA.equals(target.schema())
                            && target.port() == 3306
                            && "v12_manual_runtime"
                                    .equals(env.getProperty("spring.datasource.username")),
                    "EXACT_RUNTIME_TARGET_REQUIRED");
        require(
                target.url().contains("connectionTimeZone=%2B00%3A00")
                        && target.url().contains("forceConnectionTimeZoneToSession=true"),
                "UTC_REQUIRED");
        require("never".equals(env.getProperty("spring.sql.init.mode")), "SQL_INIT_FORBIDDEN");
        for (String flag :
                new String[] {
                    "sporthub.development-demo.enabled",
                    "sporthub.tournament.results.enabled",
                    "sporthub.tournament.results.rollout-approved",
                    "sporthub.workflow.v2.enabled",
                    "sporthub.workflow.v2.rollout-approved"
                })
            require(!env.getProperty(flag, Boolean.class, false), "UNAPPROVED_WRITER_OR_SEEDER");
    }

    static TournamentResultSchemaVerifier.Target target(Environment env) {
        configured(env);
        var configured = PortableDevelopmentGuard.configured(env);
        return new TournamentResultSchemaVerifier.Target(
                RankDemoMode.enabled(env) ? RankDemoMode.SCHEMA : SCHEMA,
                RankDemoMode.enabled(env)
                        ? env.getRequiredProperty("spring.datasource.username")
                        : "v12_manual_runtime",
                LocalV11WorkflowConfiguration.SERVER_UUID,
                "8.0.46",
                3306,
                configured.url(),
                RankDemoMode.enabled(env)
                        ? "rank_demo_migrator@localhost"
                        : "v12_manual_migrator@localhost");
    }

    public static void verify(Environment env, DataSource ds) {
        var target = target(env);
        PortableDevelopmentGuard.connection(env, ds, false);
        RankTerminalSchemaVerifier.verifySelected(
                env,
                new JdbcTemplate(ds)::queryForList,
                RuntimeMigrationSelection.sources(),
                RuntimeMigrationSelection.repositorySources()
                        .get(TournamentUnrankedSchemaVerifier.SCRIPT),
                target);
    }

    static void validate(Environment env, DataSource ds, Flyway flyway) {
        configured(env);
        RuntimeMigrationSelection.requireSelection(env, flyway.getConfiguration());
        var c = flyway.getConfiguration();
        require(
                c.getDataSource() == ds
                        && c.isCleanDisabled()
                        && !c.isBaselineOnMigrate()
                        && !c.isCreateSchemas()
                        && !c.isOutOfOrder()
                        && c.getTarget() != null
                        && (RankTerminalSchemaVerifier.enabled(env) ? "13" : "12")
                                .equals(c.getTarget().getVersion())
                        && c.getSchemas().length == 0
                        && c.getDefaultSchema() == null
                        && "flyway_schema_history".equals(c.getTable())
                        && RankDemoMode.callbackMatches(c.getCallbacks(), env),
                "FLYWAY_CONFIGURATION_CHANGED");
        if (RankDemoMode.install(env)) RankDemoMode.install(env, ds, flyway);
        verify(env, ds);
        flyway.validate();
    }

    private static void require(boolean value, String reason) {
        if (!value) throw new IllegalStateException("LOCAL_V12_APPLICATION:" + reason);
    }
}
