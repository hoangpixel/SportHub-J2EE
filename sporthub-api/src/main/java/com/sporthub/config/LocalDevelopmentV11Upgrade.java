package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.*;
import org.flywaydb.core.api.callback.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

final class LocalDevelopmentV11Upgrade {
    static final String OPERATION = "UPGRADE_LOCAL_V6_V11";
    static final String SCHEMA = "sporthub_dev_rank_v11_acceptance";
    static final String CONSENT = "UPGRADE_VERIFIED_V6_TO_V11_ON_SPORT_HUB_DEV_RANK_V11_ACCEPTANCE";
    static final String P = "sporthub.workflow.migrations.";

    private LocalDevelopmentV11Upgrade() {}

    static boolean requested(Environment env) {
        return OPERATION.equals(env.getProperty(P + "operation"));
    }

    static TournamentResultSchemaVerifier.Target approval(Environment env) {
        require(
                requested(env)
                        && CONSENT.equals(env.getProperty(P + "consent"))
                        && env.getProperty(P + "local-upgrade-approved", Boolean.class, false)
                        && "11".equals(env.getProperty(RuntimeMigrationSelection.LINEAGE)),
                "EXPLICIT_LOCAL_UPGRADE_APPROVAL_REQUIRED");
        var target = PortableDevelopmentGuard.configured(env);
        require(
                SCHEMA.equals(target.schema())
                        && SCHEMA.equals(env.getProperty(P + "approved-schema")),
                "ONLY_EXACT_LOCAL_ACCEPTANCE_SCHEMA_ALLOWED");
        require(
                Integer.toString(target.port()).equals(env.getProperty(P + "approved-server-port")),
                "APPROVED_PORT_REQUIRED");
        require(
                !env.containsProperty("spring.flyway.target")
                        || "11".equals(env.getProperty("spring.flyway.target")),
                "LOCAL_UPGRADE_TARGET_MUST_BE_ELEVEN");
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
                        "app.demo-accounts.enabled",
                        "DEMO_ACCOUNTS_ENABLED",
                        "sporthub.development-demo.enabled"))
            require(
                    !env.getProperty(flag, Boolean.class, false),
                    "UNREVIEWED_RUNTIME_OR_DEMO_ACTIVATION");
        RuntimeMigrationSelection.sources();
        var result =
                new TournamentResultSchemaVerifier.Target(
                        SCHEMA,
                        env.getRequiredProperty("spring.datasource.username"),
                        env.getRequiredProperty(P + "approved-server-uuid"),
                        env.getRequiredProperty(P + "approved-mysql-version"),
                        target.port(),
                        target.url(),
                        env.getRequiredProperty(P + "migrator-definer"));
        require(
                result.definer().startsWith(result.user() + "@"),
                "EXACT_ORIGINAL_DEFINER_ACCOUNT_REQUIRED");
        return result;
    }

    static List<SeasonRegistrationCandidate.Applied> history(JdbcTemplate query) {
        return history(query::queryForList);
    }

    static List<SeasonRegistrationCandidate.Applied> history(
            java.util.function.Function<String, List<Map<String, Object>>> query) {
        return query
                .apply(
                        "SELECT installed_rank,version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank")
                .stream()
                .map(
                        r ->
                                new SeasonRegistrationCandidate.Applied(
                                        Math.toIntExact(
                                                WorkflowSchemaVerifier.number(r, "installed_rank")),
                                        WorkflowSchemaVerifier.text(r, "version"),
                                        WorkflowSchemaVerifier.text(r, "script"),
                                        Math.toIntExact(
                                                WorkflowSchemaVerifier.number(r, "checksum")),
                                        WorkflowSchemaVerifier.number(r, "success") == 1,
                                        WorkflowSchemaVerifier.text(r, "type")))
                .toList();
    }

    static int lineage(
            Map<String, byte[]> sources, List<SeasonRegistrationCandidate.Applied> facts) {
        RuntimeMigrationSelection.inventory(
                sources.entrySet().stream()
                        .map(e -> new RuntimeMigrationSelection.Source(e.getKey(), e.getValue()))
                        .toList());
        require(
                facts.size() == 6 || facts.size() == 11,
                "ONLY_SUCCESSFUL_V6_OR_V11_HISTORY_ALLOWED");
        if (facts.size() == 11) {
            TournamentResultSchemaVerifier.history(
                    sources, sources.get(TournamentResultSchemaVerifier.SCRIPT), facts);
            return 11;
        }
        int i = 0;
        for (var entry : sources.entrySet()) {
            if (i == 6) break;
            var row = facts.get(i++);
            require(
                    row.rank() == i
                            && Integer.toString(i).equals(row.version())
                            && entry.getKey().equals(row.script())
                            && row.success()
                            && "SQL".equals(row.type())
                            && row.checksum()
                                    == MembershipMigrationManifest.checksum(
                                            entry.getKey(),
                                            new String(entry.getValue(), StandardCharsets.UTF_8)),
                    "V6_HISTORY_CHECKSUM_OR_STATUS_MISMATCH");
        }
        return 6;
    }

    static void verifySix(
            Environment env,
            Function<String, List<Map<String, Object>>> query,
            Map<String, byte[]> sources) {
        verifySix(env, query, sources, approval(env).definer());
    }

    static void verifySix(
            Environment env,
            Function<String, List<Map<String, Object>>> query,
            Map<String, byte[]> sources,
            String definer) {
        var six = RuntimeMigrationManifest.load(env);
        MembershipSchemaVerifier.verifyDevelopment(env, query, six);
        Set<String> tables = new HashSet<>(Set.of("flyway_schema_history")),
                triggers = new HashSet<>();
        int i = 0;
        for (var entry : sources.entrySet()) {
            if (i++ == 6) break;
            String sql = new String(entry.getValue(), StandardCharsets.UTF_8).replace("`", "");
            Pattern.compile("(?i)CREATE TABLE (?:IF NOT EXISTS )?(\\w+)\\s*\\(")
                    .matcher(sql)
                    .results()
                    .forEach(m -> tables.add(m.group(1)));
            Pattern.compile("(?i)CREATE SQL SECURITY DEFINER VIEW (\\w+)")
                    .matcher(sql)
                    .results()
                    .forEach(m -> tables.add(m.group(1)));
            Pattern.compile("(?i)CREATE TRIGGER (\\w+)")
                    .matcher(sql)
                    .results()
                    .forEach(m -> triggers.add(m.group(1)));
        }
        var actual =
                query.apply(
                        "SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE()");
        require(
                actual.size() == tables.size()
                        && actual.stream()
                                .map(r -> WorkflowSchemaVerifier.text(r, "TABLE_NAME"))
                                .collect(java.util.stream.Collectors.toSet())
                                .equals(tables),
                "V6_UNKNOWN_OR_PARTIAL_OBJECTS");
        var installed =
                query.apply(
                        "SELECT TRIGGER_NAME,DEFINER FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE()");
        require(
                installed.size() == triggers.size()
                        && installed.stream()
                                .map(r -> WorkflowSchemaVerifier.text(r, "TRIGGER_NAME"))
                                .collect(java.util.stream.Collectors.toSet())
                                .equals(triggers),
                "V6_TRIGGER_INVENTORY_MISMATCH");
        for (var row : installed)
            require(
                    definer.equals(WorkflowSchemaVerifier.text(row, "DEFINER")),
                    "ORIGINAL_TRIGGER_DEFINER_MISMATCH");
        for (String[] scope :
                new String[][] {{"ROUTINES", "ROUTINE_SCHEMA"}, {"EVENTS", "EVENT_SCHEMA"}}) {
            var rows =
                    query.apply(
                            "SELECT COUNT(*) AS n FROM information_schema."
                                    + scope[0]
                                    + " WHERE "
                                    + scope[1]
                                    + "=DATABASE()");
            require(
                    rows.size() == 1
                            && WorkflowSchemaVerifier.value(rows.getFirst(), "n") != null
                            && WorkflowSchemaVerifier.number(rows.getFirst(), "n") == 0,
                    "V6_UNEXPECTED_ROUTINE_OR_EVENT");
        }
    }

    static void verifyInstalled(Environment env, DataSource ds) {
        var target = approval(env);
        var sources = RuntimeMigrationSelection.sources();
        PortableDevelopmentGuard.connection(env, ds, false);
        var query = new JdbcTemplate(ds);
        FreshLineageInstallationGate.identity(query, target);
        TournamentResultSchemaVerifier.verify(
                query::queryForList,
                sources,
                sources.get(TournamentResultSchemaVerifier.SCRIPT),
                target);
    }

    static void execute(Environment env, DataSource ds, Flyway flyway, AtomicBoolean attempted) {
        require(attempted.compareAndSet(false, true), "LOCAL_UPGRADE_ATTEMPT_ALREADY_USED");
        String stage = "APPROVAL";
        try {
            var target = approval(env);
            FreshLineageInstallationGate.configuration(env, ds, flyway.getConfiguration());
            var sources = RuntimeMigrationSelection.sources();
            var query = new JdbcTemplate(ds);
            stage = "IDENTITY";
            PortableDevelopmentGuard.connection(env, ds, false);
            FreshLineageInstallationGate.identity(query, target);
            stage = "HISTORY";
            int installed = lineage(sources, history(query));
            if (installed == 11) {
                stage = "VALIDATE_INSTALLED_V11";
                verifyInstalled(env, ds);
                flyway.validate();
                return;
            }
            stage = "V6_SCHEMA_AND_PRIVILEGES";
            FreshLineageInstallationGate.privileges(query, target);
            verifySix(env, query::queryForList, sources);
            stage = "PENDING_V7_V11";
            MigrationInfo[] all = flyway.info().all();
            require(all.length == 11, "EXACT_ELEVEN_SOURCE_INVENTORY_REQUIRED");
            var pending = new ArrayList<MigrationInfo>();
            int version = 0;
            for (var entry : sources.entrySet()) {
                var row = all[version++];
                require(
                        row.getVersion() != null
                                && Integer.toString(version).equals(row.getVersion().getVersion())
                                && entry.getKey().equals(row.getScript())
                                && row.getChecksum() != null
                                && row.getChecksum()
                                        == MembershipMigrationManifest.checksum(
                                                entry.getKey(),
                                                new String(
                                                        entry.getValue(), StandardCharsets.UTF_8)),
                        "SOURCE_OR_RESOLVER_DRIFT");
                require(
                        version <= 6
                                ? row.getState() == MigrationState.SUCCESS
                                : row.getState() == MigrationState.PENDING,
                        "UNEXPECTED_APPLIED_OR_PENDING_STATE");
                if (version > 6) pending.add(row);
            }
            require(
                    pending.size() == 5 && flyway.info().applied().length == 6,
                    "EXACT_V6_TO_V11_OPERATION_REQUIRED");
            stage = "FINAL_PREFLIGHT";
            FreshLineageInstallationGate.identity(query, target);
            require(lineage(sources, history(query)) == 6, "HISTORY_CHANGED");
            verifySix(env, query::queryForList, sources);
            stage = "MIGRATE_V7_V11";
            require(flyway.migrate().migrationsExecuted == 5, "EXPECTED_FIVE_MIGRATIONS");
            stage = "POSTFLIGHT";
            verifyInstalled(env, ds);
            flyway.validate();
        } catch (RuntimeException failure) {
            throw FreshLineageInstallationGate.diagnostic("LOCAL_UPGRADE_" + stage, failure);
        }
    }

    static Callback callback(Environment env) {
        return new ConnectionCheck(approval(env));
    }

    static boolean callbackMatches(Callback[] values, Environment env) {
        return values.length == 1
                && values[0] instanceof ConnectionCheck check
                && check.target.equals(approval(env));
    }

    private static final class ConnectionCheck implements Callback {
        private final TournamentResultSchemaVerifier.Target target;

        ConnectionCheck(TournamentResultSchemaVerifier.Target target) {
            this.target = target;
        }

        public boolean supports(Event event, Context context) {
            return event == Event.BEFORE_EACH_MIGRATE;
        }

        public boolean canHandleInTransaction(Event event, Context context) {
            return true;
        }

        public String getCallbackName() {
            return "verified-local-v7-v11-connection";
        }

        public void handle(Event event, Context context) {
            require(supports(event, context), "UNAPPROVED_CALLBACK_EVENT");
            var info = context.getMigrationInfo();
            require(
                    info != null
                            && info.getVersion() != null
                            && Set.of("7", "8", "9", "10", "11")
                                    .contains(info.getVersion().getVersion()),
                    "UNAPPROVED_MIGRATION_VERSION");
            verifyMigrationConnection(context.getConnection(), target);
        }
    }

    static void verifyMigrationConnection(
            Connection connection, TournamentResultSchemaVerifier.Target target) {
        try {
            require(
                    target.url().equals(connection.getMetaData().getURL())
                            && target.schema().equals(connection.getCatalog()),
                    "MIGRATION_CONNECTION_TARGET_MISMATCH");
            try (var statement = connection.createStatement();
                    var result = statement.executeQuery(TournamentResultSchemaVerifier.IDENTITY)) {
                require(result.next(), "MISSING_MIGRATION_IDENTITY");
                var row = new HashMap<String, Object>();
                for (String key :
                        List.of(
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
                                "tz")) {
                    Object value = result.getObject(key);
                    require(value != null, "MISSING_MIGRATION_SESSION_EVIDENCE");
                    row.put(key, value);
                }
                require(!result.next(), "AMBIGUOUS_MIGRATION_IDENTITY");
                TournamentResultSchemaVerifier.identity(List.of(row), target);
                require(
                        target.definer().equals(WorkflowSchemaVerifier.text(row, "principal")),
                        "MIGRATION_DEFINER_CHANGED");
            }
        } catch (SQLException error) {
            throw new IllegalStateException(
                    "LOCAL_V11_MIGRATION_CONNECTION_CHECK_FAILED_STOP_WITHOUT_RETRY");
        }
    }

    private static void require(boolean ok, String code) {
        if (!ok) throw new IllegalStateException("LOCAL_V11:" + code);
    }
}
