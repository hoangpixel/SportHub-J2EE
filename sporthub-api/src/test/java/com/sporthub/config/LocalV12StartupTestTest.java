package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.*;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

class LocalV12StartupTestTest {
    MockEnvironment env() {
        return new PortableDevelopmentGuardTest()
                .env()
                .withProperty(LocalV12StartupTest.ENABLED, "true")
                .withProperty("spring.sql.init.mode", "never")
                .withProperty(
                        "spring.datasource.url",
                        "jdbc:mysql://127.0.0.1:3307/"
                                + LocalV12StartupTest.SCHEMA
                                + "?connectionTimeZone=%2B00%3A00&forceConnectionTimeZoneToSession=true")
                .withProperty("spring.datasource.username", "v12_startup");
    }

    Flyway flyway(MockEnvironment e, DataSource ds) {
        var config =
                Flyway.configure()
                        .locations("classpath:db/migration")
                        .cleanDisabled(true)
                        .baselineOnMigrate(false)
                        .createSchemas(false)
                        .outOfOrder(false)
                        .validateOnMigrate(true)
                        .placeholderReplacement(false);
        new SafeFlywayConfiguration().membershipMigrationTarget(e).customize(config);
        var actual = new ClassicConfiguration(config);
        org.springframework.test.util.ReflectionTestUtils.setField(actual, "dataSource", ds);
        var flyway = mock(Flyway.class);
        when(flyway.getConfiguration()).thenReturn(actual);
        return flyway;
    }

    TournamentResultSchemaVerifier.Target target(MockEnvironment e) {
        return new TournamentResultSchemaVerifier.Target(
                LocalV12StartupTest.SCHEMA,
                "v12_startup",
                "11111111-1111-1111-1111-111111111111",
                "8.0.46",
                3307,
                e.getProperty("spring.datasource.url"),
                "v12_startup@localhost");
    }

    @Test
    void exactTwelveInventoryIsAuthenticatedButElevenPrefixIsExplicit() {
        var all = RuntimeMigrationSelection.repositorySources();
        assertEquals(12, all.size());
        assertEquals(11, RuntimeMigrationSelection.sources().size());
        assertFalse(
                RuntimeMigrationSelection.sources()
                        .containsKey(TournamentUnrankedSchemaVerifier.SCRIPT));
        var entries =
                new ArrayList<>(
                        all.entrySet().stream()
                                .map(
                                        e ->
                                                new RuntimeMigrationSelection.Source(
                                                        e.getKey(), e.getValue()))
                                .toList());
        var missing = new ArrayList<>(entries);
        missing.removeLast();
        assertThrows(
                IllegalStateException.class,
                () -> RuntimeMigrationSelection.repositoryInventory(missing));
        var duplicate = new ArrayList<>(entries);
        duplicate.add(entries.getLast());
        assertThrows(
                IllegalStateException.class,
                () -> RuntimeMigrationSelection.repositoryInventory(duplicate));
        var unknown = new ArrayList<>(entries);
        unknown.add(new RuntimeMigrationSelection.Source("V13__unknown.sql", new byte[0]));
        assertThrows(
                IllegalStateException.class,
                () -> RuntimeMigrationSelection.repositoryInventory(unknown));
        byte[] changed = all.get(TournamentUnrankedSchemaVerifier.SCRIPT).clone();
        changed[10] ^= 1;
        entries.set(
                11,
                new RuntimeMigrationSelection.Source(
                        TournamentUnrankedSchemaVerifier.SCRIPT, changed));
        assertThrows(
                IllegalStateException.class,
                () -> RuntimeMigrationSelection.repositoryInventory(entries));
    }

    @Test
    void realCustomizerOnlySelectsTwelveWithOptInAndElevenRemainsEleven() {
        var ds = mock(DataSource.class);
        var e = env();
        var f = flyway(e, ds);
        assertEquals("12", f.getConfiguration().getTarget().getVersion());
        assertEquals(
                12,
                f.getConfiguration()
                        .getResourceProvider()
                        .getResources("V", new String[] {".sql"})
                        .size());
        RuntimeMigrationSelection.requireSelection(e, f.getConfiguration());
        var eleven = DevelopmentAutoMigrationTest.env();
        var c = FreshLineageInstallationGateTest.config(eleven, ds);
        assertEquals("11", c.getTarget().getVersion());
        assertEquals(11, c.getResourceProvider().getResources("V", new String[] {".sql"}).size());
        assertNull(c.getResourceProvider().getResource(TournamentUnrankedSchemaVerifier.SCRIPT));
        var defaults =
                FreshLineageInstallationGateTest.config(
                        new PortableDevelopmentGuardTest().env(), ds);
        assertNull(
                defaults.getResourceProvider()
                        .getResource(TournamentUnrankedSchemaVerifier.SCRIPT));
        verifyNoInteractions(ds);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "sporthub_dev_rank_v11_acceptance",
                "sporthub_dev_hoang",
                "sporthub_dev_other",
                "mysql"
            })
    void rejectsEveryOtherDatabaseBeforeDataSourceUse(String name) {
        var e = env();
        e.setProperty(
                "spring.datasource.url",
                e.getProperty("spring.datasource.url").replace(LocalV12StartupTest.SCHEMA, name));
        assertThrows(IllegalStateException.class, () -> LocalV12StartupTest.configured(e));
    }

    @Test
    void rootRemoteUnsafeOptionsConflictingModesAndRuntimeFlagsReject() {
        var root = env().withProperty("spring.datasource.username", "root");
        assertThrows(IllegalStateException.class, () -> LocalV12StartupTest.configured(root));
        var remote = env();
        remote.setProperty(
                "spring.datasource.url",
                remote.getProperty("spring.datasource.url").replace("127.0.0.1", "remote"));
        assertThrows(IllegalStateException.class, () -> LocalV12StartupTest.configured(remote));
        var prod = env();
        prod.setActiveProfiles("prod");
        assertThrows(IllegalStateException.class, () -> LocalV12StartupTest.configured(prod));
        for (String flag :
                List.of(
                        DevelopmentAutoMigration.ENABLED,
                        "sporthub.team.membership.enabled",
                        "sporthub.workflow.v2.enabled",
                        "sporthub.tournament.results.enabled",
                        "app.demo-accounts.enabled"))
            assertThrows(
                    IllegalStateException.class,
                    () -> LocalV12StartupTest.configured(env().withProperty(flag, "true")));
        assertThrows(
                IllegalStateException.class,
                () ->
                        LocalV12StartupTest.configured(
                                env().withProperty("spring.flyway.target", "11")));
        var missing = env();
        missing.setProperty(
                "spring.datasource.url",
                "jdbc:mysql://127.0.0.1:3307/" + LocalV12StartupTest.SCHEMA);
        assertThrows(IllegalStateException.class, () -> LocalV12StartupTest.configured(missing));
    }

    @Test
    void freshMigrationUsesSameFlywayElevenThenTwelveAndVerifiesBothStages() {
        run(0, false);
    }

    @Test
    void completeTwelveRestartOnlyVerifiesAndValidates() {
        run(12, false);
    }

    @Test
    void failedSecondStageStopsAndCannotRepeatWithinOwner() {
        run(0, true);
    }

    void run(int installed, boolean fail) {
        var e = env();
        var ds = mock(DataSource.class);
        var f = flyway(e, ds);
        var stages = new ArrayList<String>();
        var verified = new ArrayList<Integer>();
        var attempted = new AtomicBoolean();
        var connection = mock(java.sql.Connection.class);
        doNothing().when(f).validate();
        doAnswer(
                        i -> {
                            String stage = f.getConfiguration().getTarget().getVersion();
                            stages.add(stage);
                            var callback = f.getConfiguration().getCallbacks()[0];
                            int version = 0;
                            for (String script :
                                    RuntimeMigrationSelection.repositorySources().keySet()) {
                                var context = mock(org.flywaydb.core.api.callback.Context.class);
                                var info = mock(org.flywaydb.core.api.MigrationInfo.class);
                                when(context.getConnection()).thenReturn(connection);
                                when(context.getMigrationInfo()).thenReturn(info);
                                when(info.getScript()).thenReturn(script);
                                when(info.getVersion())
                                        .thenReturn(
                                                org.flywaydb.core.api.MigrationVersion.fromVersion(
                                                        Integer.toString(++version)));
                                callback.handle(
                                        org.flywaydb.core.api.callback.Event.BEFORE_EACH_MIGRATE,
                                        context);
                                if (fail && version == 12)
                                    throw new org.springframework.dao
                                            .DataAccessResourceFailureException(
                                            "injected migration failure",
                                            new java.sql.SQLException(
                                                    "synthetic denied", "42000", 1227));
                            }
                            var r = mock(MigrateResult.class);
                            r.migrationsExecuted = 12;
                            return r;
                        })
                .when(f)
                .migrate();
        try (var jdbc = mockConstruction(JdbcTemplate.class);
                var local = mockStatic(LocalV12StartupTest.class, CALLS_REAL_METHODS);
                var fresh = mockStatic(FreshLineageInstallationGate.class, CALLS_REAL_METHODS);
                var migration = mockStatic(LocalDevelopmentV11Upgrade.class)) {
            local.when(() -> LocalV12StartupTest.identity(eq(e), eq(ds), any()))
                    .thenReturn(target(e));
            local.when(() -> LocalV12StartupTest.privileges(any(), any())).thenAnswer(i -> null);
            local.when(() -> LocalV12StartupTest.history(any(), any())).thenReturn(installed);
            local.when(() -> LocalV12StartupTest.verify(any(), any(), any(), anyInt()))
                    .thenAnswer(
                            i -> {
                                verified.add(i.getArgument(3));
                                return null;
                            });
            fresh.when(() -> FreshLineageInstallationGate.empty(any())).thenAnswer(i -> null);
            fresh.when(() -> FreshLineageInstallationGate.identity(any(), any()))
                    .thenAnswer(i -> null);
            if (fail) {
                var failure =
                        assertThrows(
                                IllegalStateException.class,
                                () -> LocalV12StartupTest.execute(e, ds, f, attempted));
                assertTrue(failure.getMessage().contains("SQLSTATE=42000"));
                assertTrue(failure.getMessage().contains("TRIGGER_PREREQUISITE="));
            } else LocalV12StartupTest.execute(e, ds, f, attempted);
            assertEquals(installed == 12 ? List.of() : List.of("12"), stages);
            assertEquals(
                    installed == 12 ? List.of(12) : fail ? List.of(11) : List.of(11, 12), verified);
            assertEquals("12", f.getConfiguration().getTarget().getVersion());
            if (installed == 0)
                migration.verify(
                        () ->
                                LocalDevelopmentV11Upgrade.verifyMigrationConnection(
                                        connection, target(e)),
                        times(12));
            assertThrows(
                    IllegalStateException.class,
                    () -> LocalV12StartupTest.execute(e, ds, f, attempted));
            verify(f, never()).repair();
            verify(f, never()).clean();
            verify(f, never()).baseline();
            verifyNoInteractions(ds);
        }
    }

    @Test
    void partialUnknownAndTamperedHistoryFailClosed() {
        var q = mock(JdbcTemplate.class);
        var all = RuntimeMigrationSelection.repositorySources();
        try (var history = mockStatic(DevelopmentAutoMigration.class)) {
            for (int count : List.of(1, 6, 10, 11, 13)) {
                history.when(() -> DevelopmentAutoMigration.history(q))
                        .thenReturn(
                                Collections.nCopies(
                                        count,
                                        new SeasonRegistrationCandidate.Applied(
                                                1, "1", "unknown", 0, true, "SQL")));
                assertThrows(
                        IllegalStateException.class, () -> LocalV12StartupTest.history(q, all));
            }
            history.when(() -> DevelopmentAutoMigration.history(q))
                    .thenReturn(
                            Collections.nCopies(
                                    12,
                                    new SeasonRegistrationCandidate.Applied(
                                            1, "1", "unknown", 0, true, "SQL")));
            assertThrows(IllegalStateException.class, () -> LocalV12StartupTest.history(q, all));
        }
    }

    @Test
    void callbackCannotRunUnboundAndSeedersAreConditionalOff() {
        var callback = LocalV12StartupTest.callback(env());
        assertThrows(
                IllegalStateException.class,
                () ->
                        callback.handle(
                                org.flywaydb.core.api.callback.Event.BEFORE_EACH_MIGRATE,
                                mock(org.flywaydb.core.api.callback.Context.class)));
        for (var type :
                List.of(
                        com.sporthub.seeder.DatabaseSeeder.class,
                        com.sporthub.seeder.TimeSlotSeeder.class)) {
            var condition =
                    type.getAnnotation(
                            org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
                                    .class);
            assertEquals(LocalV12StartupTest.ENABLED, condition.name()[0]);
            assertEquals("false", condition.havingValue());
            assertTrue(condition.matchIfMissing());
        }
    }

    @Test
    void enabledSpringContextDoesNotInstantiateEitherDefaultSeeder() {
        try (var context =
                new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
            context.setEnvironment(env());
            context.register(
                    com.sporthub.seeder.DatabaseSeeder.class,
                    com.sporthub.seeder.TimeSlotSeeder.class);
            context.refresh();
            assertTrue(
                    context.getBeansOfType(org.springframework.boot.CommandLineRunner.class)
                            .isEmpty());
        }
    }

    @Test
    void nonemptyFreshTargetStopsBeforeAnyMigrate() {
        var e = env();
        var ds = mock(DataSource.class);
        var f = flyway(e, ds);
        try (var jdbc = mockConstruction(JdbcTemplate.class);
                var local = mockStatic(LocalV12StartupTest.class, CALLS_REAL_METHODS);
                var fresh = mockStatic(FreshLineageInstallationGate.class, CALLS_REAL_METHODS)) {
            local.when(() -> LocalV12StartupTest.identity(eq(e), eq(ds), any()))
                    .thenReturn(target(e));
            local.when(() -> LocalV12StartupTest.privileges(any(), any())).thenAnswer(i -> null);
            local.when(() -> LocalV12StartupTest.history(any(), any())).thenReturn(0);
            fresh.when(() -> FreshLineageInstallationGate.empty(any()))
                    .thenThrow(
                            new IllegalStateException(
                                    "FRESH_V1_V11:FRESH_SCHEMA_NOT_EMPTY_TABLES"));
            var failure =
                    assertThrows(
                            IllegalStateException.class,
                            () -> LocalV12StartupTest.execute(e, ds, f, new AtomicBoolean()));
            assertTrue(failure.getMessage().contains("FRESH_SCHEMA_NOT_EMPTY_TABLES"));
            verify(f, never()).migrate();
            verifyNoInteractions(ds);
        }
    }
}
