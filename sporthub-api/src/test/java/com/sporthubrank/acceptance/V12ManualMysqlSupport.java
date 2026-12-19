package com.sporthubrank.acceptance;

import static com.sporthubrank.acceptance.V12MysqlSupport.*;
import com.sporthub.config.TournamentUnrankedSchemaVerifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.sql.*;
import java.util.*;

final class V12ManualMysqlSupport {
    static final String PREFIX = "sporthub.v12.manual.", SCHEMA = "sporthub_dev_v12_manual_sandbox";
    static final String CONSENT = "ACK_SANDBOX_ONLY_V12_ACCEPTANCE_WRITES";

    enum Operation {
        PREFLIGHT,
        INSTALL_V11,
        VERIFY_V11,
        UPGRADE_V12,
        VERIFY_V12,
        ACCEPT
    }

    record Approval(
            Operation operation,
            int port,
            String uuid,
            String migratorPrincipal,
            String runtimePrincipal) {
        @Override
        public String toString() {
            return "Explicit manual V12 sandbox approval (connection withheld)";
        }
    }

    static Approval approval(Properties p) {
        require(
                CONSENT.equals(p.getProperty(PREFIX + "consent"))
                        && SCHEMA.equals(p.getProperty(PREFIX + "schema"))
                        && TournamentUnrankedSchemaVerifier.SHA.equals(
                                p.getProperty(PREFIX + "sha256")),
                "MANUAL_V12_EXACT_CONSENT_SCHEMA_HASH_REQUIRED");
        var allowed =
                Set.of(
                        "consent",
                        "schema",
                        "sha256",
                        "operation",
                        "port",
                        "server-uuid",
                        "migrator-principal",
                        "runtime-principal");
        for (String key : p.stringPropertyNames())
            if (key.startsWith(PREFIX))
                require(
                        allowed.contains(key.substring(PREFIX.length())),
                        "MANUAL_V12_UNKNOWN_CONNECTION_OPTION");
        try {
            var operation = Operation.valueOf(p.getProperty(PREFIX + "operation", ""));
            int port = Integer.parseInt(p.getProperty(PREFIX + "port", ""));
            String uuid = p.getProperty(PREFIX + "server-uuid", "");
            String mp = p.getProperty(PREFIX + "migrator-principal", ""),
                    rp = p.getProperty(PREFIX + "runtime-principal", "");
            require(
                    port > 0
                            && port <= 65535
                            && uuid.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
                            && mp.matches("v12_manual_migrator@(?:localhost|127[.]0[.]0[.]1|%)")
                            && rp.matches("v12_manual_runtime@(?:localhost|127[.]0[.]0[.]1|%)"),
                    "MANUAL_V12_APPROVAL_IDENTITY_REQUIRED");
            return new Approval(operation, port, uuid, mp, rp);
        } catch (IllegalArgumentException bad) {
            throw new IllegalStateException("MANUAL_V12_OPERATION_OR_PORT_INVALID");
        }
    }

    static final class Target implements Boundary {
        final Approval approved;
        volatile String version = "NONE";

        Target(Approval approved) {
            this.approved = Objects.requireNonNull(approved);
            check();
        }

        public void check() {
            require(
                    approved.equals(approval(System.getProperties())),
                    "MANUAL_V12_APPROVAL_CHANGED");
        }

        public String schema() {
            return SCHEMA;
        }

        public String uuid() {
            return approved.uuid();
        }

        public void acceptUuid(String actual) {
            require(uuid().equals(actual), "MANUAL_V12_SERVER_UUID_MISMATCH");
        }

        public int port() {
            return approved.port();
        }

        public int serverPort() {
            return port();
        }

        public String url() {
            return "jdbc:mysql://127.0.0.1:"
                    + port()
                    + "/"
                    + SCHEMA
                    + "?connectionTimeZone=%2B00%3A00&forceConnectionTimeZoneToSession=true&useSSL=false&allowPublicKeyRetrieval=true";
        }

        public String user(Identity id) {
            require(id != Identity.ROOT, "MANUAL_V12_ROOT_FORBIDDEN");
            return id == Identity.MIGRATOR ? "v12_manual_migrator" : "v12_manual_runtime";
        }

        public boolean principal(Identity id, String value) {
            return value.equals(
                    id == Identity.MIGRATOR
                            ? approved.migratorPrincipal()
                            : approved.runtimePrincipal());
        }

        public String definer() {
            return approved.migratorPrincipal();
        }

        public void migrationVersion(String value) {
            version = value;
        }

        public void connection(Connection c, Identity id) throws SQLException {
            require(url().equals(c.getMetaData().getURL()), "MANUAL_V12_EFFECTIVE_URL_MISMATCH");
            try (var s = c.createStatement();
                    var r =
                            s.executeQuery(
                                    "SELECT CURRENT_ROLE(),@@mandatory_roles,@@partial_revokes,@@log_bin,@@log_bin_trust_function_creators")) {
                require(
                        r.next()
                                && "NONE".equals(r.getString(1))
                                && Set.of("", "NONE").contains(r.getString(2))
                                && r.getInt(3) == 0
                                && (r.getInt(4) == 0 || r.getInt(5) == 1),
                        "MANUAL_V12_ROLE_OR_TRIGGER_PREREQUISITE");
            }
            var grants = new ArrayList<String>();
            try (var s = c.createStatement();
                    var r = s.executeQuery("SHOW GRANTS FOR CURRENT_USER()")) {
                while (r.next()) grants.add(r.getString(1));
            }
            privileges(
                    grants,
                    id,
                    id == Identity.MIGRATOR
                            ? approved.migratorPrincipal()
                            : approved.runtimePrincipal());
        }
    }

    static void privileges(List<String> grants, Identity id, String principal) {
        require(
                id != Identity.ROOT && grants != null && !grants.isEmpty(),
                "MANUAL_V12_SCOPED_GRANTS_REQUIRED");
        var actual = new HashSet<String>();
        String escaped = SCHEMA.replace("_", "\\_");
        String suffix =
                " TO "
                        + Arrays.stream(principal.split("@", -1))
                                .map(x -> "`" + x + "`")
                                .reduce((a, b) -> a + "@" + b)
                                .orElseThrow();
        for (String line : grants) {
            require(
                    line.startsWith("GRANT ")
                            && line.endsWith(suffix)
                            && !line.contains("WITH GRANT OPTION"),
                    "MANUAL_V12_UNSAFE_GRANT");
            String body = line.substring(6, line.length() - suffix.length());
            int on = body.indexOf(" ON ");
            require(on > 0, "MANUAL_V12_ROLE_GRANT_FORBIDDEN");
            String permissions = body.substring(0, on), scope = body.substring(on + 4);
            if (scope.equals("*.*")) {
                require(permissions.equals("USAGE"), "MANUAL_V12_GLOBAL_PRIVILEGES_FORBIDDEN");
                continue;
            }

            require(scope.equals("`" + escaped + "`.*"), "MANUAL_V12_GRANT_OUTSIDE_EXACT_SANDBOX");
            if (permissions.equals("ALL PRIVILEGES")) {
                require(id == Identity.MIGRATOR, "MANUAL_V12_RUNTIME_DDL_FORBIDDEN");
                actual.add("ALL PRIVILEGES");
            } else
                for (String permission : permissions.split(", ")) {
                    require(
                            Set.of(
                                            "SELECT",
                                            "INSERT",
                                            "UPDATE",
                                            "DELETE",
                                            "SHOW VIEW",
                                            "TRIGGER",
                                            "CREATE",
                                            "ALTER",
                                            "DROP",
                                            "INDEX",
                                            "REFERENCES",
                                            "CREATE VIEW",
                                            "CREATE ROUTINE",
                                            "ALTER ROUTINE",
                                            "EXECUTE",
                                            "EVENT",
                                            "CREATE TEMPORARY TABLES",
                                            "LOCK TABLES")
                                    .contains(permission),
                            "MANUAL_V12_UNKNOWN_PRIVILEGE");
                    actual.add(permission);
                }
        }
        Set<String> runtime =
                Set.of("SELECT", "INSERT", "UPDATE", "DELETE", "SHOW VIEW", "TRIGGER");
        if (id == Identity.RUNTIME)
            require(actual.equals(runtime), "MANUAL_V12_RUNTIME_PRIVILEGES_MISMATCH");
        else
            require(
                    actual.contains("ALL PRIVILEGES")
                            || actual.containsAll(
                                    Set.of(
                                            "SELECT",
                                            "INSERT",
                                            "UPDATE",
                                            "DELETE",
                                            "SHOW VIEW",
                                            "TRIGGER",
                                            "CREATE",
                                            "ALTER",
                                            "DROP",
                                            "INDEX",
                                            "REFERENCES",
                                            "CREATE VIEW")),
                    "MANUAL_V12_MIGRATOR_PRIVILEGES_MISSING");
    }

    static BoundDataSource dataSource(Target target, Identity identity, List<String> secrets) {
        target.check();
        String key =
                identity == Identity.MIGRATOR
                        ? "SPORTHUB_V12_MANUAL_MIGRATOR_PASSWORD"
                        : "SPORTHUB_V12_MANUAL_RUNTIME_PASSWORD";
        require(identity != Identity.ROOT, "MANUAL_V12_ROOT_FORBIDDEN");
        String password = System.getenv(key);
        require(password != null && !password.isBlank(), "MANUAL_V12_PRIVATE_CREDENTIAL_REQUIRED");
        secrets.add(password);
        return new BoundDataSource(target, identity, password);
    }

    static void empty(BoundDataSource ds) throws SQLException {
        for (String[] object :
                List.of(
                        new String[] {"TABLES", "TABLE_SCHEMA"},
                        new String[] {"TRIGGERS", "TRIGGER_SCHEMA"},
                        new String[] {"ROUTINES", "ROUTINE_SCHEMA"},
                        new String[] {"EVENTS", "EVENT_SCHEMA"}))
            require(
                    number(
                                    ds,
                                    "SELECT COUNT(*) FROM information_schema."
                                            + object[0]
                                            + " WHERE "
                                            + object[1]
                                            + "=DATABASE()")
                            == 0,
                    "MANUAL_V12_NEW_EMPTY_SCHEMA_REQUIRED");
        var rows =
                rows(
                        ds,
                        "SELECT DEFAULT_CHARACTER_SET_NAME AS charset,DEFAULT_COLLATION_NAME AS collation FROM information_schema.SCHEMATA WHERE SCHEMA_NAME=DATABASE()");
        require(
                rows.size() == 1
                        && "utf8mb4".equals(rows.getFirst().get("charset"))
                        && "utf8mb4_0900_ai_ci".equals(rows.getFirst().get("collation")),
                "MANUAL_V12_CHARSET_REQUIRED");
    }

    static String digest(String value) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("MANUAL_V12_DIGEST_FAILED");
        }
    }

    static String sourceSeal(Map<String, byte[]> sources) {
        var text = new StringBuilder();
        sources.forEach(
                (k, v) ->
                        text.append(k)
                                .append(':')
                                .append(digest(new String(v, StandardCharsets.UTF_8)))
                                .append('\n'));
        return digest(text.toString());
    }

    static final class Journal {
        final Path directory;
        final String binding;

        Journal(Path directory, Approval a, Map<String, byte[]> sources) {
            this.directory = directory.resolve(a.uuid() + "_" + SCHEMA);
            binding =
                    digest(
                            a.uuid()
                                    + ":"
                                    + a.port()
                                    + ":"
                                    + SCHEMA
                                    + ":"
                                    + a.migratorPrincipal()
                                    + ":"
                                    + a.runtimePrincipal()
                                    + ":"
                                    + sourceSeal(sources));
        }

        void begin(String stage) throws Exception {
            Files.createDirectories(directory);
            Files.writeString(
                    directory.resolve(stage + ".attempt"), binding, StandardOpenOption.CREATE_NEW);
        }

        void complete(String stage, String evidence) throws Exception {
            require(
                    binding.equals(Files.readString(directory.resolve(stage + ".attempt"))),
                    "MANUAL_V12_JOURNAL_IDENTITY_MISMATCH");
            Files.writeString(
                    directory.resolve(stage + ".done"),
                    binding + "\n" + evidence,
                    StandardOpenOption.CREATE_NEW);
        }

        void requireDone(String stage, String evidence) throws Exception {
            require(
                    (binding + "\n" + evidence)
                            .equals(Files.readString(directory.resolve(stage + ".done"))),
                    "MANUAL_V12_JOURNAL_OR_HISTORY_MISMATCH");
        }
    }

    static Journal journal(Approval a, Map<String, byte[]> sources) {
        return new Journal(Path.of("../.audit-local/v12-manual-attempts"), a, sources);
    }

    static String historySeal(BoundDataSource ds, int stage) {
        return digest(history(ds).subList(0, stage).toString());
    }

    static void execute(Approval a, Map<String, byte[]> sources, List<String> secrets)
            throws Exception {
        var target = new Target(a);
        var ds = dataSource(target, Identity.MIGRATOR, secrets);
        var runtime = dataSource(target, Identity.RUNTIME, secrets);
        var journal = journal(a, sources);
        try {

            try (var c = ds.getConnection();
                    var r = runtime.getConnection()) {}
            switch (a.operation()) {
                case PREFLIGHT -> {
                    empty(ds);
                    System.out.println("MANUAL_V12_PREFLIGHT_EMPTY_ISOLATED_PASS");
                }
                case INSTALL_V11 -> {
                    empty(ds);
                    journal.begin("install11");
                    var f = flyway(ds, sources, 11);
                    require(
                            f.migrate().migrationsExecuted == 11,
                            "MANUAL_V12_EXPECTED_ELEVEN_MIGRATIONS");
                    f.validate();
                    verifyInstalled(ds, sources, 11);
                    journal.complete("install11", historySeal(ds, 11));
                    System.out.println("MANUAL_V12_INSTALL11_VERIFIED_PASS");
                }
                case VERIFY_V11 -> {
                    verifyInstalled(ds, sources, 11);
                    journal.requireDone("install11", historySeal(ds, 11));
                    System.out.println("MANUAL_V12_VERIFY11_PASS");
                }
                case UPGRADE_V12 -> {
                    verifyInstalled(ds, sources, 11);
                    journal.requireDone("install11", historySeal(ds, 11));
                    var before = List.copyOf(history(ds));
                    journal.begin("upgrade12");
                    var f = flyway(ds, sources, 12);
                    require(
                            f.migrate().migrationsExecuted == 1,
                            "MANUAL_V12_EXPECTED_ONE_FORWARD_MIGRATION");
                    f.validate();
                    verifyInstalled(ds, sources, 12);
                    require(
                            before.equals(history(ds).subList(0, 11)),
                            "MANUAL_V12_HISTORY_PREFIX_CHANGED");
                    journal.complete("upgrade12", historySeal(ds, 12));
                    System.out.println("MANUAL_V12_UPGRADE12_VERIFIED_PASS");
                }
                case VERIFY_V12 -> {
                    verifyInstalled(ds, sources, 12);
                    journal.requireDone("upgrade12", historySeal(ds, 12));
                    System.out.println("MANUAL_V12_VERIFY12_PASS");
                }
                default ->
                        throw new IllegalStateException(
                                "MANUAL_V12_ACCEPT_REQUIRES_DEDICATED_SUITE");
            }
        } finally {
            ds.retired = true;
            runtime.retired = true;
        }
    }
}
