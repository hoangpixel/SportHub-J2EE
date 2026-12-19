package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.flywaydb.core.*;
import org.flywaydb.core.api.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.*;

class TournamentV7StartupTest {
    @Test
    void ordinarySixIsValidateOnlyExplicitSevenUpgradesOnceAndLaterDefaultStartupValidatesSeven() {
        var env =
                new PortableDevelopmentGuardTest()
                        .env()
                        .withProperty(
                                "spring.datasource.url",
                                "jdbc:mysql://localhost:3306/sporthub_dev_hoang")
                        .withProperty("spring.flyway.target", "6");
        var ds = mock(DataSource.class);
        var sources = RuntimeMigrationManifest.all(env);
        var six =
                TournamentSchemaVerifierTest.fixture(
                        RuntimeMigrationManifest.load(env), "sporthub_dev_hoang");
        var full = TournamentSchemaVerifierTest.fixture(sources, "sporthub_dev_hoang");
        var seven = TournamentLocationCandidateTest.fixture();
        var member = new MembershipIndependentRuntimeTest();
        var data = member.metadataFixture(sources);
        var view = new HashMap<>(data.get("view").getFirst());
        view.put("DEFINER", "root@localhost");
        data.put("view", List.of(view));
        var stage = new AtomicInteger(6);
        var flyway = mock(Flyway.class);
        var info = mock(MigrationInfoService.class);
        var config = mock(org.flywaydb.core.api.configuration.Configuration.class);
        when(config.getDataSource()).thenReturn(ds);
        when(config.getTarget())
                .thenAnswer(
                        x -> MigrationVersion.fromVersion(env.getProperty("spring.flyway.target")));
        when(config.getLocations())
                .thenReturn(new Location[] {new Location("classpath:db/migration")});
        when(config.isCleanDisabled()).thenReturn(true);
        when(config.isValidateOnMigrate()).thenReturn(true);
        when(config.getSchemas()).thenReturn(new String[0]);
        when(config.getTable()).thenReturn("flyway_schema_history");
        when(flyway.getConfiguration()).thenReturn(config);
        when(flyway.info()).thenReturn(info);
        var inventory = new ArrayList<MigrationInfo>();
        int n = 0;
        for (var source : sources.entrySet()) {
            var m = mock(MigrationInfo.class);
            when(m.getVersion()).thenReturn(MigrationVersion.fromVersion("" + (++n)));
            when(m.getScript()).thenReturn(source.getKey());
            when(m.getChecksum())
                    .thenReturn(
                            MembershipMigrationManifest.checksum(
                                    source.getKey(), source.getValue()));
            inventory.add(m);
        }
        when(info.all()).thenReturn(inventory.toArray(MigrationInfo[]::new));
        when(flyway.migrate())
                .thenAnswer(
                        x -> {
                            assertEquals(6, stage.getAndSet(7));
                            var r =
                                    new org.flywaydb.core.api.output.MigrateResult(
                                            "9.22.3", "fixture", null);
                            r.migrationsExecuted = 1;
                            return r;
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
                                                        var history =
                                                                new ArrayList<
                                                                        PortableDevelopmentGuard
                                                                                .Applied>();
                                                        int i = 0;
                                                        for (var e : sources.entrySet()) {
                                                            if (i == stage.get()) break;
                                                            history.add(
                                                                    new PortableDevelopmentGuard
                                                                            .Applied(
                                                                            "" + (++i),
                                                                            e.getKey(),
                                                                            MembershipMigrationManifest
                                                                                    .checksum(
                                                                                            e
                                                                                                    .getKey(),
                                                                                            e
                                                                                                    .getValue()),
                                                                            true,
                                                                            "SQL"));
                                                        }
                                                        return history;
                                                    });
                                    when(jdbc.queryForList(anyString()))
                                            .thenAnswer(
                                                    call -> {
                                                        String sql = call.getArgument(0);
                                                        if (sql.startsWith("SELECT TABLE_NAME FROM")
                                                                || sql.startsWith(
                                                                        "SELECT INDEX_NAME FROM"))
                                                            return List.of();
                                                        if (sql.contains("version='7'")
                                                                || sql.contains(
                                                                        "tournament_default_courts")
                                                                || sql.contains(
                                                                        "IN ('tournaments','courts')")
                                                                || sql.equals(
                                                                        "SELECT DATABASE() AS db"))
                                                            return TournamentLocationCandidateTest
                                                                    .query(sql, seven);
                                                        if (sql.contains("flyway_schema_history"))
                                                            return (stage.get() == 6 ? six : full)
                                                                    .get("history");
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
                                                                    .query(
                                                                            sql,
                                                                            stage.get() == 6
                                                                                    ? six
                                                                                    : full);
                                                        return member.metadataQuery(sql, data);
                                                    });
                                })) {
            PortableDevelopmentGuard.migrate(env, ds, flyway);
            verify(flyway, never()).migrate();
            assertEquals(6, stage.get());
            clearInvocations(flyway);
            env.setProperty("spring.flyway.target", "7");
            PortableDevelopmentGuard.migrate(env, ds, flyway);
            verify(flyway, times(1)).migrate();
            verify(flyway).validate();
            assertEquals(7, stage.get());
            clearInvocations(flyway);
            env.setProperty("spring.flyway.target", "6");
            PortableDevelopmentGuard.migrate(env, ds, flyway);
            verify(flyway, never()).migrate();
            verify(flyway).validate();
            verifyNoInteractions(ds);
        }
    }
}
