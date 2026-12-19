package com.sporthub.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.config.SharedDatabaseSafetyConfig;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

public final class MysqlTestEnvironment {
    private static final Path SESSION =
            Path.of(
                    System.getProperty(
                            "sporthub.mysql-test.session", "target/mysql-test-session.json"));
    private static final String PREFIX = "sporthub_j2ee_test_";

    private MysqlTestEnvironment() {}

    private static Properties credentials() throws Exception {
        Properties values = new Properties();
        Path env = Path.of(System.getProperty("sporthub.mysql-test.credentials-file", ".env"));
        if (Files.exists(env)) {
            try (var reader = Files.newBufferedReader(env, StandardCharsets.UTF_8)) {
                values.load(reader);
            }
        }
        for (String key : new String[] {"DB_URL", "DB_USERNAME", "DB_PASSWORD"}) {
            String value = System.getenv(key);
            if (value != null) values.setProperty(key, value);
        }
        return values;
    }

    private static String baseUrl(Properties values) {
        String url = values.getProperty("DB_URL", "jdbc:mysql://localhost:3306/sporthub_j2ee");
        if (!url.matches(
                "jdbc:mysql://(?:localhost|127[.]0[.]0[.]1):[0-9]{1,5}/[a-zA-Z0-9_]+(?:[?][^#]*)?")) {
            throw new IllegalStateException(
                    "Test bootstrap requires an unambiguous local MySQL DB_URL");
        }
        return url.substring(0, url.indexOf('/', "jdbc:mysql://".length()) + 1);
    }

    private static Connection connect(String url, Properties values) throws Exception {
        Properties connection = new Properties();
        connection.setProperty("user", values.getProperty("DB_USERNAME", "root"));
        connection.setProperty("password", values.getProperty("DB_PASSWORD", ""));
        connection.setProperty("connectTimeout", "5000");
        connection.setProperty("socketTimeout", "15000");
        return DriverManager.getConnection(url, connection);
    }

    private static String query(Connection connection, String sql) throws Exception {
        try (var statement = connection.createStatement();
                var result = statement.executeQuery(sql)) {
            if (!result.next()) throw new IllegalStateException("Missing database identity");
            return result.getString(1);
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 1 && "--verify".equals(args[0])) {
            Map<String, Object> properties = verifiedProperties();
            try (Connection connection =
                    connect((String) properties.get("spring.datasource.url"), credentials())) {
                System.out.println(
                        "MYSQL_TEST_VERIFIED schema="
                                + connection.getCatalog()
                                + " tables="
                                + query(
                                        connection,
                                        "select count(*) from information_schema.tables where table_schema = database()")
                                + " bookings="
                                + query(connection, "select count(*) from bookings")
                                + " payments="
                                + query(connection, "select count(*) from payments"));
            }
            return;
        }
        if (args.length != 0)
            throw new IllegalArgumentException(
                    "Use no arguments to bootstrap or --verify to inspect the test schema");
        Properties values = credentials();
        String base = baseUrl(values);
        String schema =
                PREFIX
                        + LocalDate.now().toString().replace("-", "")
                        + "_"
                        + UUID.randomUUID().toString().substring(0, 8);
        String url =
                base
                        + schema
                        + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Ho_Chi_Minh";
        validate(url, schema);
        String server;
        String shared;
        try (Connection connection =
                connect(base + "?useSSL=false&allowPublicKeyRetrieval=true", values)) {
            server = query(connection, "select @@server_uuid");
            String configured = values.getProperty("DB_URL", base + "sporthub_j2ee");
            shared = configured.substring(base.length()).split("[?]", 2)[0];
            if (schema.equalsIgnoreCase(shared))
                throw new IllegalStateException("Refusing shared schema");
            try (var statement =
                    connection.prepareStatement(
                            "select count(*) from information_schema.schemata where schema_name = ?")) {
                statement.setString(1, schema);
                try (var result = statement.executeQuery()) {
                    result.next();
                    if (result.getInt(1) != 0)
                        throw new IllegalStateException(
                                "Test schema already exists; never reset/reuse it");
                }
            }
            System.out.println(
                    "MYSQL_TEST_DESTINATION_VERIFIED schema="
                            + schema
                            + " server="
                            + server
                            + " shared="
                            + shared);
            try (var statement = connection.createStatement()) {
                statement.executeUpdate(
                        "CREATE DATABASE \u0060"
                                + schema
                                + "\u0060 CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
            }
        }
        int statements = 0;
        try (Connection connection = connect(url, values)) {
            if (!schema.equals(connection.getCatalog())
                    || !server.equals(query(connection, "select @@server_uuid"))) {
                throw new IllegalStateException("Destination changed before bootstrap");
            }
            if (!"0"
                    .equals(
                            query(
                                    connection,
                                    "select count(*) from information_schema.tables where table_schema = database()"))) {
                throw new IllegalStateException("Bootstrap only accepts a new empty schema");
            }
            String script =
                    Files.readString(Path.of("src/test/resources/mysql/isolated-bootstrap.sql"));
            script = script.replaceAll("(?m)^--[^\r\n]*", "");
            for (String sql : script.split(";")) {
                sql = sql.trim();
                if (sql.isEmpty()) continue;
                if (!(sql.matches("(?s)create table [a-z_]+ [(].*")
                        || sql.matches(
                                "(?s)create (?:unique )?index [a-zA-Z0-9_]+ on [a-z_]+ [(].*")
                        || sql.matches("(?s)alter table [a-z_]+ add constraint .*"))) {
                    throw new IllegalStateException("Unexpected SQL in isolated bootstrap");
                }
                try (var statement = connection.createStatement()) {
                    statement.execute(sql);
                }
                statements++;
            }
            try (var statement = connection.createStatement()) {
                statement.execute(
                        "create table codex_test_schema_identity (server_uuid varchar(64) not null, schema_name varchar(64) not null)");
            }
            try (var statement =
                    connection.prepareStatement(
                            "insert into codex_test_schema_identity values (?, ?)")) {
                statement.setString(1, server);
                statement.setString(2, schema);
                statement.executeUpdate();
            }
        }
        Files.createDirectories(SESSION.getParent());
        new ObjectMapper()
                .writeValue(
                        SESSION.toFile(),
                        Map.of(
                                "schema",
                                schema,
                                "url",
                                url,
                                "serverUuid",
                                server,
                                "sharedSchemaNotModified",
                                shared,
                                "bootstrapStatements",
                                statements));
        System.out.println("MYSQL_TEST_BOOTSTRAPPED statements=" + statements);
    }

    private static void validate(String url, String schema) {
        var environment = new StandardEnvironment();
        environment
                .getPropertySources()
                .addFirst(
                        new MapPropertySource(
                                "isolated-test",
                                Map.of(
                                        "spring.datasource.url",
                                        url,
                                        "spring.jpa.hibernate.ddl-auto",
                                        "validate",
                                        "spring.sql.init.mode",
                                        "never",
                                        "spring.flyway.enabled",
                                        "false",
                                        "spring.liquibase.enabled",
                                        "false",
                                        "sporthub.payment.mock-enabled",
                                        "true",
                                        "sporthub.mysql-test.enabled",
                                        "true",
                                        "sporthub.mysql-test.schema",
                                        schema)));
        SharedDatabaseSafetyConfig.validate(environment);
    }

    public static Map<String, Object> verifiedProperties() throws Exception {
        var session = new ObjectMapper().readTree(SESSION.toFile());
        String url = session.path("url").asText();
        String schema = session.path("schema").asText();
        validate(url, schema);
        Properties credentials = credentials();
        if (!url.startsWith(baseUrl(credentials)))
            throw new IllegalStateException("Local server configuration changed");
        try (Connection connection = connect(url, credentials)) {
            if (!schema.equals(connection.getCatalog())
                    || !session.path("serverUuid")
                            .asText()
                            .equals(query(connection, "select @@server_uuid"))
                    || (session.path("sharedVersion").asInt() != 24
                            && !schema.equals(
                                    query(
                                            connection,
                                            "select schema_name from codex_test_schema_identity")))
                    || (session.path("sharedVersion").asInt() != 24
                            && !session.path("serverUuid")
                                    .asText()
                                    .equals(
                                            query(
                                                    connection,
                                                    "select server_uuid from codex_test_schema_identity")))) {
                throw new IllegalStateException("Test schema ownership verification failed");
            }
        }
        if (session.path("sharedVersion").asInt() == 24)
            com.sporthub.config.SharedBookingMysqlTest.verify(
                    url,
                    credentials.getProperty("DB_USERNAME"),
                    credentials.getProperty("DB_PASSWORD"));
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("spring.datasource.url", url);
        properties.put(
                "spring.datasource.username", credentials.getProperty("DB_USERNAME", "root"));
        properties.put("spring.datasource.password", credentials.getProperty("DB_PASSWORD", ""));
        properties.put("spring.datasource.driver-class-name", "com.mysql.cj.jdbc.Driver");
        properties.put("spring.jpa.hibernate.ddl-auto", "validate");
        properties.put("spring.sql.init.mode", "never");
        properties.put("spring.flyway.enabled", "false");
        properties.put("spring.liquibase.enabled", "false");
        properties.put("sporthub.seed.enabled", "false");
        properties.put("sporthub.payment.mock-enabled", "true");
        properties.put("sporthub.mysql-test.enabled", "true");
        properties.put("sporthub.mysql-test.schema", schema);
        return properties;
    }
}
