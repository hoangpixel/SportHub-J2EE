package com.sporthub.seeder;

import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.sql.*;
import java.util.*;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.ResourceProvider;
import org.flywaydb.core.api.callback.Callback;
import org.flywaydb.core.api.resource.LoadableResource;
import org.springframework.jdbc.datasource.AbstractDataSource;

public final class ApprovedV1V4Migration {
    static final String SCHEMA = "sporthub_demo_acceptance_2026",
            UUID = "24841f12-98af-11f1-b17e-047c16aa0506";
    static final String URL =
            "jdbc:mysql://localhost:3306/"
                    + SCHEMA
                    + "?allowMultiQueries=false&allowLoadLocalInfile=false&allowUrlInLocalInfile=false&createDatabaseIfNotExist=false&autoReconnect=false&connectionTimeZone=UTC";
    static final Map<String, String> PINS =
            Map.of(
                    "V1__core_schema.sql",
                            "4fab3c5795909fde576d00e75f5d48a3807cf56daa69ae91b5c3d75714eb63b0",
                    "V2__password_reset.sql",
                            "055d560069d87927fd0b9be650e6f4d5d1fa7b33a131aa01007443361a6353a5",
                    "V3__venue_court_schedule.sql",
                            "5ff33244dc2799703dd01dff44e4f676b06f90fabba6bd7b8d606e81d69f4d4e",
                    "V4__court_reservations.sql",
                            "502754de8c7fa45eb5bac3af539dc799ed3a293bd478681f31a1aa8bb62ee6fc");
    static final Set<String> PRIVILEGES =
            Set.of("CREATE", "ALTER", "INDEX", "REFERENCES", "SELECT", "INSERT", "UPDATE");

    private ApprovedV1V4Migration() {}

    static final class Credentials implements AutoCloseable {
        final String user;
        private final char[] password;

        Credentials(String user, char[] password) {
            require(
                    user != null
                            && user.matches("[A-Za-z][A-Za-z0-9_]{2,31}")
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

        @Override
        public String toString() {
            return "Credentials[REDACTED]";
        }
    }

    record State(Map<String, String> identity, List<String> grants, Map<String, Long> objects) {}

    interface Boundary extends AutoCloseable {
        State preflight();

        void migrateOnce();

        void validate();

        void postflight();

        void close();
    }

    @FunctionalInterface
    interface Opener {
        Boundary open(Credentials credentials, Map<String, String> sources);
    }

    public static void main(String[] args) {
        try {
            boolean applied =
                    run(
                            args,
                            ApprovedV1V4Migration::readConsole,
                            ApprovedV1V4Migration::loadSources,
                            JdbcBoundary::new);
            System.out.println(
                    applied ? "V1_V4_HISTORY_SUCCESS_VALIDATE_PASS_SCHEMA_PASS" : "V1_V4_DISABLED");
        } catch (Throwable failure) {
            System.err.println("V1_V4_STOP_NO_RETRY_PRESERVE_EVIDENCE");
            for (Throwable t = failure; t != null; t = t.getCause())
                if (t instanceof SQLException e)
                    System.err.println(
                            "SQLSTATE=" + e.getSQLState() + " VENDOR_CODE=" + e.getErrorCode());
            System.exit(2);
        }
    }

    static boolean run(
            String[] args,
            Supplier<Credentials> credentials,
            Supplier<Map<String, String>> sourceLoader,
            Opener opener) {
        if (args.length == 0) return false;
        require(Arrays.equals(args, new String[] {"--migrate-v1-v4-once"}), "COMMAND");
        var sources = sourceLoader.get();
        try (var secret = Objects.requireNonNull(credentials.get());
                var boundary = opener.open(secret, sources)) {
            verify(boundary.preflight(), secret.user, true);
            boundary.migrateOnce();
            boundary.validate();
            boundary.postflight();
            return true;
        }
    }

    private static Credentials readConsole() {
        Console console = System.console();
        require(console != null, "INTERACTIVE_CONSOLE");
        String user = console.readLine("Restricted migration username: ");
        char[] password = console.readPassword("Migration password: ");
        try {
            return new Credentials(user, password);
        } finally {
            if (password != null) Arrays.fill(password, '\0');
        }
    }

    static Map<String, String> loadSources() {
        try {
            Path root =
                    Path.of(
                                    "C:/Users/mhoang/OneDrive/Desktop/SportHub_Full/SportHub-J2EE-net-rank-parity")
                            .toRealPath();
            Path dir = root.resolve("sporthub-api/src/main/resources/db/migration");
            require(dir.toRealPath().startsWith(root), "SOURCE_PATH");
            var bytes = new TreeMap<String, byte[]>();
            try (var files = Files.list(dir)) {
                for (Path file : files.toList()) {
                    require(
                            Files.isRegularFile(file)
                                    && !Files.isSymbolicLink(file)
                                    && file.toRealPath().startsWith(root),
                            "SOURCE_PATH");
                    bytes.put(file.getFileName().toString(), Files.readAllBytes(file));
                }
            }
            return verifySources(bytes);
        } catch (IOException failure) {
            throw reject("SOURCE_IO");
        }
    }

    static Map<String, String> verifySources(Map<String, byte[]> bytes) {
        require(bytes.keySet().equals(PINS.keySet()), "SOURCE_INVENTORY");
        var result = new TreeMap<String, String>();
        try {
            for (var file : bytes.entrySet()) {
                require(
                        HexFormat.of()
                                .formatHex(
                                        MessageDigest.getInstance("SHA-256")
                                                .digest(file.getValue()))
                                .equals(PINS.get(file.getKey())),
                        "SOURCE_HASH");
                result.put(file.getKey(), new String(file.getValue(), StandardCharsets.UTF_8));
            }
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw reject("HASH_PROVIDER");
        }
        return Collections.unmodifiableMap(result);
    }

    static void verify(State state, String user, boolean empty) {
        var i = state.identity();
        require(
                "8.0.46".equals(i.get("version"))
                        && "3306".equals(i.get("port"))
                        && UUID.equals(i.get("uuid"))
                        && SCHEMA.equals(i.get("schema"))
                        && "utf8mb4".equals(i.get("charset"))
                        && "utf8mb4_0900_ai_ci".equals(i.get("collation")),
                "IDENTITY");
        require(
                (user + "@localhost").equals(i.get("current_user"))
                        && !user.equalsIgnoreCase("root"),
                "ACCOUNT");
        require("0".equals(i.get("partial_revokes")), "PRIVILEGE_MODE");
        require(
                "NONE".equals(i.get("current_role"))
                        && (i.get("mandatory_roles") == null
                                || Set.of("", "NONE").contains(i.get("mandatory_roles"))),
                "ROLES");
        require("InnoDB".equalsIgnoreCase(i.get("engine")), "STORAGE_ENGINE");
        require(
                "1".equals(i.get("foreign_keys"))
                        && "1".equals(i.get("unique_checks"))
                        && i.getOrDefault("sql_mode", "").contains("NO_ENGINE_SUBSTITUTION")
                        && (i.getOrDefault("sql_mode", "").contains("STRICT_TRANS_TABLES")
                                || i.getOrDefault("sql_mode", "").contains("STRICT_ALL_TABLES")),
                "SESSION");
        verifyGrants(state.grants(), user);
        if (empty)
            require(
                    state.objects()
                                    .keySet()
                                    .equals(Set.of("TABLES", "TRIGGERS", "ROUTINES", "EVENTS"))
                            && state.objects().values().stream().allMatch(n -> n != null && n == 0),
                    "NONEMPTY");
    }

    static void verifyGrants(List<String> grants, String user) {
        var actual = new HashSet<String>();
        require(!grants.isEmpty(), "GRANTS");
        String recipient = Pattern.quote("`" + user + "`@`localhost`");
        Pattern grant =
                Pattern.compile(
                        "^GRANT ([A-Z, ]+) ON ("
                                + Pattern.quote("*.*")
                                + "|"
                                + Pattern.quote(
                                        "`"
                                                + SCHEMA.replace(
                                                        "_", String.valueOf((char) 92) + "_")
                                                + "`.*")
                                + ") TO "
                                + recipient
                                + "$");
        for (String line : grants) {
            var m = grant.matcher(line);
            require(m.matches(), "UNVERIFIABLE_GRANT");
            if ("*.*".equals(m.group(2))) require("USAGE".equals(m.group(1)), "GLOBAL_GRANT");
            else {
                for (String privilege : m.group(1).split(", "))
                    require(
                            PRIVILEGES.contains(privilege) && actual.add(privilege),
                            "EXCESS_GRANT");
            }
        }
        require(actual.equals(PRIVILEGES), "MISSING_GRANT");
    }

    private static final class JdbcBoundary implements Boundary {
        private final Credentials credentials;
        private final Map<String, String> sources;
        private final DriverManagerDataSource raw;
        private final Flyway flyway;
        private final javax.sql.DataSource guarded;
        private final Map<String, Integer> checksums = new TreeMap<>();
        private boolean attempted;

        JdbcBoundary(Credentials credentials, Map<String, String> sources) {
            this.credentials = credentials;
            this.sources = sources;
            raw = new DriverManagerDataSource();
            raw.setUrl(URL);
            raw.setUsername(credentials.user);
            raw.setPassword(new String(credentials.password));
            guarded =
                    new AbstractDataSource() {
                        public Connection getConnection() throws SQLException {
                            Connection c = raw.getConnection();
                            try {
                                require(URL.equals(c.getMetaData().getURL()), "CONNECTION_URL");
                                verify(readState(c), credentials.user, false);
                                return c;
                            } catch (RuntimeException | SQLException failure) {
                                c.close();
                                throw failure;
                            }
                        }

                        public Connection getConnection(String u, String p) throws SQLException {
                            throw new SQLException("Credential override forbidden");
                        }
                    };
            flyway =
                    Flyway.configure()
                            .dataSource(guarded)
                            .locations("filesystem:approved-v1-v4-memory")
                            .resourceProvider(resources(sources))
                            .javaMigrationClassProvider(() -> List.of())
                            .callbacks(new Callback[0])
                            .skipDefaultCallbacks(true)
                            .loggers("none")
                            .schemas(SCHEMA)
                            .defaultSchema(SCHEMA)
                            .createSchemas(false)
                            .table("flyway_schema_history")
                            .target("4")
                            .cleanDisabled(true)
                            .baselineOnMigrate(false)
                            .outOfOrder(false)
                            .validateOnMigrate(true)
                            .validateMigrationNaming(true)
                            .placeholderReplacement(false)
                            .load();
        }

        public State preflight() {
            try (var c = guarded.getConnection()) {
                return readState(c);
            } catch (SQLException e) {
                throw new IllegalStateException("PREFLIGHT_FAILED", e);
            }
        }

        public void migrateOnce() {
            require(!attempted, "ALREADY_ATTEMPTED");
            attempted = true;
            verify(preflight(), credentials.user, true);
            var pending = flyway.info().pending();
            require(pending.length == 4, "FLYWAY_INVENTORY");
            for (int n = 0; n < 4; n++) {
                var migration = pending[n];
                require(
                        Integer.toString(n + 1).equals(migration.getVersion().toString())
                                && sources.containsKey(migration.getScript())
                                && migration.getChecksum() != null,
                        "FLYWAY_SOURCE");
                checksums.put(migration.getScript(), migration.getChecksum());
            }
            System.out.println("V1_V4_PREFLIGHT_PASS");
            require(flyway.migrate().migrationsExecuted == 4, "EXECUTED_COUNT");
        }

        public void validate() {
            flyway.validate();
        }

        public void postflight() {
            verify(preflight(), credentials.user, false);
            try (var c = guarded.getConnection();
                    var s = c.createStatement()) {
                int count = 0;
                try (var rows =
                        s.executeQuery(
                                "SELECT version,script,checksum,success FROM flyway_schema_history ORDER BY installed_rank")) {
                    while (rows.next()) {
                        count++;
                        require(
                                count <= 4
                                        && Integer.toString(count).equals(rows.getString(1))
                                        && rows.getBoolean(4)
                                        && Objects.equals(
                                                checksums.get(rows.getString(2)), rows.getInt(3)),
                                "HISTORY");
                        System.out.println("HISTORY_VERSION=" + count + " SUCCESS CHECKSUM_MATCH");
                    }
                }
                require(count == 4, "HISTORY_COUNT");
                verifyConstraints(c, sources);
            } catch (SQLException e) {
                throw new IllegalStateException("POSTFLIGHT_FAILED", e);
            }
        }

        public void close() {
            raw.setPassword(null);
        }
    }

    private static State readState(Connection c) throws SQLException {
        var identity = new HashMap<String, String>();
        try (var s = c.createStatement();
                var r =
                        s.executeQuery(
                                "SELECT VERSION(),@@hostname,@@port,@@server_uuid,DATABASE(),CURRENT_USER(),CURRENT_ROLE(),@@mandatory_roles,@@foreign_key_checks,@@unique_checks,@@sql_mode,@@global.partial_revokes,@@default_storage_engine")) {
            require(r.next(), "IDENTITY");
            String[] keys = {
                "version",
                "hostname",
                "port",
                "uuid",
                "schema",
                "current_user",
                "current_role",
                "mandatory_roles",
                "foreign_keys",
                "unique_checks",
                "sql_mode",
                "partial_revokes",
                "engine"
            };
            for (int n = 0; n < keys.length; n++) identity.put(keys[n], r.getString(n + 1));
        }
        try (var s =
                c.prepareStatement(
                        "SELECT DEFAULT_CHARACTER_SET_NAME,DEFAULT_COLLATION_NAME FROM information_schema.SCHEMATA WHERE SCHEMA_NAME=?")) {
            s.setString(1, SCHEMA);
            try (var r = s.executeQuery()) {
                require(r.next(), "SCHEMA");
                identity.put("charset", r.getString(1));
                identity.put("collation", r.getString(2));
            }
        }
        var grants = new ArrayList<String>();
        try (var s = c.createStatement();
                var r = s.executeQuery("SHOW GRANTS FOR CURRENT_USER()")) {
            while (r.next()) grants.add(r.getString(1));
        }
        var objects = new HashMap<String, Long>();
        for (String table : List.of("TABLES", "TRIGGERS", "ROUTINES", "EVENTS")) {
            String column =
                    switch (table) {
                        case "TABLES" -> "TABLE_SCHEMA";
                        case "TRIGGERS" -> "TRIGGER_SCHEMA";
                        case "ROUTINES" -> "ROUTINE_SCHEMA";
                        default -> "EVENT_SCHEMA";
                    };
            try (var s =
                    c.prepareStatement(
                            "SELECT COUNT(*) FROM information_schema."
                                    + table
                                    + " WHERE "
                                    + column
                                    + "=?")) {
                s.setString(1, SCHEMA);
                try (var r = s.executeQuery()) {
                    require(r.next(), "OBJECTS");
                    objects.put(table, r.getLong(1));
                }
            }
        }
        return new State(identity, grants, objects);
    }

    private static ResourceProvider resources(Map<String, String> sources) {
        var resources = new TreeMap<String, LoadableResource>();
        sources.forEach(
                (name, sql) ->
                        resources.put(
                                name,
                                new LoadableResource() {
                                    public Reader read() {
                                        return new StringReader(sql);
                                    }

                                    public String getAbsolutePath() {
                                        return "approved-v1-v4/" + name;
                                    }

                                    public String getAbsolutePathOnDisk() {
                                        return null;
                                    }

                                    public String getFilename() {
                                        return name;
                                    }

                                    public String getRelativePath() {
                                        return name;
                                    }
                                }));
        return new ResourceProvider() {
            public LoadableResource getResource(String name) {
                return resources.get(name);
            }

            public Collection<LoadableResource> getResources(String prefix, String[] suffixes) {
                return resources.values().stream()
                        .filter(
                                r ->
                                        r.getFilename().startsWith(prefix)
                                                && Arrays.stream(suffixes)
                                                        .anyMatch(r.getFilename()::endsWith))
                        .toList();
            }
        };
    }

    private static void verifyConstraints(Connection c, Map<String, String> sources)
            throws SQLException {
        var expectedTables = new HashSet<String>();
        var expected = new HashSet<String>();
        Pattern
                create =
                        Pattern.compile(
                                "(?is)^CREATE TABLE (?:IF NOT EXISTS )?\\x60?(\\w+)\\x60?\\s*\\("),
                alter = Pattern.compile("(?is)^ALTER TABLE \\x60?(\\w+)\\x60?");
        Pattern
                named =
                        Pattern.compile(
                                "(?i)\\bCONSTRAINT \\x60?(\\w+)\\x60?\\s+(FOREIGN KEY|UNIQUE|CHECK)"),
                unique = Pattern.compile("(?i)\\bUNIQUE KEY \\x60?(\\w+)\\x60?");
        for (String sql : sources.values())
            for (String statement : sql.replaceAll("--[^\r\n]*", "").split(";")) {
                String text = statement.trim();
                var ct = create.matcher(text);
                var at = alter.matcher(text);
                String table;
                if (ct.find()) {
                    table = ct.group(1);
                    expectedTables.add(table);
                    if (Pattern.compile("(?i)\\bPRIMARY KEY\\b").matcher(text).find())
                        expected.add(table + "|PRIMARY|PRIMARY KEY");
                } else if (at.find()) table = at.group(1);
                else continue;
                var names = named.matcher(text);
                while (names.find())
                    expected.add(
                            table
                                    + "|"
                                    + names.group(1)
                                    + "|"
                                    + (names.group(2).equalsIgnoreCase("FOREIGN KEY")
                                            ? "FOREIGN KEY"
                                            : names.group(2).toUpperCase(Locale.ROOT)));
                var keys = unique.matcher(text);
                while (keys.find()) expected.add(table + "|" + keys.group(1) + "|UNIQUE");
            }
        expectedTables.add("flyway_schema_history");
        var actualTables = new HashSet<String>();
        var actual = new HashSet<String>();
        try (var s =
                c.prepareStatement(
                        "SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA=?")) {
            s.setString(1, SCHEMA);
            try (var r = s.executeQuery()) {
                while (r.next()) actualTables.add(r.getString(1));
            }
        }
        require(actualTables.equals(expectedTables), "TABLE_INVENTORY");
        try (var s =
                c.prepareStatement(
                        "SELECT TABLE_NAME,CONSTRAINT_NAME,CONSTRAINT_TYPE FROM information_schema.TABLE_CONSTRAINTS WHERE TABLE_SCHEMA=?")) {
            s.setString(1, SCHEMA);
            try (var r = s.executeQuery()) {
                while (r.next())
                    actual.add(r.getString(1) + "|" + r.getString(2) + "|" + r.getString(3));
            }
        }
        require(actual.containsAll(expected), "CONSTRAINTS");
        try (var s =
                c.prepareStatement(
                        "SELECT DATA_TYPE,IS_NULLABLE,COLUMN_DEFAULT FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=? AND TABLE_NAME='users' AND COLUMN_NAME='credential_version'")) {
            s.setString(1, SCHEMA);
            try (var r = s.executeQuery()) {
                require(
                        r.next()
                                && "bigint".equals(r.getString(1))
                                && "NO".equals(r.getString(2))
                                && "0".equals(r.getString(3)),
                        "CREDENTIAL_VERSION");
            }
        }
    }

    private static IllegalStateException reject(String code) {
        return new IllegalStateException("V1_V4_" + code);
    }

    private static void require(boolean ok, String code) {
        if (!ok) throw reject(code);
    }
}
