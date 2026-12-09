package com.sporthub.config;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration(proxyBeanMethods = false)
@Profile("runtime")
public class CloudRuntime {
    static final int VERSION = SupportVisibilityMigration.VERSION;
    static final String TRIGGER_VIEW = "sporthub_runtime_trigger_metadata";
    static final String TRIGGER_FUNCTION = "sporthub_runtime_trigger_rows";
    static final String TRIGGER_COLUMNS =
            "TRIGGER_NAME,EVENT_OBJECT_TABLE,ACTION_TIMING,EVENT_MANIPULATION,ACTION_STATEMENT,ACTION_ORDER,DEFINER,TRIGGER_SCHEMA";
    private static final String TRIGGER_SOURCE =
            " FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE()";
    private static final String MEMBERSHIP_TRIGGER_SOURCE = " FROM team_membership_schema_triggers";
    private static final Pattern GRANT =
            Pattern.compile("GRANT ([A-Z ,]+) ON `([^`]+)`\\.(?:`([A-Za-z0-9_]+)`|\\*) TO .+");

    public static boolean active(Environment env) {
        return Arrays.equals(env.getActiveProfiles(), new String[] {"runtime"});
    }

    static boolean team(Environment env) {
        return active(env) || DevelopmentV13Bootstrap.runtime(env);
    }

    static TournamentResultSchemaVerifier.Target configured(Environment env) {
        require(active(env), "EXCLUSIVE_PROFILE_REQUIRED");
        for (String key :
                List.of(
                        "spring.flyway.enabled",
                        "spring.liquibase.enabled",
                        "sporthub.seed.enabled",
                        "app.demo-accounts.enabled",
                        "spring.batch.job.enabled",
                        "app.migration.production-enabled",
                        "sporthub.migration.enabled",
                        "sporthub.development.v12-application",
                        "sporthub.payment.mock-enabled",
                        "DB_AUTO_MIGRATE_V11",
                        "DB_AUTO_MIGRATE_V13",
                        "DB_AUTO_MIGRATE_V15",
                        "LOCAL_V12_STARTUP_TEST")) {
            require(!env.getProperty(key, Boolean.class, false), "STARTUP_WRITES_FORBIDDEN");
        }
        require(
                !DevelopmentV13Bootstrap.enabled(env)
                        && !DevelopmentAutoMigration.enabled(env)
                        && !LocalV12StartupTest.enabled(env)
                        && !RankDemoMode.enabled(env)
                        && !FreshLineageInstallationGate.requested(env),
                "MIGRATION_MODE_FORBIDDEN");
        String origin = env.getProperty("FRONTEND_ORIGIN", "");
        try {
            var uri = URI.create(origin);
            require(
                    "https".equals(uri.getScheme())
                            && uri.getHost() != null
                            && uri.getHost().contains(".")
                            && uri.getRawUserInfo() == null
                            && uri.getRawQuery() == null
                            && uri.getRawFragment() == null
                            && uri.getRawPath().isEmpty(),
                    "HTTPS_FRONTEND_ORIGIN_REQUIRED");
        } catch (IllegalArgumentException invalid) {
            throw new IllegalStateException("CLOUD_RUNTIME:HTTPS_FRONTEND_ORIGIN_REQUIRED");
        }
        require(
                "validate".equals(env.getProperty("spring.jpa.hibernate.ddl-auto"))
                        && "never".equals(env.getProperty("spring.sql.init.mode"))
                        && "never".equals(env.getProperty("spring.batch.jdbc.initialize-schema"))
                        && "UTC"
                                .equals(
                                        env.getProperty(
                                                "spring.jpa.properties.hibernate.jdbc.time_zone")),
                "VALIDATION_CONFIGURATION_REQUIRED");
        for (String key :
                List.of(
                        "spring.datasource.hikari.jdbc-url",
                        "spring.datasource.hikari.username",
                        "spring.datasource.hikari.password",
                        "spring.datasource.hikari.connection-init-sql",
                        "spring.flyway.url",
                        "spring.flyway.user",
                        "spring.flyway.password",
                        "spring.flyway.init-sqls",
                        "spring.flyway.target",
                        "spring.jpa.properties.hibernate.hbm2ddl.auto",
                        RuntimeMigrationSelection.LINEAGE)) {
            require(!env.containsProperty(key), "DATASOURCE_OR_VALIDATION_OVERRIDE_FORBIDDEN");
        }
        String url = env.getProperty("spring.datasource.url", "");
        String schema = env.getProperty("sporthub.runtime.schema", "");
        String user = env.getProperty("spring.datasource.username", "");
        String principal = env.getProperty("sporthub.runtime.principal", "");
        String definer = env.getProperty("sporthub.runtime.definer", "");
        require(
                schema.matches("sporthub_[a-z0-9_]{1,50}")
                        && !user.equalsIgnoreCase("root")
                        && user.matches("[A-Za-z][A-Za-z0-9_]{2,31}")
                        && principal.startsWith(user + "@")
                        && principal.matches("[A-Za-z][A-Za-z0-9_]+@[%A-Za-z0-9_.:-]+")
                        && definer.matches("[A-Za-z][A-Za-z0-9_]+@[%A-Za-z0-9_.:-]+")
                        && !definer.toLowerCase(Locale.ROOT).startsWith("root@")
                        && !definer.startsWith(user + "@")
                        && !env.getProperty("spring.datasource.password", "").isBlank(),
                "EXACT_NON_ROOT_IDENTITIES_REQUIRED");
        String prefix = "jdbc:mysql://mysql:3306/" + schema + "?";
        require(url.startsWith(prefix), "EXACT_COMPOSE_TARGET_REQUIRED");
        var options = Arrays.asList(url.substring(prefix.length()).split("&", -1));
        require(
                options.size() == 4
                        && Set.copyOf(options)
                                .equals(
                                        Set.of(
                                                "connectionTimeZone=%2B00%3A00",
                                                "forceConnectionTimeZoneToSession=true",
                                                "sslMode=DISABLED",
                                                "allowPublicKeyRetrieval=true")),
                "JDBC_OPTION_MISMATCH");
        return new TournamentResultSchemaVerifier.Target(
                schema,
                user,
                env.getProperty("sporthub.runtime.server-uuid"),
                env.getProperty("sporthub.runtime.mysql-version"),
                3306,
                url,
                definer,
                3306,
                true);
    }

    @Bean
    static BeanFactoryPostProcessor runtimeBeforeDatasource(Environment env) {
        return factory -> {
            configured(env);
            var emf = factory.getBeanDefinition("entityManagerFactory");
            var dependencies = emf.getDependsOn();
            var all = new java.util.LinkedHashSet<String>();
            if (dependencies != null) all.addAll(Arrays.asList(dependencies));
            all.add("installedCloudSchema");
            emf.setDependsOn(all.toArray(String[]::new));
        };
    }

    record Installed() {}

    @Bean
    Installed installedCloudSchema(Environment env, DataSource ds) {
        verifyInstalled(env, ds);
        Flyway flyway = RuntimeMigrationSelection.cloudValidator(ds);
        flyway.validate();
        return new Installed();
    }

    static void verifyInstalled(Environment env, DataSource ds) {
        var target = configured(env);
        try (var connection = ds.getConnection()) {
            require(
                    target.url().equals(connection.getMetaData().getURL())
                            && target.schema().equals(connection.getCatalog()),
                    "CONNECTION_TARGET_CHANGED");
        } catch (java.sql.SQLException failure) {
            throw new IllegalStateException("CLOUD_RUNTIME:CONNECTION_CHECK_FAILED");
        }
        var jdbc =
                new JdbcTemplate(ds) {
                    @Override
                    public List<Map<String, Object>> queryForList(String sql) {
                        return super.queryForList(metadataSql(sql));
                    }
                };
        verifySchema(env, jdbc::queryForList, target);
        DevelopmentV13Bootstrap.verifyVenueExtensions(jdbc, VERSION);
        require(
                jdbc.queryForObject(
                                "SELECT COUNT(*) FROM users WHERE status='ACTIVE' AND (username IN ('admin01','owner01','staff01') OR username REGEXP '^user(0[1-9]|1[0-9]|20)$' OR email REGEXP '^(admin01|owner01|staff01|user(0[1-9]|1[0-9]|20))@example[.]com$')",
                                Long.class)
                        == 0,
                "ACTIVE_DEMO_IDENTITIES_FORBIDDEN");
    }

    static void verifySchema(
            Environment env,
            Function<String, List<Map<String, Object>>> query,
            TournamentResultSchemaVerifier.Target target) {
        var identities = query.apply(TournamentResultSchemaVerifier.IDENTITY);
        TournamentResultSchemaVerifier.identity(identities, target);
        require(
                env.getRequiredProperty("sporthub.runtime.principal")
                        .equals(WorkflowSchemaVerifier.text(identities.getFirst(), "principal")),
                "AUTHENTICATED_PRINCIPAL_CHANGED");
        var metadata =
                query.apply(
                        "SELECT VIEW_DEFINITION,SECURITY_TYPE,DEFINER FROM information_schema.VIEWS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='"
                                + TRIGGER_VIEW
                                + "'");
        require(
                metadata.size() == 1
                        && "DEFINER"
                                .equals(
                                        WorkflowSchemaVerifier.text(
                                                metadata.getFirst(), "SECURITY_TYPE"))
                        && target.definer()
                                .equals(WorkflowSchemaVerifier.text(metadata.getFirst(), "DEFINER"))
                        && triggerViewMatches(
                                WorkflowSchemaVerifier.text(metadata.getFirst(), "VIEW_DEFINITION"),
                                target.schema()),
                "TRIGGER_METADATA_VIEW_REJECTED");
        var routines =
                query.apply(
                        "SELECT ROUTINE_NAME,ROUTINE_DEFINITION,ROUTINE_TYPE,SECURITY_TYPE,SQL_DATA_ACCESS,DEFINER,DTD_IDENTIFIER "
                                + "FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA=DATABASE()");
        require(routines.size() == 1, "TRIGGER_METADATA_FUNCTION_REQUIRED");
        var routine = routines.getFirst();
        require(
                TRIGGER_FUNCTION.equals(WorkflowSchemaVerifier.text(routine, "ROUTINE_NAME"))
                        && "FUNCTION".equals(WorkflowSchemaVerifier.text(routine, "ROUTINE_TYPE"))
                        && "DEFINER".equals(WorkflowSchemaVerifier.text(routine, "SECURITY_TYPE"))
                        && "READS SQL DATA"
                                .equals(WorkflowSchemaVerifier.text(routine, "SQL_DATA_ACCESS"))
                        && target.definer().equals(WorkflowSchemaVerifier.text(routine, "DEFINER"))
                        && "longtext"
                                .equalsIgnoreCase(
                                        WorkflowSchemaVerifier.text(routine, "DTD_IDENTIFIER"))
                        && triggerFunctionMatches(
                                WorkflowSchemaVerifier.text(routine, "ROUTINE_DEFINITION"),
                                target.schema()),
                "TRIGGER_METADATA_FUNCTION_REJECTED");
        var sources = sources();
        verifyHistory(LocalDevelopmentV11Upgrade.history(query));
        var prefix = RuntimeMigrationSelection.sources();
        TournamentUnrankedSchemaVerifier.verifyForward(
                sql -> query.apply(metadataSql(sql)),
                prefix,
                sources.get(TournamentUnrankedSchemaVerifier.SCRIPT),
                target,
                new String(
                        sources.get(RankTerminalSchemaVerifier.SCRIPT),
                        java.nio.charset.StandardCharsets.UTF_8),
                true,
                true,
                true);
    }

    static Map<String, byte[]> sources() {
        var sources = DevelopmentV13Bootstrap.integratedSources(true);
        require(sources.size() == VERSION, "PINNED_SOURCE_INVENTORY_CHANGED");
        return sources;
    }

    static void verifyHistory(List<SeasonRegistrationCandidate.Applied> history) {
        require(history.size() == VERSION, "EXACT_" + VERSION + "_HISTORY_REQUIRED");
        DevelopmentV13Bootstrap.history(sources(), history);
    }

    static String metadataSql(String sql) {
        if (!sql.startsWith("SELECT ")) return sql;
        if (sql.endsWith(MEMBERSHIP_TRIGGER_SOURCE)) {
            return sql.substring(0, sql.length() - MEMBERSHIP_TRIGGER_SOURCE.length())
                    + " FROM "
                    + TRIGGER_VIEW
                    + " WHERE TRIGGER_SCHEMA=DATABASE() AND EVENT_OBJECT_TABLE IN ('team_members','team_membership_audits')";
        }
        return sql.replace(
                TRIGGER_SOURCE, " FROM " + TRIGGER_VIEW + " WHERE TRIGGER_SCHEMA=DATABASE()");
    }

    static String triggerViewDefinition() {
        var names = TRIGGER_COLUMNS.split(",");
        var fields =
                List.of(
                        "VARCHAR(64)",
                        "VARCHAR(64)",
                        "VARCHAR(6)",
                        "VARCHAR(6)",
                        "LONGTEXT",
                        "INT",
                        "VARCHAR(288)",
                        "VARCHAR(64)");
        var projections = new java.util.ArrayList<String>();
        var columns = new java.util.ArrayList<String>();
        for (int i = 0; i < names.length; i++) {
            String name = names[i];
            String field = fields.get(i);
            projections.add("j." + name);
            columns.add(
                    name
                            + " "
                            + field
                            + ("INT".equals(field) ? "" : " CHARACTER SET utf8mb4")
                            + " PATH '$."
                            + name
                            + "' ERROR ON EMPTY ERROR ON ERROR");
        }
        return "SELECT "
                + String.join(",", projections)
                + " FROM JSON_TABLE("
                + TRIGGER_FUNCTION
                + "(),'$[*]' COLUMNS ("
                + String.join(",", columns)
                + ")) j";
    }

    static boolean triggerViewMatches(String definition, String schema) {
        String actual =
                canonicalMetadata(definition)
                        .replace(schema + "." + TRIGGER_FUNCTION, TRIGGER_FUNCTION)
                        .replace(")asj", ")j");
        for (String name : TRIGGER_COLUMNS.toLowerCase(Locale.ROOT).split(",")) {
            actual = actual.replace("j." + name + "as" + name, "j." + name);
        }

        return actual.replace("action_ordersignedpath", "action_orderintpath")
                .equals(canonicalMetadata(triggerViewDefinition()));
    }

    static String triggerFunctionDefinition(String schema) {
        var entries =
                Arrays.stream(TRIGGER_COLUMNS.split(","))
                        .map(name -> "'" + name + "'," + name)
                        .toList();
        return "RETURN (SELECT JSON_ARRAYAGG(JSON_OBJECT("
                + String.join(",", entries)
                + ")) FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA='"
                + schema
                + "')";
    }

    static boolean triggerFunctionMatches(String definition, String schema) {
        return canonicalMetadata(definition)
                .equals(canonicalMetadata(triggerFunctionDefinition(schema)));
    }

    private static String canonicalMetadata(String definition) {
        return definition
                .replace("`", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", "")
                .replace("_utf8mb4'", "'")
                .replace("_utf8mb3'", "'");
    }

    private static final Set<String> WRITE_WITHOUT_DELETE =
            Set.of(
                    BookingAttendanceMigration.TABLE,
                    RecurringBookingMigration.TABLE,
                    RecurringBookingRequestMigration.TABLE,
                    BookingRefundRequestMigration.TABLE,
                    SupportVisibilityMigration.TABLE);

    static void requireGrants(List<Map<String, Object>> rows, String schema) {
        boolean read = false;
        boolean routineRead = false;
        var writes = new java.util.HashMap<String, Set<String>>();
        String escaped = schema.replace("_", "\\_");
        for (var row : rows) {
            String grant = String.valueOf(row.values().iterator().next());
            if (grant.startsWith("GRANT USAGE ON *.* TO ") && !grant.contains("WITH GRANT OPTION"))
                continue;
            if (grant.startsWith("GRANT SHOW_ROUTINE ON *.* TO ")
                    && !grant.contains("WITH GRANT OPTION")) {
                routineRead = true;
                continue;
            }
            var parsed = GRANT.matcher(grant);
            require(
                    parsed.matches() && !grant.contains("WITH GRANT OPTION"),
                    "UNSAFE_RUNTIME_GRANT");
            var privileges = Set.copyOf(Arrays.asList(parsed.group(1).split(",\\s*")));
            String table = parsed.group(3);
            if (table == null) {
                require(
                        escaped.equals(parsed.group(2))
                                && Set.of("SELECT", "SHOW VIEW").containsAll(privileges),
                        "UNSAFE_SCHEMA_GRANT");
                read |= privileges.containsAll(Set.of("SELECT", "SHOW VIEW"));
            } else {
                String name = table.toLowerCase(Locale.ROOT);
                require(
                        schema.equals(parsed.group(2))
                                && Set.of("SELECT", "INSERT", "UPDATE", "DELETE")
                                        .containsAll(privileges)
                                && !Set.of(
                                                "flyway_schema_history",
                                                TRIGGER_VIEW,
                                                "team_membership_schema_triggers")
                                        .contains(name)
                                && (!name.equals("team_membership_audits")
                                        || Set.of("INSERT", "SELECT").containsAll(privileges))
                                && (!WRITE_WITHOUT_DELETE.contains(name)
                                        || Set.of("INSERT", "SELECT", "UPDATE")
                                                .containsAll(privileges)),
                        "UNSAFE_TABLE_GRANT");
                writes.computeIfAbsent(name, ignored -> new java.util.HashSet<>())
                        .addAll(privileges);
            }
        }
        require(read, "SCHEMA_READ_GRANTS_REQUIRED");
        require(routineRead, "SCHEMA_ROUTINE_DEFINITION_GRANT_REQUIRED");
        require(writes.getOrDefault(BookingRefundRequestMigration.TABLE, Set.of()).containsAll(Set.of("INSERT", "UPDATE")),
                "REQUIRED_TABLE_WRITE_GRANT_MISSING:" + BookingRefundRequestMigration.TABLE);
        require(writes.getOrDefault(SupportVisibilityMigration.TABLE, Set.of()).containsAll(Set.of("INSERT", "UPDATE")),
                "REQUIRED_TABLE_WRITE_GRANT_MISSING:" + SupportVisibilityMigration.TABLE);
        Map.of(
                        "sports",
                        Set.of("UPDATE"),
                        "users",
                        Set.of("UPDATE"),
                        "teams",
                        Set.of("UPDATE"),
                        "team_members",
                        Set.of("INSERT", "UPDATE"),
                        "team_membership_audits",
                        Set.of("INSERT"),
                        BookingAttendanceMigration.TABLE,
                        Set.of("INSERT", "UPDATE"),
                        RecurringBookingMigration.TABLE,
                        Set.of("INSERT", "UPDATE"),
                        RecurringBookingRequestMigration.TABLE,
                        Set.of("INSERT", "UPDATE"),
                        "bookings",
                        Set.of("INSERT", "UPDATE"),
                        "payments",
                        Set.of("INSERT", "UPDATE"))
                .forEach(
                        (table, required) ->
                                require(
                                        writes.getOrDefault(table, Set.of()).containsAll(required),
                                        "REQUIRED_TABLE_WRITE_GRANT_MISSING:" + table));
    }

    static void require(boolean condition, String code) {
        if (!condition) throw new IllegalStateException("CLOUD_RUNTIME:" + code);
    }
}
