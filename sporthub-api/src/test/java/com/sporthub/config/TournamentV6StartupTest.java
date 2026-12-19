package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.*;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.*;

class TournamentV6StartupTest {
    @Test
    void existingV5VerifiesMembershipThenMigratesOnceThenVerifiesBothSchemasWithoutJdbc() {
        var env =
                new PortableDevelopmentGuardTest().env().withProperty("spring.flyway.target", "6");
        var ds = mock(DataSource.class);
        var sources = RuntimeMigrationManifest.load(env);
        var member = new MembershipIndependentRuntimeTest();
        var memberData = member.metadataFixture(MembershipMigrationManifest.load(env));
        var v6 = TournamentSchemaVerifierTest.fixture(sources, "sporthub_dev_alice");
        memberData.put(
                "view",
                List.of(
                        TournamentSchemaVerifierTest.row(
                                "VIEW_DEFINITION",
                                memberData.get("view").getFirst().get("VIEW_DEFINITION"),
                                "SECURITY_TYPE",
                                "DEFINER",
                                "DEFINER",
                                "root@localhost")));
        var stage = new AtomicInteger(5);
        var calls = new ArrayList<String>();
        var flyway = mock(Flyway.class);
        var info = mock(MigrationInfoService.class);
        var config = mock(org.flywaydb.core.api.configuration.Configuration.class);
        when(config.getDataSource()).thenReturn(ds);
        when(config.getTarget()).thenReturn(MigrationVersion.fromVersion("6"));
        when(config.getLocations())
                .thenReturn(new Location[] {new Location("classpath:db/migration")});
        when(config.isCleanDisabled()).thenReturn(true);
        when(config.isValidateOnMigrate()).thenReturn(true);
        when(config.getSchemas()).thenReturn(new String[0]);
        when(config.getTable()).thenReturn("flyway_schema_history");
        when(flyway.getConfiguration()).thenReturn(config);
        when(flyway.info()).thenReturn(info);
        var inventory = new ArrayList<MigrationInfo>();
        int i = 0;
        for (var source : RuntimeMigrationManifest.all(env).entrySet()) {
            var migration = mock(MigrationInfo.class);
            when(migration.getVersion()).thenReturn(MigrationVersion.fromVersion("" + (++i)));
            when(migration.getScript()).thenReturn(source.getKey());
            when(migration.getChecksum())
                    .thenReturn(
                            MembershipMigrationManifest.checksum(
                                    source.getKey(), source.getValue()));
            inventory.add(migration);
        }
        when(info.all()).thenReturn(inventory.toArray(MigrationInfo[]::new));
        when(flyway.migrate())
                .thenAnswer(
                        x -> {
                            calls.add("migrate");
                            assertTrue(calls.contains("membership-preflight"));
                            stage.set(6);
                            var result = new MigrateResult("9.22.3", "sporthub_dev_alice", null);
                            result.migrationsExecuted = 1;
                            return result;
                        });
        try (var boundary =
                        mockStatic(
                                PortableDevelopmentGuard.class,
                                call ->
                                        call.getMethod().getName().equals("connection")
                                                ? null
                                                : call.callRealMethod());
                var templates =
                        mockConstruction(
                                JdbcTemplate.class,
                                (jdbc, context) -> {
                                    when(jdbc.queryForObject(anyString(), eq(Integer.class)))
                                            .thenReturn(1);
                                    when(jdbc.query(anyString(), any(RowMapper.class)))
                                            .thenAnswer(
                                                    call -> {
                                                        String sql = call.getArgument(0);
                                                        if (sql.startsWith("SHOW GRANTS"))
                                                            return List.of(
                                                                    "GRANT ALL PRIVILEGES ON *.* TO 'root'@'localhost'");
                                                        return new PortableDevelopmentGuardTest()
                                                                .history(stage.get());
                                                    });
                                    when(jdbc.queryForList(anyString()))
                                            .thenAnswer(
                                                    call -> {
                                                        String sql = call.getArgument(0);
                                                        if (sql.startsWith("SELECT TABLE_NAME FROM")
                                                                || sql.startsWith(
                                                                        "SELECT TRIGGER_NAME FROM"))
                                                            return List.of();
                                                        if (sql.contains("flyway_schema_history"))
                                                            return stage.get() == 5
                                                                    ? memberData.get("history")
                                                                    : v6.get("history");
                                                        if (sql.startsWith("SELECT CURRENT_USER"))
                                                            return List.of(
                                                                    TournamentSchemaVerifierTest
                                                                            .row(
                                                                                    "principal",
                                                                                    "root@localhost",
                                                                                    "roles",
                                                                                    "NONE"));
                                                        if (sql.startsWith("SHOW GRANTS"))
                                                            return List.of(
                                                                    TournamentSchemaVerifierTest
                                                                            .row(
                                                                                    "grant",
                                                                                    "GRANT ALL PRIVILEGES ON *.* TO 'root'@'localhost'"));
                                                        if (sql.contains("tournament_management_")
                                                                || sql.startsWith(
                                                                        "SELECT DATABASE()")
                                                                || sql.contains("COLUMN_KEY"))
                                                            return TournamentSchemaVerifierTest
                                                                    .query(sql, v6);
                                                        if (sql.contains(
                                                                        "FROM team_membership_schema_triggers")
                                                                && stage.get() == 5)
                                                            calls.add("membership-preflight");
                                                        return member.metadataQuery(
                                                                sql, memberData);
                                                    });
                                })) {
            PortableDevelopmentGuard.migrate(env, ds, flyway);
            verify(flyway, times(1)).migrate();
            verify(flyway).validate();
            assertEquals(6, stage.get());
            verifyNoInteractions(ds);
            clearInvocations(flyway);
            PortableDevelopmentGuard.migrate(env, ds, flyway);
            verify(flyway, never()).migrate();
            verify(flyway).validate();
        }
    }
}
