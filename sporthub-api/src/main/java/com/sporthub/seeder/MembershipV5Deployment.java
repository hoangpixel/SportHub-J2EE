package com.sporthub.seeder;

import com.sporthub.config.*;
import java.io.Console;
import java.sql.*;
import java.util.*;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.ResourceProvider;
import org.flywaydb.core.api.resource.LoadableResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;

public final class MembershipV5Deployment {
    public static final String SCHEMA = LocalDevelopmentTargetGuard.SCHEMA,
            UUID = LocalDevelopmentTargetGuard.SERVER_UUID;
    public static final String URL =
            "jdbc:mysql://localhost:3306/"
                    + SCHEMA
                    + "?allowMultiQueries=false&allowLoadLocalInfile=false&allowUrlInLocalInfile=false&createDatabaseIfNotExist=false&autoReconnect=false&connectionTimeZone=UTC";
    static final Set<String> MIGRATION =
            Set.of(
                    "CREATE",
                    "ALTER",
                    "INDEX",
                    "REFERENCES",
                    "SELECT",
                    "INSERT",
                    "TRIGGER",
                    "CREATE VIEW",
                    "SHOW VIEW");

    private MembershipV5Deployment() {}

    public static void main(String[] args) {
        try {
            if (args.length == 0) {
                System.out.println("MEMBERSHIP_V5_DISABLED");
                return;
            }
            require(args.length == 2 && args[0].equals("--migrate-membership-v5-once"), "COMMAND");
            var sources = sources(args[1]);
            try (var migration = credentials("Restricted V5 migrator");
                    var runtime = credentials("Separate runtime verifier")) {
                require(!migration.user.equals(runtime.user), "SEPARATE_IDENTITIES");
                var ds = datasource(migration);
                var runtimeDs = datasource(runtime);
                try {
                    deploy(ds, runtimeDs, sources);
                } finally {
                    ds.setPassword(null);
                    runtimeDs.setPassword(null);
                }
            }
        } catch (Throwable failure) {
            System.err.println("MEMBERSHIP_V5_STOP_NO_RETRY_PRESERVE_EVIDENCE");
            for (Throwable t = failure; t != null; t = t.getCause())
                if (t instanceof SQLException sql)
                    System.err.println(
                            "SQLSTATE=" + sql.getSQLState() + " VENDOR=" + sql.getErrorCode());
            System.exit(2);
        }
    }

    public static SortedMap<String, String> sources(String candidate) {
        var env = new org.springframework.core.env.StandardEnvironment();
        for (var source : env.getPropertySources().stream().toList())
            env.getPropertySources().remove(source.getName());
        env.getPropertySources()
                .addFirst(
                        new org.springframework.core.env.MapPropertySource(
                                "explicit-source",
                                Map.of("sporthub.team.membership.migration-file", candidate)));
        return MembershipMigrationManifest.load(env);
    }

    static final class Credentials implements AutoCloseable {
        final String user;
        final char[] password;

        Credentials(String user, char[] password) {
            require(
                    user != null
                            && user.matches("[a-zA-Z][a-zA-Z0-9_]{2,31}")
                            && !user.equalsIgnoreCase("root")
                            && password != null
                            && password.length > 0,
                    "CREDENTIALS");
            this.user = user;
            this.password = password.clone();
        }

        public void close() {
            Arrays.fill(password, '\0');
        }

        public String toString() {
            return "Credentials[REDACTED]";
        }
    }

    static Credentials credentials(String purpose) {
        Console console = System.console();
        require(console != null, "INTERACTIVE_CONSOLE_REQUIRED");
        String user = console.readLine(purpose + " username: ");
        char[] secret = console.readPassword(purpose + " password: ");
        try {
            return new Credentials(user, secret);
        } finally {
            if (secret != null) Arrays.fill(secret, '\0');
        }
    }

    static DriverManagerDataSource datasource(Credentials secret) {
        var ds = new DriverManagerDataSource();
        ds.setUrl(URL);
        ds.setUsername(secret.user);
        ds.setPassword(new String(secret.password));
        return ds;
    }

    public static void target(Connection c) throws SQLException {
        require(URL.equals(c.getMetaData().getURL()), "URL");
        try (var st = c.createStatement();
                var r =
                        st.executeQuery(
                                "SELECT VERSION(),@@port,@@server_uuid,DATABASE(),CURRENT_USER(),CURRENT_ROLE(),@@mandatory_roles,@@partial_revokes,@@foreign_key_checks,@@unique_checks,@@sql_mode,@@default_storage_engine")) {
            require(
                    r.next()
                            && "8.0.46".equals(r.getString(1))
                            && r.getInt(2) == 3306
                            && UUID.equals(r.getString(3))
                            && SCHEMA.equals(r.getString(4)),
                    "IDENTITY");
            require(
                    !r.getString(5).toLowerCase(Locale.ROOT).startsWith("root@")
                            && r.getString(5).endsWith("@localhost")
                            && "NONE".equals(r.getString(6))
                            && Set.of("", "NONE").contains(r.getString(7))
                            && r.getInt(8) == 0,
                    "ACCOUNT_OR_PRIVILEGE_MODE");
            require(
                    r.getInt(9) == 1
                            && r.getInt(10) == 1
                            && r.getString(11).contains("NO_ENGINE_SUBSTITUTION")
                            && (r.getString(11).contains("STRICT_TRANS_TABLES")
                                    || r.getString(11).contains("STRICT_ALL_TABLES"))
                            && "InnoDB".equalsIgnoreCase(r.getString(12)),
                    "SESSION");
        }
        try (var st =
                c.prepareStatement(
                        "SELECT DEFAULT_CHARACTER_SET_NAME,DEFAULT_COLLATION_NAME FROM information_schema.SCHEMATA WHERE SCHEMA_NAME=?")) {
            st.setString(1, SCHEMA);
            try (var r = st.executeQuery()) {
                require(
                        r.next()
                                && "utf8mb4".equals(r.getString(1))
                                && "utf8mb4_0900_ai_ci".equals(r.getString(2)),
                        "CHARSET");
            }
        }
    }

    static void history(DataSource ds, SortedMap<String, String> sources, int count) {
        var rows =
                new JdbcTemplate(ds)
                        .queryForList(
                                "SELECT version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank");
        require(rows.size() == count, "HISTORY_COUNT");
        int i = 0;
        for (var entry : sources.entrySet()) {
            if (i == count) break;
            var row = rows.get(i++);
            require(
                    Integer.toString(i).equals(row.get("version"))
                            && entry.getKey().equals(row.get("script"))
                            && row.get("checksum") instanceof Number checksum
                            && checksum.intValue()
                                    == MembershipMigrationManifest.checksum(
                                            entry.getKey(), entry.getValue())
                            && (Boolean.TRUE.equals(row.get("success"))
                                    || Integer.valueOf(1).equals(row.get("success")))
                            && "SQL".equals(row.get("type")),
                    "HISTORY_CHECKSUM");
        }
    }

    static void privileges(List<String> grants) {
        var found = new HashSet<String>();
        boolean historyUpdate = false;
        String scope = "`" + SCHEMA.replace("_", "\\_") + "`.*";
        for (String grant : grants) {
            if (grant.startsWith("GRANT USAGE ON *.* TO ") && !grant.contains("WITH GRANT OPTION"))
                continue;
            var matcher =
                    Pattern.compile("^GRANT (.+) ON (.+) TO [`][a-zA-Z0-9_]+[`]@[`]localhost[`]$")
                            .matcher(grant);
            require(matcher.matches(), "UNVERIFIABLE_GRANT");
            Set<String> permissions = new HashSet<>(Arrays.asList(matcher.group(1).split(", ")));
            if (matcher.group(2).equals(scope)) {
                require(MIGRATION.containsAll(permissions), "EXCESS_SCHEMA_GRANT");
                found.addAll(permissions);
            } else {
                require(
                        matcher.group(2).equals("`" + SCHEMA + "`.`flyway_schema_history`")
                                && permissions.equals(Set.of("SELECT", "INSERT", "UPDATE")),
                        "EXCESS_TABLE_GRANT");
                historyUpdate = true;
            }
        }
        require(found.equals(MIGRATION) && historyUpdate, "MISSING_MIGRATION_GRANTS");
    }

    public static void deploy(
            DataSource migration, DataSource runtime, SortedMap<String, String> sources) {
        var guarded = guarded(migration);
        var jdbc = new JdbcTemplate(guarded);
        history(guarded, sources, 4);
        privileges(jdbc.query("SHOW GRANTS FOR CURRENT_USER()", (r, n) -> r.getString(1)));
        int objects =
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN ('team_members','team_membership_audits','team_membership_schema_triggers')",
                        Integer.class);
        require(objects == 0, "COLLIDING_MEMBERSHIP_OBJECTS");
        require(
                jdbc.queryForObject(
                                "SELECT COUNT(*) FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE() AND TRIGGER_NAME LIKE 'tr_membership%'",
                                Integer.class)
                        == 0,
                "COLLIDING_TRIGGERS");
        boolean binaryLogging = jdbc.queryForObject("SELECT @@log_bin", Boolean.class);
        require(
                !binaryLogging
                        || jdbc.queryForObject(
                                "SELECT @@log_bin_trust_function_creators", Boolean.class),
                "TRIGGER_CREATION_SERVER_PREREQUISITE");

        var runtimeGuard = guarded(runtime);
        try (var c = runtimeGuard.getConnection()) {
            require(
                    !c.getMetaData()
                            .getUserName()
                            .equals(
                                    Objects.requireNonNull(
                                            jdbc.queryForObject(
                                                    "SELECT CURRENT_USER()", String.class))),
                    "SEPARATE_IDENTITIES");
        } catch (SQLException e) {
            throw new IllegalStateException("RUNTIME_PREFLIGHT", e);
        }
        var flyway = flyway(guarded, sources);
        var all = flyway.info().all();
        require(all.length == 5, "INVENTORY");
        var pending = flyway.info().pending();
        require(
                pending.length == 1
                        && MembershipMigrationManifest.SCRIPT.equals(pending[0].getScript())
                        && "5".equals(pending[0].getVersion().toString()),
                "V5_ONLY_PENDING");
        for (var m : all)
            require(
                    m.getVersion() != null
                            && m.getChecksum() != null
                            && sources.containsKey(m.getScript())
                            && m.getChecksum()
                                    == MembershipMigrationManifest.checksum(
                                            m.getScript(), sources.get(m.getScript())),
                    "RESOLVED_CHECKSUM");
        System.out.println("MEMBERSHIP_V5_PREFLIGHT_PASS");
        require(flyway.migrate().migrationsExecuted == 1, "EXECUTION_COUNT");
        history(guarded, sources, 5);
        flyway.validate();
        MembershipSchemaVerifier.verify(runtimeGuard, sources);
        MembershipMigrationManifest.validate(runtimeGuard, sources);
        System.out.println("MEMBERSHIP_V5_HISTORY_1_TO_5_PASS_VALIDATE_PASS_RUNTIME_SCHEMA_PASS");
    }

    public static DataSource guarded(DataSource raw) {
        return new AbstractDataSource() {
            public Connection getConnection() throws SQLException {
                var c = raw.getConnection();
                try {
                    target(c);
                    return c;
                } catch (RuntimeException | SQLException failure) {
                    c.close();
                    throw failure;
                }
            }

            public Connection getConnection(String user, String password) throws SQLException {
                throw new SQLException("Credential override forbidden");
            }
        };
    }

    static Flyway flyway(DataSource ds, SortedMap<String, String> sources) {
        var resources = new TreeMap<String, LoadableResource>();
        sources.forEach(
                (name, sql) ->
                        resources.put(name, MembershipMigrationManifest.resource(name, sql)));
        ResourceProvider provider =
                new ResourceProvider() {
                    public LoadableResource getResource(String n) {
                        return resources.get(n);
                    }

                    public Collection<LoadableResource> getResources(
                            String prefix, String[] suffixes) {
                        return resources.values().stream()
                                .filter(
                                        r ->
                                                r.getFilename().startsWith(prefix)
                                                        && Arrays.stream(suffixes)
                                                                .anyMatch(
                                                                        r.getFilename()::endsWith))
                                .toList();
                    }
                };
        return Flyway.configure()
                .dataSource(ds)
                .locations("classpath:membership-deployment-memory-only")
                .resourceProvider(provider)
                .javaMigrationClassProvider(() -> List.of())
                .callbacks(new org.flywaydb.core.api.callback.Callback[0])
                .skipDefaultCallbacks(true)
                .loggers("none")
                .table("flyway_schema_history")
                .target("5")
                .createSchemas(false)
                .baselineOnMigrate(false)
                .outOfOrder(false)
                .cleanDisabled(true)
                .placeholderReplacement(false)
                .validateMigrationNaming(true)
                .validateOnMigrate(true)
                .load();
    }

    private static void require(boolean condition, String code) {
        if (!condition) throw new IllegalStateException("MEMBERSHIP_V5_" + code);
    }
}
