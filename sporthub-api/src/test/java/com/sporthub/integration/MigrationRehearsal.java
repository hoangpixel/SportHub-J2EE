package com.sporthub.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.config.*;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Pattern;

public final class MigrationRehearsal {
    static final Path OUTPUT = Path.of("target/p0");
    static final ObjectMapper JSON = new ObjectMapper();
    final Properties credentials = new Properties();
    final String base, source, server;
    final Set<String> owned = new HashSet<>();
    final Map<String, Map<String, Object>> copied = new TreeMap<>();
    final Map<String, String> sourceDefinitions = new TreeMap<>();

    MigrationRehearsal() throws Exception {
        Properties local = new Properties(), config = new Properties();
        if (Files.exists(Path.of(".env")))
            try (var r = Files.newBufferedReader(Path.of(".env"))) {
                local.load(r);
            }
        try (var r =
                Files.newBufferedReader(Path.of("src/main/resources/application.properties"))) {
            config.load(r);
        }
        for (String[] pair :
                new String[][] {
                    {"DB_URL", "spring.datasource.url"},
                    {"DB_USERNAME", "spring.datasource.username"},
                    {"DB_PASSWORD", "spring.datasource.password"}
                }) {
            String value = System.getenv(pair[0]);
            if (value == null) value = local.getProperty(pair[0]);
            if (value == null) {
                value = config.getProperty(pair[1]);
                if (value != null && value.startsWith("${")) value = null;
            }
            if (value != null) local.setProperty(pair[0], value);
        }
        String url = local.getProperty("DB_URL", "jdbc:mysql://localhost:3306/sporthub_j2ee");
        if (!url.matches(
                "jdbc:mysql://(?:localhost|127[.]0[.]0[.]1):[0-9]+/[A-Za-z0-9_]+(?:[?].*)?"))
            throw new IllegalStateException("Rehearsal requires one explicit local source schema");
        int slash = url.indexOf('/', "jdbc:mysql://".length());
        base = url.substring(0, slash + 1);
        source = url.substring(slash + 1).split("[?]", 2)[0];
        credentials.setProperty("user", local.getProperty("DB_USERNAME", "root"));
        credentials.setProperty("password", local.getProperty("DB_PASSWORD", ""));
        credentials.setProperty("readOnlyPropagatesToServer", "true");
        credentials.setProperty("connectTimeout", "5000");
        credentials.setProperty("socketTimeout", "60000");
        try (var c = connect(source)) {
            c.setReadOnly(true);
            server = scalar(c, "SELECT @@server_uuid");
        }
        Files.createDirectories(OUTPUT);
    }

    String url(String schema) {
        return base
                + schema
                + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Ho_Chi_Minh";
    }

    Connection connect(String schema) throws SQLException {
        return DriverManager.getConnection(url(schema), credentials);
    }

    static String q(String name) {
        if (!name.matches("[A-Za-z0-9_]+"))
            throw new IllegalArgumentException("Unsupported identifier");
        return "`" + name + "`";
    }

    static String scalar(Connection c, String sql) throws SQLException {
        try (var s = c.createStatement();
                var r = s.executeQuery(sql)) {
            if (!r.next()) throw new SQLException("Missing scalar");
            return r.getString(1);
        }
    }

    static void sql(Connection c, String sql) throws SQLException {
        try (var s = c.createStatement()) {
            s.execute(sql);
        }
    }

    void verify(Connection c, String schema) throws Exception {
        if (!owned.contains(schema)
                || source.equals(schema)
                || !schema.equals(c.getCatalog())
                || !server.equals(scalar(c, "SELECT @@server_uuid")))
            throw new IllegalStateException("Destination is not an owned rehearsal schema");
    }

    String create(String label) throws Exception {
        String schema =
                "sporthub_j2ee_test_"
                        + LocalDate.now().toString().replace("-", "")
                        + "_"
                        + UUID.randomUUID().toString().substring(0, 8)
                        + "_"
                        + label;
        try (var c = connect("")) {
            if (!server.equals(scalar(c, "SELECT @@server_uuid"))
                    || !"0"
                            .equals(
                                    scalar(
                                            c,
                                            "SELECT COUNT(*) FROM information_schema.schemata WHERE schema_name='"
                                                    + schema
                                                    + "'")))
                throw new IllegalStateException("Destination identity/absence check failed");
            sql(
                    c,
                    "CREATE DATABASE "
                            + q(schema)
                            + " CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
        }
        owned.add(schema);
        System.out.println("P0_CREATED " + schema);
        return schema;
    }

    Flyway flyway(String schema, String target) throws Exception {
        try (var c = connect(schema)) {
            verify(c, schema);
        }
        var ds =
                new DriverManagerDataSource(
                        url(schema),
                        credentials.getProperty("user"),
                        credentials.getProperty("password"));
        return Flyway.configure()
                .dataSource(ds)
                .locations("classpath:db/migration")
                .target(target)
                .cleanDisabled(true)
                .baselineOnMigrate(false)
                .createSchemas(false)
                .outOfOrder(false)
                .load();
    }

    void migrate(String schema, String target) throws Exception {
        var f = flyway(schema, target);
        var ds = f.getConfiguration().getDataSource();
        var env =
                new MockEnvironment()
                        .withProperty("spring.datasource.url", url(schema))
                        .withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                        .withProperty("spring.flyway.enabled", "true")
                        .withProperty("spring.sql.init.mode", "never")
                        .withProperty("spring.liquibase.enabled", "false")
                        .withProperty("sporthub.migration.enabled", "true")
                        .withProperty("sporthub.migration.schema", schema)
                        .withProperty("sporthub.migration.server-uuid", server);
        env.setActiveProfiles("migrate");
        SharedDatabaseSafetyConfig.validate(env);
        new SafeFlywayConfiguration()
                .safeMigrationStrategy(new FreshE2eGuard(ds, env), ds, env)
                .migrate(f);
        f.validate();
        System.out.println("P0_MIGRATED " + schema + " version=" + f.info().current().getVersion());
    }

    static List<String> tables(Connection c) throws SQLException {
        List<String> names = new ArrayList<>();
        try (var s = c.createStatement();
                var r =
                        s.executeQuery(
                                "SELECT table_name FROM information_schema.tables WHERE table_schema=DATABASE() AND table_type='BASE TABLE' ORDER BY table_name")) {
            while (r.next()) names.add(r.getString(1));
        }
        return names;
    }

    static String ddl(Connection c, String table) throws SQLException {
        try (var s = c.createStatement();
                var r = s.executeQuery("SHOW CREATE TABLE " + q(table))) {
            r.next();
            return r.getString(2);
        }
    }

    static List<String> foreignKeys(String ddl) {
        return ddl.lines()
                .map(String::trim)
                .filter(l -> l.startsWith("CONSTRAINT ") && l.contains("FOREIGN KEY"))
                .map(l -> l.replaceAll(",$", ""))
                .toList();
    }

    static String withoutForeignKeys(String ddl) {
        return ddl.replaceAll("(?m)^  CONSTRAINT [^\\r\\n]*FOREIGN KEY[^\\r\\n]*\\r?\\n?", "")
                .replaceAll(",\\s*\\)", ")");
    }

    static List<String> columns(Connection c, String table) throws SQLException {
        List<String> result = new ArrayList<>();
        try (var s = c.createStatement();
                var r = s.executeQuery("SHOW COLUMNS FROM " + q(table))) {
            while (r.next()) result.add(r.getString("Field"));
        }
        return result;
    }

    static String select(Connection c, String table, List<String> cols) throws SQLException {
        TreeMap<Integer, String> pk = new TreeMap<>();
        try (var r = c.getMetaData().getPrimaryKeys(c.getCatalog(), null, table)) {
            while (r.next()) pk.put(r.getInt("KEY_SEQ"), r.getString("COLUMN_NAME"));
        }
        if (pk.isEmpty()) throw new SQLException("Copy requires a primary key: " + table);
        return "SELECT "
                + String.join(",", cols.stream().map(MigrationRehearsal::q).toList())
                + " FROM "
                + q(table)
                + " ORDER BY "
                + String.join(",", pk.values().stream().map(MigrationRehearsal::q).toList());
    }

    static Map<String, Object> fingerprint(Connection c, String table, List<String> cols)
            throws Exception {
        var hash = MessageDigest.getInstance("SHA-256");
        long count = 0;
        try (var s = c.createStatement();
                var r = s.executeQuery(select(c, table, cols))) {
            while (r.next()) {
                count++;
                for (int i = 1; i <= cols.size(); i++) {
                    byte[] v = r.getBytes(i);
                    hash.update(
                            (v == null ? "NULL:" : v.length + ":")
                                    .getBytes(StandardCharsets.UTF_8));
                    if (v != null) hash.update(v);
                    hash.update((byte) ';');
                }
            }
        }
        return Map.of(
                "columns", cols, "rows", count, "sha256", HexFormat.of().formatHex(hash.digest()));
    }

    void cloneSource(String destination) throws Exception {
        try (var from = connect(source);
                var to = connect(destination)) {
            verify(to, destination);
            from.setReadOnly(true);
            from.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            from.setAutoCommit(false);
            try {
                var names = tables(from);
                Map<String, String> definitions = new TreeMap<>();
                for (String name : names) {
                    definitions.put(name, ddl(from, name));
                    sourceDefinitions.put(name, definitions.get(name));
                    sql(to, withoutForeignKeys(definitions.get(name)));
                }
                for (String name : names) {
                    var cols = columns(from, name);
                    try (var s = from.createStatement();
                            var r = s.executeQuery(select(from, name, cols));
                            var insert =
                                    to.prepareStatement(
                                            "INSERT INTO "
                                                    + q(name)
                                                    + " ("
                                                    + String.join(
                                                            ",",
                                                            cols.stream()
                                                                    .map(MigrationRehearsal::q)
                                                                    .toList())
                                                    + ") VALUES ("
                                                    + String.join(
                                                            ",",
                                                            Collections.nCopies(cols.size(), "?"))
                                                    + ")")) {
                        int batch = 0;
                        while (r.next()) {
                            for (int i = 1; i <= cols.size(); i++)
                                insert.setObject(i, r.getObject(i));
                            insert.addBatch();
                            if (++batch % 500 == 0) insert.executeBatch();
                        }
                        if (batch % 500 != 0) insert.executeBatch();
                    }
                    var before = fingerprint(from, name, cols);
                    if (!before.equals(fingerprint(to, name, cols)))
                        throw new IllegalStateException("Copy fingerprint mismatch: " + name);
                    copied.put(name, before);
                }
                for (String name : names)
                    for (String fk : foreignKeys(definitions.get(name)))
                        sql(to, "ALTER TABLE " + q(name) + " ADD " + fk);
                JSON.writerWithDefaultPrettyPrinter()
                        .writeValue(
                                OUTPUT.resolve("source-copy-fingerprints.json").toFile(), copied);
                System.out.println(
                        "P0_COPY_VERIFIED tables="
                                + names.size()
                                + " rows="
                                + copied.values().stream()
                                        .mapToLong(x -> ((Number) x.get("rows")).longValue())
                                        .sum());
            } finally {
                from.rollback();
            }
        }
    }

    static boolean hasForeignKey(Connection c, String table, String definition)
            throws SQLException {
        String wanted = definition.replaceFirst("CONSTRAINT `[^`]+` ", "");
        return foreignKeys(ddl(c, table)).stream()
                .map(d -> d.replaceFirst("CONSTRAINT `[^`]+` ", ""))
                .anyMatch(wanted::equals);
    }

    record Index(boolean unique, List<String> columns) {}

    static Map<String, Index> indexes(Connection c, String table) throws SQLException {
        Map<String, List<String>> columns = new LinkedHashMap<>();
        Map<String, Boolean> unique = new HashMap<>();
        try (var s = c.createStatement();
                var r = s.executeQuery("SHOW INDEX FROM " + q(table))) {
            while (r.next()) {
                String name = r.getString("Key_name");
                columns.computeIfAbsent(name, k -> new ArrayList<>())
                        .add(r.getString("Column_name"));
                unique.put(name, !r.getBoolean("Non_unique"));
            }
        }
        Map<String, Index> result = new LinkedHashMap<>();
        columns.forEach((name, cols) -> result.put(name, new Index(unique.get(name), cols)));
        return result;
    }

    static void alignIndexes(Connection target, Connection reference, String table)
            throws SQLException {
        for (var entry : indexes(reference, table).entrySet()) {
            var expected = entry.getValue();
            var actual = indexes(target, table);
            boolean found =
                    actual.values().stream()
                            .anyMatch(
                                    i ->
                                            expected.unique()
                                                    ? i.unique()
                                                            && new HashSet<>(i.columns())
                                                                    .equals(
                                                                            new HashSet<>(
                                                                                    expected
                                                                                            .columns()))
                                                    : i.columns().size()
                                                                    >= expected.columns().size()
                                                            && i.columns()
                                                                    .subList(
                                                                            0,
                                                                            expected.columns()
                                                                                    .size())
                                                                    .equals(expected.columns()));
            if (!found) {
                if (actual.containsKey(entry.getKey()) || entry.getKey().equals("PRIMARY"))
                    throw new IllegalStateException(
                            "Legacy index requires review: " + table + "." + entry.getKey());
                sql(
                        target,
                        "CREATE "
                                + (expected.unique() ? "UNIQUE " : "")
                                + "INDEX "
                                + q(entry.getKey())
                                + " ON "
                                + q(table)
                                + " ("
                                + String.join(
                                        ",",
                                        expected.columns().stream()
                                                .map(MigrationRehearsal::q)
                                                .toList())
                                + ")");
            }
        }
    }

    void adoptClone(String clone, String reference) throws Exception {
        try (var to = connect(clone);
                var ref = connect(reference)) {
            verify(to, clone);
            verify(ref, reference);
            if (tables(to).contains("flyway_schema_history"))
                throw new IllegalStateException("Never rebase existing Flyway history");
            Set<String> known = new HashSet<>(tables(ref));
            known.addAll(List.of("payments", "reviews", "vouchers", "voucher_usages"));
            if (!known.containsAll(tables(to)))
                throw new IllegalStateException("Unreviewed legacy tables; adoption refused");
            var canonical =
                    tables(ref).stream().filter(t -> !t.equals("flyway_schema_history")).toList();
            for (String table : canonical)
                if (!tables(to).contains(table)) sql(to, withoutForeignKeys(ddl(ref, table)));
            for (String table : canonical) {
                Set<String> existing = new HashSet<>(columns(to, table));
                try (var s = ref.createStatement();
                        var r = s.executeQuery("SHOW FULL COLUMNS FROM " + q(table))) {
                    while (r.next()) {
                        String col = r.getString("Field"),
                                type = r.getString("Type"),
                                nullable = r.getString("Null"),
                                value = r.getString("Default");
                        if (!existing.contains(col)) {
                            if ("NO".equals(nullable)
                                    && value == null
                                    && !"0".equals(scalar(to, "SELECT COUNT(*) FROM " + q(table))))
                                throw new IllegalStateException(
                                        "Missing mandatory legacy input: " + table + "." + col);
                            String defaultSql =
                                    value == null
                                            ? ""
                                            : type.startsWith("bit(") && value.matches("b'[01]'")
                                                    ? " DEFAULT " + value
                                                    : " DEFAULT '" + value.replace("'", "''") + "'";
                            sql(
                                    to,
                                    "ALTER TABLE "
                                            + q(table)
                                            + " ADD COLUMN "
                                            + q(col)
                                            + " "
                                            + type
                                            + ("YES".equals(nullable) ? " NULL" : " NOT NULL")
                                            + defaultSql);
                            if (table.equals("court_schedules") && col.equals("available"))
                                sql(
                                        to,
                                        "UPDATE court_schedules SET available=is_active WHERE is_active IS NOT NULL");
                        } else
                            try (var check = to.createStatement();
                                    var actual =
                                            check.executeQuery(
                                                    "SHOW COLUMNS FROM "
                                                            + q(table)
                                                            + " LIKE '"
                                                            + col
                                                            + "'")) {
                                actual.next();
                                String actualType = actual.getString("Type");
                                if (!compatibleType(actualType, type))
                                    throw new IllegalStateException(
                                            "Unreviewed legacy column type: " + table + "." + col);
                                if ("NO".equals(nullable)
                                        && "YES".equals(actual.getString("Null"))) {
                                    if (!"0"
                                            .equals(
                                                    scalar(
                                                            to,
                                                            "SELECT COUNT(*) FROM "
                                                                    + q(table)
                                                                    + " WHERE "
                                                                    + q(col)
                                                                    + " IS NULL")))
                                        throw new IllegalStateException(
                                                "Null legacy mandatory column: "
                                                        + table
                                                        + "."
                                                        + col);
                                    sql(
                                            to,
                                            "ALTER TABLE "
                                                    + q(table)
                                                    + " MODIFY "
                                                    + q(col)
                                                    + " "
                                                    + actualType
                                                    + " NOT NULL"
                                                    + (actual.getString("Extra")
                                                                    .contains("auto_increment")
                                                            ? " AUTO_INCREMENT"
                                                            : ""));
                                }
                            }
                    }
                }
                for (String fk : foreignKeys(ddl(ref, table)))
                    if (!hasForeignKey(to, table, fk))
                        sql(to, "ALTER TABLE " + q(table) + " ADD " + fk);
                alignIndexes(to, ref, table);
            }
            sql(to, "ALTER TABLE users MODIFY password_hash VARCHAR(255) NULL");
        }
        verifyCopiedData(clone);
        var f = flyway(clone, "4");
        Flyway.configure()
                .configuration(f.getConfiguration())
                .baselineVersion("4")
                .baselineDescription("Verified legacy clone aligned to V4")
                .load()
                .baseline();
        System.out.println("P0_CLONE_BASELINED version=4");
    }

    static boolean compatibleType(String actual, String expected) {
        if (actual.equalsIgnoreCase(expected)) return true;
        var wanted = Pattern.compile("varchar\\((\\d+)\\)").matcher(expected);
        var found = Pattern.compile("varchar\\((\\d+)\\)").matcher(actual);
        if (wanted.matches() && found.matches())
            return Integer.parseInt(found.group(1)) >= Integer.parseInt(wanted.group(1));
        return wanted.matches()
                && actual.startsWith("enum(")
                && Arrays.stream(actual.substring(5, actual.length() - 1).split(","))
                        .allMatch(v -> v.length() - 2 <= Integer.parseInt(wanted.group(1)));
    }

    @SuppressWarnings("unchecked")
    void verifyCopiedData(String schema) throws Exception {
        try (var c = connect(schema)) {
            verify(c, schema);
            for (var e : copied.entrySet())
                if (!e.getValue()
                        .equals(
                                fingerprint(
                                        c, e.getKey(), (List<String>) e.getValue().get("columns"))))
                    throw new IllegalStateException("Legacy data changed: " + e.getKey());
        }
        System.out.println("P0_LEGACY_DATA_PRESERVED tables=" + copied.size());
    }

    void session(String schema, String label) throws Exception {
        try (var c = connect(schema)) {
            verify(c, schema);
            sql(
                    c,
                    "CREATE TABLE codex_test_schema_identity(server_uuid VARCHAR(64) NOT NULL,schema_name VARCHAR(64) NOT NULL)");
            try (var s = c.prepareStatement("INSERT INTO codex_test_schema_identity VALUES(?,?)")) {
                s.setString(1, server);
                s.setString(2, schema);
                s.executeUpdate();
            }
        }
        JSON.writerWithDefaultPrettyPrinter()
                .writeValue(
                        OUTPUT.resolve(label + "-session.json").toFile(),
                        Map.of(
                                "schema",
                                schema,
                                "url",
                                url(schema),
                                "serverUuid",
                                server,
                                "sharedSchemaNotModified",
                                source,
                                "provisioning",
                                "flyway-v1-v7"));
    }

    @SuppressWarnings("unchecked")
    void verifySourceUnchanged() throws Exception {
        try (var c = connect(source)) {
            c.setReadOnly(true);
            c.setAutoCommit(false);
            try {
                if (!tables(c).equals(new ArrayList<>(copied.keySet())))
                    throw new IllegalStateException(
                            "Source table inventory changed during rehearsal");
                for (var e : copied.entrySet()) {
                    if (!sourceDefinitions.get(e.getKey()).equals(ddl(c, e.getKey()))
                            || !e.getValue()
                                    .equals(
                                            fingerprint(
                                                    c,
                                                    e.getKey(),
                                                    (List<String>) e.getValue().get("columns"))))
                        throw new IllegalStateException(
                                "Source changed during rehearsal: " + e.getKey());
                }
            } finally {
                c.rollback();
            }
        }
        System.out.println("P0_SOURCE_UNCHANGED schema-and-data=true");
    }

    void exportSchema(String schema, String label) throws Exception {
        Map<String, String> definitions = new TreeMap<>();
        try (var c = connect(schema)) {
            c.setReadOnly(true);
            for (String t : tables(c)) definitions.put(t, ddl(c, t));
        }
        JSON.writerWithDefaultPrettyPrinter()
                .writeValue(OUTPUT.resolve(label + "-schema.json").toFile(), definitions);
    }

    public static void main(String[] args) throws Exception {
        if (!"true".equals(System.getProperty("sporthub.migration.rehearsal")))
            throw new IllegalStateException("Explicit rehearsal opt-in required");
        try {
            var run = new MigrationRehearsal();
            run.exportSchema(run.source, "source");
            String reference = run.create("v4");
            run.migrate(reference, "4");
            run.exportSchema(reference, "v4");
            String fresh = run.create("fresh");
            run.migrate(fresh, "7");
            run.migrate(fresh, "7");
            run.session(fresh, "fresh");
            String clone = run.create("clone");
            run.cloneSource(clone);
            run.adoptClone(clone, reference);
            run.migrate(clone, "7");
            run.migrate(clone, "7");
            run.verifyCopiedData(clone);
            run.session(clone, "clone");
            run.exportSchema(fresh, "fresh");
            run.exportSchema(clone, "clone");
            run.verifySourceUnchanged();
            System.out.println("P0_PREPARE_PASS fresh=" + fresh + " clone=" + clone);
        } catch (Exception failure) {

            throw new IllegalStateException(
                    "P0_PREPARE_FAILED type="
                            + failure.getClass().getSimpleName()
                            + (failure instanceof SQLException sql
                                    ? " SQLState="
                                            + sql.getSQLState()
                                            + " code="
                                            + sql.getErrorCode()
                                    : "")
                            + (failure instanceof IllegalStateException
                                    ? " " + failure.getMessage()
                                    : ""));
        }
    }
}
