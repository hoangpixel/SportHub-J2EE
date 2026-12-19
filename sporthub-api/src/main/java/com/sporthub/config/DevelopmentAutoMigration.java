package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.*;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.*;
import org.flywaydb.core.api.callback.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

final class DevelopmentAutoMigration {
    static final String ENABLED = "sporthub.development.auto-migrate-v11";

    private DevelopmentAutoMigration() {}

    static boolean enabled(Environment env) {
        return env.getProperty(
                ENABLED,
                Boolean.class,
                env.getProperty("DB_AUTO_MIGRATE_V11", Boolean.class, false));
    }

    static boolean allowedSchema(String schema) {
        return schema != null
                && schema.matches("sporthub_dev_[a-z0-9][a-z0-9_]{0,40}")
                && !Set.of(
                                "sporthub_dev_hoang",
                                "sporthub_demo_acceptance_2026",
                                "sporthub",
                                "sporthub_manual_test",
                                "sporthub_rs_e2e",
                                "sporthub_rs_e2e_phase143b")
                        .contains(schema);
    }

    static PortableDevelopmentGuard.Target configured(Environment env) {
        require(enabled(env), "MODE_DISABLED");
        require(!LocalV12StartupTest.enabled(env), "V11_AND_V12_MODES_CONFLICT");
        require(
                !env.containsProperty(FreshLineageInstallationGate.OPERATION)
                        && !env.containsProperty(RuntimeMigrationSelection.LINEAGE),
                "REMOVE_LEGACY_OPERATION_AND_LINEAGE_SETTINGS");
        var target = PortableDevelopmentGuard.configured(env);
        require(allowedSchema(target.schema()), "DEDICATED_LOCAL_SANDBOX_REQUIRED");
        require(
                !env.containsProperty("spring.flyway.target")
                        || "11".equals(env.getProperty("spring.flyway.target")),
                "TARGET_MUST_BE_ELEVEN");
        require(
                "never".equals(env.getProperty("spring.sql.init.mode")),
                "SQL_INITIALIZERS_FORBIDDEN");
        for (String flag :
                List.of(
                        "sporthub.workflow.v2.enabled",
                        "sporthub.workflow.v2.rollout-approved",
                        "sporthub.tournament.start.rollout-approved",
                        "sporthub.tournament.results.enabled",
                        "sporthub.tournament.results.rollout-approved",
                        "sporthub.tournament.registration.enabled",
                        "sporthub.development-demo.enabled"))
            require(!env.getProperty(flag, Boolean.class, false), "RUNTIME_OR_DEMO_NOT_READY");
        RuntimeMigrationSelection.sources();
        return target;
    }

    static TournamentResultSchemaVerifier.Target identity(
            Environment env, DataSource ds, JdbcTemplate query) {
        var configured = configured(env);
        PortableDevelopmentGuard.connection(env, ds, false);
        var rows = query.queryForList(TournamentResultSchemaVerifier.IDENTITY);
        require(rows.size() == 1, "IDENTITY_UNAVAILABLE");
        var row = rows.getFirst();

        var target =
                new TournamentResultSchemaVerifier.Target(
                        configured.schema(),
                        env.getRequiredProperty("spring.datasource.username"),
                        WorkflowSchemaVerifier.text(row, "uuid"),
                        WorkflowSchemaVerifier.text(row, "version"),
                        configured.port(),
                        configured.url(),
                        WorkflowSchemaVerifier.text(row, "principal"));
        if (LocalV11WorkflowConfiguration.enabled(env))
            require(
                    LocalV11WorkflowConfiguration.SERVER_UUID.equals(target.uuid()),
                    "LOCAL_WORKFLOW_SERVER_MISMATCH");
        FreshLineageInstallationGate.identity(query, target);
        return target;
    }

    static List<SeasonRegistrationCandidate.Applied> history(JdbcTemplate query) {
        Integer count =
                query.queryForObject(
                        "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='flyway_schema_history'",
                        Integer.class);
        require(count != null && (count == 0 || count == 1), "UNKNOWN_HISTORY_OBJECT");
        return count == 0 ? List.of() : LocalDevelopmentV11Upgrade.history(query);
    }

    static int lineage(
            Map<String, byte[]> sources, List<SeasonRegistrationCandidate.Applied> rows) {
        RuntimeMigrationSelection.inventory(
                sources.entrySet().stream()
                        .map(e -> new RuntimeMigrationSelection.Source(e.getKey(), e.getValue()))
                        .toList());
        require(Set.of(0, 6, 10, 11).contains(rows.size()), "UNSUPPORTED_PARTIAL_HISTORY");
        int i = 0;
        for (var e : sources.entrySet()) {
            if (i == rows.size()) break;
            var row = rows.get(i++);
            require(
                    row.rank() == i
                            && Integer.toString(i).equals(row.version())
                            && e.getKey().equals(row.script())
                            && row.success()
                            && "SQL".equals(row.type())
                            && row.checksum()
                                    == MembershipMigrationManifest.checksum(
                                            e.getKey(),
                                            new String(e.getValue(), StandardCharsets.UTF_8)),
                    "HISTORY_CHECKSUM_OR_STATUS_MISMATCH");
        }
        return rows.size();
    }

    static void installed(
            Environment env,
            JdbcTemplate query,
            Map<String, byte[]> sources,
            TournamentResultSchemaVerifier.Target target,
            int version) {
        if (version == 0) {
            FreshLineageInstallationGate.empty(query);
            return;
        }
        if (version == 6) {
            LocalDevelopmentV11Upgrade.verifySix(
                    env, query::queryForList, sources, target.definer());
            return;
        }
        if (version == 10) {
            var nine = new LinkedHashMap<>(sources);
            nine.remove(TournamentResultSchemaVerifier.SCRIPT);
            byte[] ten = nine.remove(TournamentStartSchemaVerifier.SCRIPT);
            TournamentStartSchemaVerifier.verify(
                    query::queryForList, nine, ten, target.schema(), target.user());
            TournamentStartSchemaVerifier.verifyDefiners(
                    query::queryForList, nine, ten, target.definer());
            return;
        }
        require(version == 11, "UNSUPPORTED_SCHEMA");
        TournamentResultSchemaVerifier.verify(
                query::queryForList,
                sources,
                sources.get(TournamentResultSchemaVerifier.SCRIPT),
                target);
    }

    static void verifyInstalled(Environment env, DataSource ds) {
        var query = new JdbcTemplate(ds);
        var target = identity(env, ds, query);
        var sources = RuntimeMigrationSelection.sources();
        require(lineage(sources, history(query)) == 11, "V11_REQUIRED");
        installed(env, query, sources, target, 11);
    }

    static void pending(MigrationInfo[] rows, Map<String, byte[]> sources, int applied) {
        require(rows.length == 11, "EXACT_ELEVEN_SOURCE_INVENTORY_REQUIRED");
        int i = 0;
        for (var e : sources.entrySet()) {
            var row = rows[i++];
            require(
                    row != null
                            && row.getVersion() != null
                            && Integer.toString(i).equals(row.getVersion().getVersion())
                            && e.getKey().equals(row.getScript())
                            && row.getChecksum() != null
                            && row.getChecksum()
                                    == MembershipMigrationManifest.checksum(
                                            e.getKey(),
                                            new String(e.getValue(), StandardCharsets.UTF_8))
                            && row.getState()
                                    == (i <= applied
                                            ? MigrationState.SUCCESS
                                            : MigrationState.PENDING),
                    "SOURCE_OR_RESOLVER_DRIFT");
        }
    }

    static void execute(Environment env, DataSource ds, Flyway flyway, AtomicBoolean attempted) {
        require(attempted.compareAndSet(false, true), "ATTEMPT_ALREADY_USED_STOP_WITHOUT_RETRY");
        String stage = "CONFIGURATION";
        try {
            configured(env);
            FreshLineageInstallationGate.configuration(env, ds, flyway.getConfiguration());
            var query = new JdbcTemplate(ds);
            stage = "IDENTITY";
            var target = identity(env, ds, query);
            var sources = RuntimeMigrationSelection.sources();
            stage = "HISTORY";
            int version = lineage(sources, history(query));
            stage = "PRIVILEGES";
            if (version < 11) FreshLineageInstallationGate.privileges(query, target);
            stage = "SCHEMA_V" + version;
            installed(env, query, sources, target, version);
            if (version == 11) {
                stage = "VALIDATE_V11";
                flyway.validate();
                return;
            }
            stage = "PENDING";
            pending(flyway.info().all(), sources, version);
            require(flyway.info().applied().length == version, "APPLIED_HISTORY_CHANGED");
            require(lineage(sources, history(query)) == version, "HISTORY_CHANGED");
            FreshLineageInstallationGate.identity(query, target);
            installed(env, query, sources, target, version);
            var callback = (ConnectionCheck) flyway.getConfiguration().getCallbacks()[0];
            callback.bind(target, version, sources);
            stage = "MIGRATE";
            require(
                    flyway.migrate().migrationsExecuted == 11 - version,
                    "MIGRATION_COUNT_MISMATCH");
            stage = "POSTFLIGHT";
            require(lineage(sources, history(query)) == 11, "INCOMPLETE_POSTFLIGHT_HISTORY");
            installed(env, query, sources, target, 11);
            flyway.validate();
        } catch (RuntimeException failure) {
            throw FreshLineageInstallationGate.diagnostic("DEV_AUTO_" + stage, failure);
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
        Map<String, byte[]> sources;
        int applied;

        ConnectionCheck(PortableDevelopmentGuard.Target configured) {
            this.configured = configured;
        }

        void bind(
                TournamentResultSchemaVerifier.Target identity,
                int applied,
                Map<String, byte[]> sources) {
            require(
                    configured.schema().equals(identity.schema())
                            && configured.url().equals(identity.url())
                            && target.compareAndSet(null, identity),
                    "MIGRATION_CONNECTION_ALREADY_BOUND_OR_WRONG_TARGET");
            this.applied = applied;
            this.sources = sources;
        }

        public boolean supports(Event event, Context context) {
            return event == Event.BEFORE_EACH_MIGRATE;
        }

        public boolean canHandleInTransaction(Event event, Context context) {
            return true;
        }

        public String getCallbackName() {
            return "dev-auto-v11-verified-session";
        }

        public void handle(Event event, Context context) {
            var identity = target.get();
            require(supports(event, context) && identity != null, "UNBOUND_MIGRATION_SESSION");
            var info = context.getMigrationInfo();
            require(info != null && info.getVersion() != null, "MISSING_MIGRATION_IDENTITY");
            String version = info.getVersion().getVersion();
            require(
                    version.matches("[1-9]|10|11")
                            && Integer.parseInt(version) > applied
                            && sources.containsKey(info.getScript())
                            && info.getScript().startsWith("V" + version + "__"),
                    "UNAPPROVED_MIGRATION");
            LocalDevelopmentV11Upgrade.verifyMigrationConnection(context.getConnection(), identity);
        }
    }

    private static void require(boolean ok, String code) {
        if (!ok) throw new IllegalStateException("DEV_AUTO_V11:" + code);
    }
}
