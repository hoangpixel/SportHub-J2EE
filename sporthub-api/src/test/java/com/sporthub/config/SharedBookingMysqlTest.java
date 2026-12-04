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

@EnabledIfSystemProperty(named = "sporthub.shared.mysql", matches = "true")
public class SharedBookingMysqlTest {
    @Test
    @EnabledIfSystemProperty(named = "sporthub.shared.negative", matches = "true")
    void unknownFinancialColumnIsRejectedAndDiagnosticSchemaIsPreserved() throws Exception {
        var p = properties(Path.of("target/shared-booking-tests/fresh.properties"));
        assertTrue(p.getProperty("DB_URL").contains("/sporthub_j2ee_test_shared_"));
        verify(p.getProperty("DB_URL"), p.getProperty("DB_USERNAME"), p.getProperty("DB_PASSWORD"));
        var jdbc =
                new JdbcTemplate(
                        new DriverManagerDataSource(
                                p.getProperty("DB_URL"),
                                p.getProperty("DB_USERNAME"),
                                p.getProperty("DB_PASSWORD")));
        jdbc.execute("ALTER TABLE payments ADD COLUMN unexpected_guard_probe INT NULL");
        assertThrows(
                IllegalStateException.class,
                () ->
                        verify(
                                p.getProperty("DB_URL"),
                                p.getProperty("DB_USERNAME"),
                                p.getProperty("DB_PASSWORD")));
    }

    @Test
    @EnabledIfSystemProperty(named = "sporthub.shared.inspect", matches = "true")
    void verifyPreviouslyInstalledSchemaReadOnly() throws Exception {
        var p = properties(Path.of("target/shared-booking-tests/fresh.properties"));
        verify(p.getProperty("DB_URL"), p.getProperty("DB_USERNAME"), p.getProperty("DB_PASSWORD"));
    }

    static final String OPTIONS =
            "?connectionTimeZone=%2B00%3A00&forceConnectionTimeZoneToSession=true&useSSL=false&allowPublicKeyRetrieval=true";

    static Properties properties(Path path) throws Exception {
        var p = new Properties();
        try (var r = Files.newBufferedReader(path)) {
            p.load(r);
        }
        return p;
    }

    public static MockEnvironment environment(String url, String user, String password) {
        var env =
                new MockEnvironment()
                        .withProperty("spring.datasource.url", url)
                        .withProperty("spring.datasource.username", user)
                        .withProperty("spring.datasource.password", password)
                        .withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                        .withProperty("spring.sql.init.mode", "never")
                        .withProperty("DB_AUTO_MIGRATE_V15", "true")
                        .withProperty("TEAM_RANK_RUNTIME_ENABLED", "true")
                        .withProperty("sporthub.batch.enabled", "true");
        env.setActiveProfiles("dev");
        return env;
    }

    public static void verify(String url, String user, String password) {
        var uri = java.net.URI.create(url.substring(5));
        String guarded =
                "jdbc:mysql://" + uri.getHost() + ":" + uri.getPort() + uri.getPath() + OPTIONS;
        BatchSchemaVerifier.verifyInstalled(
                environment(guarded, user, password),
                new DriverManagerDataSource(guarded, user, password));
    }

    static void run(Properties p) {
        var ds =
                new DriverManagerDataSource(
                        p.getProperty("DB_URL"),
                        p.getProperty("DB_USERNAME"),
                        p.getProperty("DB_PASSWORD"));
        var env =
                environment(
                        p.getProperty("DB_URL"),
                        p.getProperty("DB_USERNAME"),
                        p.getProperty("DB_PASSWORD"));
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
        assertEquals(27, flyway.info().applied().length);
        assertEquals(0, flyway.info().pending().length);
        BatchSchemaVerifier.verifyInstalled(env, ds);
        DevelopmentV13Bootstrap.execute(env, ds, flyway, new AtomicBoolean());
    }

    @Test
    @EnabledIfSystemProperty(named = "sporthub.shared.upgrade-file", matches = ".+")
    void upgradeRealTeamV23PreservesHistoryBookingsAndBatchSequences() throws Exception {
        var p = properties(Path.of(System.getProperty("sporthub.shared.upgrade-file")));
        assertTrue(
                p.getProperty("DB_URL")
                        .matches(
                                "jdbc:mysql://localhost:13308/sporthub_dev_shared_upgrade_[a-z0-9]{8}\\?.*"));
        var jdbc =
                new JdbcTemplate(
                        new DriverManagerDataSource(
                                p.getProperty("DB_URL"),
                                p.getProperty("DB_USERNAME"),
                                p.getProperty("DB_PASSWORD")));
        var history =
                jdbc.queryForList(
                        "SELECT installed_rank,version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank");
        assertEquals(23, history.size());
        var originals =
                jdbc.queryForList(
                        "SELECT id,booking_code,total_amount,status FROM bookings ORDER BY id");
        assertEquals(3, originals.size());
        run(p);
        assertEquals(
                history,
                jdbc.queryForList(
                        "SELECT installed_rank,version,script,checksum,success,type FROM flyway_schema_history WHERE installed_rank<=23 ORDER BY installed_rank"));
        assertEquals(
                originals,
                jdbc.queryForList(
                        "SELECT id,booking_code,total_amount,status FROM bookings ORDER BY id"));
        assertEquals(
                "2026-11-01 00:00:00",
                jdbc.queryForObject(
                        "SELECT DATE_FORMAT(created_at,'%Y-%m-%d %H:%i:%s') FROM bookings WHERE id=900001",
                        String.class));
        assertEquals(
                "2026-11-01 01:00:00",
                jdbc.queryForObject(
                        "SELECT DATE_FORMAT(created_at,'%Y-%m-%d %H:%i:%s') FROM bookings WHERE id=900002",
                        String.class));
        assertEquals(
                "2026-11-03 00:00:00",
                jdbc.queryForObject(
                        "SELECT DATE_FORMAT(created_at,'%Y-%m-%d %H:%i:%s') FROM bookings WHERE id=900003",
                        String.class));
        assertEquals(7L, jdbc.queryForObject("SELECT ID FROM BATCH_JOB_SEQ", Long.class));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM payments", Long.class));
    }

    private Properties provisionFixture() throws Exception {
        var root = new Properties();
        String credentials = System.getProperty("sporthub.shared.credentials-file");
        if (credentials != null) root = properties(Path.of(credentials));
        else {
            for (String key : List.of("DB_URL", "DB_USERNAME", "DB_PASSWORD"))
                root.setProperty(
                        key, Objects.requireNonNull(System.getenv("SPORTHUB_MYSQL_TEST_" + key)));
        }
        var endpoint = java.net.URI.create(root.getProperty("DB_URL").substring(5));
        assertEquals("localhost", endpoint.getHost());
        assertTrue(Set.of(3306, 13308).contains(endpoint.getPort()));
        String base = "jdbc:mysql://localhost:" + endpoint.getPort() + "/";
        String suffix = UUID.randomUUID().toString().substring(0, 8),
                schema = "sporthub_j2ee_test_shared_" + suffix;
        String user = "shared_test_" + suffix,
                password = UUID.randomUUID().toString().replace("-", "");
        try (var c =
                        DriverManager.getConnection(
                                base + OPTIONS,
                                root.getProperty("DB_USERNAME"),
                                root.getProperty("DB_PASSWORD"));
                var s = c.createStatement()) {
            s.execute(
                    "CREATE DATABASE `"
                            + schema
                            + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
            s.execute("CREATE USER '" + user + "'@'%' IDENTIFIED BY '" + password + "'");
            s.execute(
                    "GRANT ALL PRIVILEGES ON `"
                            + schema.replace("_", "\\_")
                            + "`.* TO '"
                            + user
                            + "'@'%'");
        }
        var p = new Properties();
        p.setProperty("DB_URL", base + schema + OPTIONS);
        p.setProperty("DB_USERNAME", user);
        p.setProperty("DB_PASSWORD", password);
        return p;
    }

    @Test
    void freshInstallAndRestartThroughProductionGuard() throws Exception {
        var p = provisionFixture();
        Path dir = Path.of("target/shared-booking-tests");
        Files.createDirectories(dir);
        try (var w = Files.newBufferedWriter(dir.resolve("fresh.properties"))) {
            p.store(w, "Private test credentials");
        }
        run(p);
        var jdbc =
                new JdbcTemplate(
                        new DriverManagerDataSource(
                                p.getProperty("DB_URL"),
                                p.getProperty("DB_USERNAME"),
                                p.getProperty("DB_PASSWORD")));
        String uuid = jdbc.queryForObject("SELECT @@server_uuid", String.class);
        String schema = jdbc.queryForObject("SELECT DATABASE()", String.class);
        new ObjectMapper()
                .writeValue(
                        dir.resolve("fresh.json").toFile(),
                        Map.of("schema", schema, "serverUuid", uuid, "sharedVersion", 27));
        System.out.println("SHARED_FRESH_RESTART_VERIFIED schema=" + schema);
    }

    @Test
    void upgradeV25PreservesExistingHistoryAndPaymentTargetConstraint() throws Exception {
        var p = provisionFixture();
        var ds =
                new DriverManagerDataSource(
                        p.getProperty("DB_URL"),
                        p.getProperty("DB_USERNAME"),
                        p.getProperty("DB_PASSWORD"));
        var env =
                environment(
                        p.getProperty("DB_URL"),
                        p.getProperty("DB_USERNAME"),
                        p.getProperty("DB_PASSWORD"));
        var fixture =
                Flyway.configure()
                        .dataSource(ds)
                        .locations("classpath:db/migration")
                        .cleanDisabled(true)
                        .baselineOnMigrate(false)
                        .createSchemas(false)
                        .outOfOrder(false)
                        .validateOnMigrate(true);
        new SafeFlywayConfiguration().membershipMigrationTarget(env).customize(fixture);

        assertEquals(
                25,
                fixture.callbacks(new org.flywaydb.core.api.callback.Callback[0])
                        .target("25")
                        .load()
                        .migrate()
                        .migrationsExecuted);
        var jdbc = new JdbcTemplate(ds);
        var history = DevelopmentAutoMigration.history(jdbc);
        assertEquals(25, history.size());
        run(p);
        assertEquals(history, DevelopmentAutoMigration.history(jdbc).subList(0, 25));
        assertEquals(
                1,
                jdbc.queryForObject(
                        """
                SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS
                WHERE constraint_schema=DATABASE() AND table_name='payments'
                  AND constraint_name='chk_payments_target' AND enforced='YES'
                """,
                        Integer.class));
    }
}
