package com.sporthub.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "sporthub.booking.official-v15.mysql", matches = "true")
class BookingOfficialV15MysqlTest {
    @Test
    void guardedOfficialInstallationRestartAndActualBookingDelta() throws Exception {
        var credentials = new Properties();
        Path credentialFile =
                Path.of(System.getProperty("sporthub.booking.v15-test.credentials-file", ".env"));
        try (var reader = Files.newBufferedReader(credentialFile)) {
            credentials.load(reader);
        }
        for (String key : List.of("DB_URL", "DB_USERNAME", "DB_PASSWORD"))
            if (System.getenv(key) != null) credentials.setProperty(key, System.getenv(key));
        String original = credentials.getProperty("DB_URL");
        assertTrue(
                original.matches(
                        "jdbc:mysql://(?:localhost|127[.]0[.]0[.]1):[0-9]+/[a-zA-Z0-9_]+(?:[?].*)?"));
        String base = original.substring(0, original.indexOf('/', "jdbc:mysql://".length()) + 1);
        String schema =
                "sporthub_j2ee_test_official15_" + UUID.randomUUID().toString().substring(0, 8);
        String options =
                "?connectionTimeZone=%2B00%3A00&forceConnectionTimeZoneToSession=true&useSSL=false&allowPublicKeyRetrieval=true";
        String user = credentials.getProperty("DB_USERNAME"),
                password = credentials.getProperty("DB_PASSWORD");
        try (var connection = DriverManager.getConnection(base + options, user, password);
                var statement = connection.createStatement()) {
            try (var identity = statement.executeQuery("SELECT VERSION()")) {
                assertTrue(identity.next());
                var version =
                        java.util.regex.Pattern.compile("8\\.0\\.(\\d+)(?:[-+].*)?")
                                .matcher(identity.getString(1));
                assertTrue(
                        version.matches() && Integer.parseInt(version.group(1)) >= 16,
                        "Official guards require MySQL 8.0.16+ in the 8.0 series; do not bypass them");
            }
            statement.execute(
                    "CREATE DATABASE `"
                            + schema
                            + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
            if (Boolean.parseBoolean(
                    credentials.getProperty("TEST_PROVISION_SCOPED_USER", "false"))) {

                assertEquals("jdbc:mysql://localhost:13308/", base);
                assertEquals("root", user);
                assertNotEquals(
                        Path.of(".env").toAbsolutePath().normalize(),
                        credentialFile.toAbsolutePath().normalize());
                user = "booking_test_" + UUID.randomUUID().toString().substring(0, 8);
                password =
                        UUID.randomUUID().toString().replace("-", "")
                                + UUID.randomUUID().toString().replace("-", "");
                statement.execute(
                        "CREATE USER '" + user + "'@'%' IDENTIFIED BY '" + password + "'");
                statement.execute(
                        "GRANT ALL PRIVILEGES ON `"
                                + schema.replace("_", "\\_")
                                + "`.* TO '"
                                + user
                                + "'@'%'");
            }
        }
        System.out.println("OFFICIAL_V15_NEW_TARGET schema=" + schema);

        Path privateSession =
                Path.of("target/booking-shared-preparation/runtime-" + schema + ".properties");
        Files.createDirectories(privateSession.getParent());
        var runtime = new Properties();
        runtime.setProperty("DB_URL", base + schema + options);
        runtime.setProperty("DB_USERNAME", user);
        runtime.setProperty("DB_PASSWORD", password);
        runtime.setProperty(
                "JWT_SECRET",
                Base64.getEncoder()
                        .encodeToString(
                                UUID.randomUUID()
                                        .toString()
                                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        try (var writer = Files.newBufferedWriter(privateSession)) {
            runtime.store(writer, "Private local test session; never commit");
        }
        var ds = new DriverManagerDataSource(base + schema + options, user, password);
        var env =
                new MockEnvironment()
                        .withProperty("spring.datasource.url", base + schema + options)
                        .withProperty("spring.datasource.username", user)
                        .withProperty("spring.datasource.password", password)
                        .withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                        .withProperty("spring.sql.init.mode", "never")
                        .withProperty(DevelopmentV13Bootstrap.ENABLED, "true")
                        .withProperty("sporthub.development.team-rank-runtime", "true")
                        .withProperty("sporthub.batch.enabled", "true");
        env.setActiveProfiles("dev");

        PortableDevelopmentGuard.connection(env, ds, false);
        var preflight = new JdbcTemplate(ds);
        DevelopmentV13Bootstrap.requireGrants(
                preflight.query("SHOW GRANTS FOR CURRENT_USER()", (r, n) -> r.getString(1)),
                schema,
                user);
        var config =
                Flyway.configure()
                        .dataSource(ds)
                        .locations("classpath:db/migration")
                        .cleanDisabled(true)
                        .baselineOnMigrate(false)
                        .createSchemas(false)
                        .outOfOrder(false)
                        .validateOnMigrate(true);
        new SafeFlywayConfiguration().membershipMigrationTarget(env).customize(config);
        var flyway = config.load();
        DevelopmentV13Bootstrap.execute(env, ds, flyway, new AtomicBoolean());
        assertEquals(15, flyway.info().applied().length);
        assertEquals(0, flyway.info().pending().length);
        BatchSchemaVerifier.verifyInstalled(env, ds);

        DevelopmentV13Bootstrap.execute(env, ds, flyway, new AtomicBoolean());
        var query = new JdbcTemplate(ds);
        assertEquals(
                Set.of(
                        "id",
                        "user_id",
                        "booking_code",
                        "booking_date",
                        "subtotal",
                        "discount_amount",
                        "total_amount",
                        "status",
                        "booking_type",
                        "note",
                        "created_at",
                        "updated_at"),
                new HashSet<>(
                        query.queryForList(
                                "SELECT COLUMN_NAME FROM information_schema.columns WHERE table_schema=database() AND table_name='bookings'",
                                String.class)));
        assertEquals(
                0,
                query.queryForObject(
                        "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=database() AND table_name IN ('payments','vouchers','reviews','voucher_usages','payos_webhook_events')",
                        Integer.class));
        assertEquals(
                1,
                query.queryForObject(
                        "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=database() AND table_name='venue_staff_assignments'",
                        Integer.class));
        var evidence = new LinkedHashMap<String, Object>();
        evidence.put("schema", schema);
        evidence.put(
                "history",
                query.queryForList(
                        "SELECT installed_rank,version,script,checksum,success FROM flyway_schema_history ORDER BY installed_rank"));
        evidence.put(
                "columns",
                query.queryForList(
                        "SELECT TABLE_NAME,COLUMN_NAME,COLUMN_TYPE,IS_NULLABLE,COLUMN_DEFAULT FROM information_schema.columns WHERE table_schema=database() AND table_name IN ('bookings','booking_details','venue_staff_assignments') ORDER BY TABLE_NAME,ORDINAL_POSITION"));
        evidence.put(
                "indexes",
                query.queryForList(
                        "SELECT TABLE_NAME,INDEX_NAME,NON_UNIQUE,SEQ_IN_INDEX,COLUMN_NAME FROM information_schema.statistics WHERE table_schema=database() AND table_name IN ('bookings','booking_details','venue_staff_assignments') ORDER BY TABLE_NAME,INDEX_NAME,SEQ_IN_INDEX"));
        evidence.put(
                "constraints",
                query.queryForList(
                        "SELECT TABLE_NAME,CONSTRAINT_NAME,COLUMN_NAME,REFERENCED_TABLE_NAME,REFERENCED_COLUMN_NAME FROM information_schema.key_column_usage WHERE table_schema=database() AND table_name IN ('bookings','booking_details','venue_staff_assignments') ORDER BY TABLE_NAME,CONSTRAINT_NAME,ORDINAL_POSITION"));
        Path output = Path.of("target/booking-shared-preparation/official-v15-" + schema + ".json");
        Files.createDirectories(output.getParent());
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(output.toFile(), evidence);
        System.out.println(
                "OFFICIAL_V15_VERIFIED schema="
                        + schema
                        + " restart=verified candidate=NOT_EXECUTED evidence="
                        + output);
    }
}
