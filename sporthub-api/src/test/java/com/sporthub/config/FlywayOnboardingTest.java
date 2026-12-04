package com.sporthub.config;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.sql.DriverManager;
import static org.junit.jupiter.api.Assertions.*;

class FlywayOnboardingTest {
    @TempDir Path migrations;

    Flyway flyway(String url) {
        return Flyway.configure()
                .dataSource(url, "sa", "")
                .locations("filesystem:" + migrations.toAbsolutePath())
                .baselineOnMigrate(false)
                .cleanDisabled(true)
                .createSchemas(false)
                .load();
    }

    @Test
    void nonEmptyLegacyWithoutHistoryIsRefusedAndPreserved() throws Exception {
        String url = "jdbc:h2:mem:legacy_" + java.util.UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
        Files.writeString(migrations.resolve("V1__new.sql"), "CREATE TABLE fresh_marker(id INT);");
        try (var c = DriverManager.getConnection(url, "sa", "");
                var s = c.createStatement()) {
            s.execute("CREATE TABLE legacy_marker(id INT)");
            s.execute("INSERT INTO legacy_marker VALUES(7)");
            assertThrows(org.flywaydb.core.api.FlywayException.class, () -> flyway(url).migrate());
            try (var r = s.executeQuery("SELECT id FROM legacy_marker")) {
                assertTrue(r.next());
                assertEquals(7, r.getInt(1));
            }
            assertThrows(
                    java.sql.SQLException.class,
                    () -> s.executeQuery("SELECT * FROM fresh_marker"));
        }
    }

    @Test
    void emptySchemaMigratesAndRerunAppliesOnlyNewVersions() throws Exception {
        String url = "jdbc:h2:mem:fresh_" + java.util.UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
        Files.writeString(
                migrations.resolve("V1__core.sql"), "CREATE TABLE marker(id INT PRIMARY KEY);");
        assertEquals(1, flyway(url).migrate().migrationsExecuted);
        assertEquals(0, flyway(url).migrate().migrationsExecuted);
        Files.writeString(
                migrations.resolve("V2__feature.sql"), "ALTER TABLE marker ADD label VARCHAR(20);");
        assertEquals(1, flyway(url).migrate().migrationsExecuted);
        assertEquals(0, flyway(url).migrate().migrationsExecuted);
    }
}
