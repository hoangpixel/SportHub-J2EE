package com.sporthub.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "sporthub.parity.mysql", matches = "true")
class BookingParityMigrationMysqlTest {
    @Test
    void freshAndTeamV13UpgradeWithRestart() throws Exception {
        var credentials = new Properties();
        try (var reader =
                Files.newBufferedReader(
                        Path.of(
                                System.getProperty(
                                        "sporthub.mysql-test.credentials-file", ".env")))) {
            credentials.load(reader);
        }
        for (var key : List.of("DB_URL", "DB_USERNAME", "DB_PASSWORD"))
            if (System.getenv(key) != null) credentials.setProperty(key, System.getenv(key));
        String original = credentials.getProperty("DB_URL");
        assertTrue(
                original.matches(
                        "jdbc:mysql://(?:localhost|127[.]0[.]0[.]1):[0-9]+/[a-zA-Z0-9_]+(?:[?].*)?"));
        String base = original.substring(0, original.indexOf('/', "jdbc:mysql://".length()) + 1);
        String user = credentials.getProperty("DB_USERNAME"),
                password = credentials.getProperty("DB_PASSWORD");
        String uuid;
        try (var c =
                        DriverManager.getConnection(
                                base + "?useSSL=false&allowPublicKeyRetrieval=true",
                                user,
                                password);
                var st = c.createStatement();
                var rows = st.executeQuery("select @@server_uuid")) {
            assertTrue(rows.next());
            uuid = rows.getString(1);
        }
        for (String mode : List.of("fresh", "upgrade")) {
            String schema =
                    "sporthub_j2ee_test_parity_"
                            + mode
                            + "_"
                            + UUID.randomUUID().toString().substring(0, 8);
            String url =
                    base + schema + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC";
            try (var c =
                            DriverManager.getConnection(
                                    base + "?useSSL=false&allowPublicKeyRetrieval=true",
                                    user,
                                    password);
                    var st = c.createStatement()) {
                st.execute(
                        "CREATE DATABASE `"
                                + schema
                                + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
            }
            var ds = new DriverManagerDataSource(url, user, password);
            var env =
                    new MockEnvironment()
                            .withProperty(BookingParityMigration.ENABLED, "true")
                            .withProperty("sporthub.migration.enabled", "true")
                            .withProperty("sporthub.migration.schema", schema)
                            .withProperty("sporthub.migration.server-uuid", uuid)
                            .withProperty("spring.datasource.url", url)
                            .withProperty("spring.jpa.hibernate.ddl-auto", "validate");
            env.setActiveProfiles("migrate");
            var config = Flyway.configure().dataSource(ds);
            BookingParityMigration.customize(env, config);
            if (mode.equals("upgrade")) {
                var prefix = config.target("13").load();
                assertEquals(13, prefix.migrate().migrationsExecuted);
                assertEquals(13, prefix.info().applied().length);
                try (var c = ds.getConnection();
                        var st = c.createStatement()) {
                    st.execute(
                            "insert into users(id,email,username,status) values (970001,'parity@example.invalid','parity_legacy','ACTIVE')");
                    st.execute(
                            "insert into bookings(id,user_id,booking_code,booking_date,subtotal,discount_amount,total_amount,status,booking_type,created_at) values (970001,970001,'PARITY_LEGACY','2026-12-01',125000.50,0,125000.50,'PENDING','PRIVATE','2026-11-30 12:00:00')");
                }
                config.target("15");
            }
            var flyway = config.load();
            var guard = new FreshE2eGuard(ds, env);
            BookingParityMigration.execute(env, ds, guard, flyway);
            if (mode.equals("upgrade")) {
                try (var c = ds.getConnection();
                        var st = c.createStatement();
                        var rows =
                                st.executeQuery(
                                        "select user_id,booking_code,total_amount,created_at,request_fingerprint,quote_revision from bookings where id=970001")) {
                    assertTrue(rows.next());
                    assertEquals(970001, rows.getLong(1));
                    assertEquals("PARITY_LEGACY", rows.getString(2));
                    assertEquals(new java.math.BigDecimal("125000.50"), rows.getBigDecimal(3));
                    assertTrue(rows.getString(4).startsWith("2026-11-30 12:00:00"));
                    assertNull(rows.getString(5));
                    assertNull(rows.getString(6));
                }
            }
            assertEquals(15, flyway.info().applied().length);
            assertEquals(0, flyway.info().pending().length);
            BookingParityMigration.execute(env, ds, guard, flyway);

            try (var c = ds.getConnection();
                    var st = c.createStatement()) {
                st.execute(
                        "create table codex_test_schema_identity (server_uuid varchar(64) not null, schema_name varchar(64) not null)");
                try (var insert =
                        c.prepareStatement("insert into codex_test_schema_identity values (?,?)")) {
                    insert.setString(1, uuid);
                    insert.setString(2, schema);
                    insert.executeUpdate();
                }
            }
            Path session = Path.of("target/parity/" + mode + "-session.json");
            Files.createDirectories(session.getParent());
            new ObjectMapper()
                    .writeValue(
                            session.toFile(),
                            Map.of("schema", schema, "url", url, "serverUuid", uuid, "mode", mode));
            System.out.println(
                    "PARITY_MYSQL_PASS mode="
                            + mode
                            + " schema="
                            + schema
                            + " history=15 restart=validated");
        }
    }
}
