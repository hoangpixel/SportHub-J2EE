package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.flywaydb.core.api.configuration.ClassicConfiguration;
import org.flywaydb.core.internal.parser.ParsingContext;
import org.flywaydb.database.mysql.MySQLParser;

class TournamentManagementMigrationTest {
    @Test
    void reviewedV6IsPublishedByteForByteAndParsesTwoTablesTwoTriggers() throws Exception {
        var file =
                Path.of(
                        "../docs/database/drafts/tournament-management/V6__tournament_management.READY-FOR-REVIEW.sql");
        String sql = Files.readString(file);
        var config = new ClassicConfiguration();
        config.setPlaceholderReplacement(false);
        int tables = 0, triggers = 0;
        try (var statements =
                new MySQLParser(config, new ParsingContext())
                        .parse(
                                MembershipMigrationManifest.resource(
                                        "V6__tournament_management.sql", sql))) {
            while (statements.hasNext()) {
                String statement = statements.next().getSql();
                if (statement.contains("CREATE TABLE")) tables++;
                else if (statement.contains("CREATE TRIGGER")) triggers++;
                else fail(statement);
                assertFalse(statement.contains("DELIMITER"));
            }
        }
        assertEquals(2, tables);
        assertEquals(2, triggers);
        assertFalse(sql.contains("ALTER TABLE"));
        assertFalse(sql.contains("CREATE TABLE rank"));
        assertFalse(sql.contains("CREATE TABLE matches"));
        try (var runtime = Files.list(Path.of("src/main/resources/db/migration"))) {
            assertEquals(
                    RuntimeMigrationSelection.repositorySources().keySet(),
                    runtime.filter(f -> f.toString().endsWith(".sql"))
                            .map(f -> f.getFileName().toString())
                            .collect(java.util.stream.Collectors.toSet()));
        }
        assertArrayEquals(
                Files.readAllBytes(file),
                Files.readAllBytes(
                        Path.of("src/main/resources/db/migration/V6__tournament_management.sql")));
        assertEquals(
                6,
                RuntimeMigrationManifest.load(new org.springframework.mock.env.MockEnvironment())
                        .size());
    }

    @Test
    void realFlywayInventoryAndSixVersionHistoryValidateWithoutExecutingDdl() throws Exception {
        var sources =
                RuntimeMigrationManifest.load(new org.springframework.mock.env.MockEnvironment());
        var ds = new org.h2.jdbcx.JdbcDataSource();
        ds.setURL("jdbc:h2:mem:v6_history_" + java.util.UUID.randomUUID());
        try (var connection = ds.getConnection()) {
            var config =
                    org.flywaydb.core.Flyway.configure()
                            .dataSource(ds)
                            .locations("classpath:db/migration")
                            .target("6")
                            .cleanDisabled(true)
                            .baselineOnMigrate(false)
                            .createSchemas(false)
                            .outOfOrder(false);
            RuntimeMigrationSelection.customize(
                    new org.springframework.mock.env.MockEnvironment(), config);
            var flyway = config.load();
            SafeFlywayConfiguration.requireInventory(
                    flyway.info().all(),
                    RuntimeMigrationManifest.all(
                            new org.springframework.mock.env.MockEnvironment()));
            assertEquals(6, flyway.info().pending().length);
            MembershipIndependentRuntimeTest.createManifestHistory(connection, sources);
            assertDoesNotThrow(() -> MembershipMigrationManifest.validate(ds, sources));
            try (var statement = connection.createStatement()) {
                statement.executeUpdate(
                        "UPDATE \"flyway_schema_history\" SET \"checksum\"=0 WHERE \"version\"='6'");
            }
            assertThrows(
                    org.flywaydb.core.api.exception.FlywayValidateException.class,
                    () -> MembershipMigrationManifest.validate(ds, sources));
        }
    }

    @Test
    void freshExistingV5AndV4HaveExactMigrationCountsAndRequireUpgradeConsent() {
        var fixture = new PortableDevelopmentGuardTest();
        var sources = RuntimeMigrationManifest.load(fixture.env());
        assertEquals(
                PortableDevelopmentGuard.Plan.FRESH,
                PortableDevelopmentGuard.plan(java.util.List.of(), 0, sources, false));
        assertThrows(
                IllegalStateException.class,
                () -> PortableDevelopmentGuard.plan(fixture.history(5), 0, sources, false));
        assertEquals(
                PortableDevelopmentGuard.Plan.UPGRADE_V5,
                PortableDevelopmentGuard.plan(fixture.history(5), 0, sources, true));
        assertEquals(
                PortableDevelopmentGuard.Plan.UPGRADE_V4,
                PortableDevelopmentGuard.plan(fixture.history(4), 0, sources, true));
        assertEquals(
                PortableDevelopmentGuard.Plan.VALIDATE,
                PortableDevelopmentGuard.plan(fixture.history(6), 20, sources, false));
        for (var entry :
                java.util.Map.of(
                                PortableDevelopmentGuard.Plan.FRESH,
                                6,
                                PortableDevelopmentGuard.Plan.UPGRADE_V4,
                                2,
                                PortableDevelopmentGuard.Plan.UPGRADE_V5,
                                1)
                        .entrySet()) {
            var flyway = org.mockito.Mockito.mock(org.flywaydb.core.Flyway.class);
            var result = new org.flywaydb.core.api.output.MigrateResult("9.22.3", "fixture", null);
            result.migrationsExecuted = entry.getValue();
            org.mockito.Mockito.when(flyway.migrate()).thenReturn(result);
            PortableDevelopmentGuard.executePlan(entry.getKey(), flyway);
            org.mockito.Mockito.verify(flyway, org.mockito.Mockito.times(1)).migrate();
            org.mockito.Mockito.verify(flyway).validate();
        }
    }

    @Test
    void pinnedV6OnlyToleratesLineEndingsNotSourceDrift() throws Exception {
        String sql =
                RuntimeMigrationManifest.load(new org.springframework.mock.env.MockEnvironment())
                        .get(RuntimeMigrationManifest.SCRIPT);
        String lf = sql.replace("\r\n", "\n");
        assertEquals(RuntimeMigrationManifest.SHA256, RuntimeMigrationManifest.sourceSha(lf));
        assertEquals(
                RuntimeMigrationManifest.SHA256,
                RuntimeMigrationManifest.sourceSha(lf.replace("\n", "\r\n")));
        assertNotEquals(
                RuntimeMigrationManifest.SHA256,
                RuntimeMigrationManifest.sourceSha(sql + "-- drift"));
    }

    @Test
    void oldV5ApprovalCannotSilentlyAuthorizeV6ButExplicitExistingTargetCan() {
        var env =
                new PortableDevelopmentGuardTest()
                        .env()
                        .withProperty("sporthub.development.upgrade-v4-approved", "true");
        assertFalse(PortableDevelopmentGuard.upgradeApproved(env, 5));
        env.setProperty("spring.flyway.target", "6");
        assertTrue(PortableDevelopmentGuard.upgradeApproved(env, 5));
        assertTrue(PortableDevelopmentGuard.upgradeApproved(env, 4));
        env.setProperty("sporthub.development.upgrade-v4-approved", "false");
        assertFalse(PortableDevelopmentGuard.upgradeApproved(env, 4));
        assertTrue(PortableDevelopmentGuard.upgradeApproved(env, 5));
    }
}
