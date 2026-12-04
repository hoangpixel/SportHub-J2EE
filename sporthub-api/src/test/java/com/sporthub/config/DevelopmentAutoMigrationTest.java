package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.*;
import org.flywaydb.core.api.callback.*;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

class DevelopmentAutoMigrationTest {
    static final String SCHEMA = "sporthub_dev_my_test";
    static final String URL =
            "jdbc:mysql://localhost:3306/"
                    + SCHEMA
                    + "?connectionTimeZone=%2B00%3A00&forceConnectionTimeZoneToSession=true";

    static MockEnvironment env() {
        return new PortableDevelopmentGuardTest()
                .env()
                .withProperty("spring.datasource.url", URL)
                .withProperty("DB_AUTO_MIGRATE_V11", "true")
                .withProperty("spring.sql.init.mode", "never");
    }

    static List<Map<String, Object>> identity() {
        var row = new HashMap<>(FreshLineageInstallationGateTest.identity().getFirst());
        row.put("db", SCHEMA);
        return List.of(row);
    }

    @Test
    void oneSwitchSelectsElevenWithoutApprovalTupleAndDefaultRemainsSeven() {
        var e = env();
        var ds = mock(DataSource.class);
        var c = FreshLineageInstallationGateTest.config(e, ds);
        assertEquals("11", c.getTarget().getVersion());
        assertEquals(11, c.getResourceProvider().getResources("V", new String[] {".sql"}).size());
        assertFalse(e.containsProperty("sporthub.workflow.migrations.approved-server-uuid"));
        assertEquals(1, c.getCallbacks().length);
        RuntimeMigrationSelection.requireSelection(e, c);
        c.callbacks(mock(Callback.class));
        assertThrows(
                IllegalStateException.class,
                () -> RuntimeMigrationSelection.requireSelection(e, c));
        assertEquals(
                7,
                new RuntimeMigrationSelectionTest()
                        .names(
                                FreshLineageInstallationGateTest.config(
                                        new PortableDevelopmentGuardTest().env(), ds))
                        .size());
        verifyNoInteractions(ds);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "sporthub_dev_one",
                "sporthub_dev_other_test",
                "sporthub_dev_rank_v11_acceptance"
            })
    void multipleExplicitSandboxNamesAreAllowed(String schema) {
        assertEquals(
                schema,
                DevelopmentAutoMigration.configured(
                                env().withProperty(
                                                "spring.datasource.url",
                                                URL.replace(SCHEMA, schema)))
                        .schema());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "sporthub_dev_hoang",
                "sporthub_demo_acceptance_2026",
                "sporthub",
                "production",
                "sporthub_manual_test"
            })
    void ownerOrProductionSchemasReject(String schema) {
        assertThrows(
                IllegalStateException.class,
                () ->
                        DevelopmentAutoMigration.configured(
                                env().withProperty(
                                                "spring.datasource.url",
                                                URL.replace(SCHEMA, schema))));
    }

    @Test
    void prodRemoteUnknownOptionsAndLegacyModesReject() {
        var e = env();
        e.setActiveProfiles("prod");
        assertThrows(IllegalStateException.class, () -> DevelopmentAutoMigration.configured(e));
        assertThrows(
                IllegalStateException.class,
                () ->
                        DevelopmentAutoMigration.configured(
                                env().withProperty(
                                                "spring.datasource.url",
                                                URL.replace("localhost", "remote"))));
        assertThrows(
                IllegalStateException.class,
                () ->
                        DevelopmentAutoMigration.configured(
                                env().withProperty(
                                                "sporthub.workflow.migrations.operation",
                                                "UPGRADE_LOCAL_V6_V11")));
        assertThrows(
                IllegalStateException.class,
                () ->
                        DevelopmentAutoMigration.configured(
                                env().withProperty(
                                                "spring.datasource.url",
                                                URL + "&allowMultiQueries=true")));
        for (String flag :
                List.of(
                        "sporthub.development-demo.enabled",
                        "sporthub.workflow.v2.enabled",
                        "sporthub.tournament.results.enabled"))
            assertThrows(
                    IllegalStateException.class,
                    () -> DevelopmentAutoMigration.configured(env().withProperty(flag, "true")));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void demoSwitchDoesNotAuthorizeWorkflowOrChangeElevenSourceSelection(boolean enabled) {
        var e =
                env().withProperty("app.demo-accounts.enabled", Boolean.toString(enabled))
                        .withProperty("DEMO_ACCOUNTS_ENABLED", Boolean.toString(enabled));
        assertEquals(SCHEMA, DevelopmentAutoMigration.configured(e).schema());
        assertTrue(PortableDevelopmentGuard.demoAccountsOnly(e));
        var ds = mock(DataSource.class);
        var config = FreshLineageInstallationGateTest.config(e, ds);
        assertEquals(
                11, config.getResourceProvider().getResources("V", new String[] {".sql"}).size());
        verifyNoInteractions(ds);
    }

    @Test
    void accountsOnlyReadinessCallsCompleteInstalledVerifierAndPropagatesFailure() {
        var e = env().withProperty("app.demo-accounts.enabled", "true");
        var ds = mock(DataSource.class);
        try (var auto =
                mockStatic(
                        DevelopmentAutoMigration.class,
                        i ->
                                i.getMethod().getName().equals("verifyInstalled")
                                        ? null
                                        : i.callRealMethod())) {
            auto.when(() -> DevelopmentAutoMigration.verifyInstalled(e, ds)).thenAnswer(i -> null);
            auto.clearInvocations();
            assertDoesNotThrow(() -> PortableDevelopmentGuard.verifyV11DemoAccounts(e, ds));
            auto.verify(() -> DevelopmentAutoMigration.verifyInstalled(e, ds));
            auto.when(() -> DevelopmentAutoMigration.verifyInstalled(e, ds))
                    .thenThrow(new IllegalStateException("V11 schema rejected"));
            assertThrows(
                    IllegalStateException.class,
                    () -> PortableDevelopmentGuard.verifyV11DemoAccounts(e, ds));
        }
        assertThrows(
                IllegalStateException.class,
                () ->
                        PortableDevelopmentGuard.verifyV11DemoAccounts(
                                new PortableDevelopmentGuardTest().env(), ds));
        verifyNoInteractions(ds);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",
                "connectionTimeZone=+00:00&forceConnectionTimeZoneToSession=true",
                "connectionTimeZone=%252B00%3A00&forceConnectionTimeZoneToSession=true",
                "connectionTimeZone=%2B01%3A00&forceConnectionTimeZoneToSession=true",
                "connectionTimeZone=%2B00%3A00",
                "connectionTimeZone=%2B00%3A00&forceConnectionTimeZoneToSession=false",
                "connectionTimeZone=%2B00%3A00&forceConnectionTimeZoneToSession=true&connectionTimeZone=UTC",
                "connectionTimeZone=%2B00%3A00&forceConnectionTimeZoneToSession=true&serverTimezone=UTC"
            })
    void unsafeOrAmbiguousTimezoneCombinationsReject(String query) {
        assertThrows(
                IllegalStateException.class,
                () ->
                        DevelopmentAutoMigration.configured(
                                env().withProperty(
                                                "spring.datasource.url",
                                                URL.substring(0, URL.indexOf('?') + 1) + query)));
    }

    @Test
    void realConnector830ParsesOffsetAndForceWithoutConnecting() throws Exception {
        assertEquals(
                "8.3.0", Class.forName("com.mysql.cj.Constants").getField("CJ_VERSION").get(null));
        var type = Class.forName("com.mysql.cj.conf.ConnectionUrl");
        Object url =
                type.getMethod("getConnectionUrlInstance", String.class, Properties.class)
                        .invoke(null, URL, new Properties());
        var properties =
                (Properties) type.getMethod("getConnectionArgumentsAsProperties").invoke(url);
        assertEquals("+00:00", properties.getProperty("connectionTimeZone"));
        assertEquals("true", properties.getProperty("forceConnectionTimeZoneToSession"));
        assertEquals(URL, PortableDevelopmentGuard.configured(env()).url());
    }

    @Test
    void corruptUnknownPartialOrReorderedHistoryFails() {
        var sources = RuntimeMigrationSelection.sources();
        for (int n : List.of(1, 4, 5, 7, 8, 9))
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            DevelopmentAutoMigration.lineage(
                                    sources, LocalDevelopmentV11UpgradeTest.facts(n)));
        var rows = LocalDevelopmentV11UpgradeTest.facts(6);
        var f = rows.getLast();
        rows.set(5, new SeasonRegistrationCandidate.Applied(6, "6", f.script(), 0, true, "SQL"));
        assertThrows(
                IllegalStateException.class, () -> DevelopmentAutoMigration.lineage(sources, rows));
        var failed = LocalDevelopmentV11UpgradeTest.facts(10);
        var x = failed.getLast();
        failed.set(
                9,
                new SeasonRegistrationCandidate.Applied(
                        10, "10", x.script(), x.checksum(), false, "SQL"));
        assertThrows(
                IllegalStateException.class,
                () -> DevelopmentAutoMigration.lineage(sources, failed));
        var reordered = LocalDevelopmentV11UpgradeTest.facts(6);
        Collections.swap(reordered, 0, 1);
        assertThrows(
                IllegalStateException.class,
                () -> DevelopmentAutoMigration.lineage(sources, reordered));
    }

    void orchestration(int initial, String mode) throws Exception {
        var e = env();
        var ds = mock(DataSource.class);
        var f = mock(Flyway.class);
        var config = FreshLineageInstallationGateTest.config(e, ds);
        when(f.getConfiguration()).thenReturn(config);
        var info = mock(MigrationInfoService.class);
        when(f.info()).thenReturn(info);
        var all = FreshLineageInstallationGateTest.pending();
        for (int i = 0; i < initial; i++)
            when(all[i].getState()).thenReturn(MigrationState.SUCCESS);
        when(info.all()).thenReturn(all);
        when(info.applied()).thenReturn(Arrays.copyOf(all, initial));
        var migrated = new AtomicBoolean();
        var result = new MigrateResult("9.22.3", SCHEMA, null);
        result.migrationsExecuted = 11 - initial;
        var steps = new ArrayList<Integer>();
        try (var portable =
                        mockStatic(
                                PortableDevelopmentGuard.class,
                                i ->
                                        i.getMethod().getName().equals("connection")
                                                ? null
                                                : i.callRealMethod());
                var queries =
                        mockConstruction(
                                JdbcTemplate.class,
                                (q, c) -> {
                                    FreshLineageInstallationGateTest.metadata(q);
                                    doReturn(identity())
                                            .when(q)
                                            .queryForList(TournamentResultSchemaVerifier.IDENTITY);
                                    doAnswer(i -> migrated.get() ? 1 : initial == 0 ? 0 : 1)
                                            .when(q)
                                            .queryForObject(
                                                    contains("TABLE_NAME='flyway_schema_history'"),
                                                    eq(Integer.class));
                                    doAnswer(
                                                    i ->
                                                            LocalDevelopmentV11UpgradeTest.history(
                                                                    migrated.get() ? 11 : initial))
                                            .when(q)
                                            .queryForList(contains("FROM flyway_schema_history"));
                                });
                var installed =
                        mockStatic(
                                DevelopmentAutoMigration.class,
                                i ->
                                        i.getMethod().getName().equals("installed")
                                                ? null
                                                : i.callRealMethod())) {
            installed
                    .when(
                            () ->
                                    DevelopmentAutoMigration.installed(
                                            eq(e), any(), anyMap(), any(), anyInt()))
                    .thenAnswer(
                            i -> {
                                steps.add(i.getArgument(4));
                                if (mode.equals("DRIFT"))
                                    throw new IllegalStateException("schema drift");
                                return null;
                            });
            doAnswer(
                            i -> {
                                if (mode.equals("FAIL"))
                                    throw new IllegalStateException(
                                            "synthetic-private-provider-detail");
                                migrated.set(true);
                                return result;
                            })
                    .when(f)
                    .migrate();
            var strategy =
                    new SafeFlywayConfiguration()
                            .safeMigrationStrategy(mock(FreshE2eGuard.class), ds, e);
            if (mode.equals("OK")) assertDoesNotThrow(() -> strategy.migrate(f));
            else {
                var error = assertThrows(IllegalStateException.class, () -> strategy.migrate(f));
                assertNull(error.getCause());
                assertFalse(error.getMessage().contains("private-provider"));
            }
            if (initial == 11) {
                verify(f, never()).migrate();
                verify(f).validate();
                assertEquals(List.of(11), steps);
            } else if (mode.equals("OK")) {
                verify(f, times(1)).migrate();
                verify(f).validate();
                assertEquals(List.of(initial, initial, 11), steps);
                assertEquals(11 - initial, result.migrationsExecuted);
            } else if (mode.equals("DRIFT")) verify(f, never()).migrate();
            else verify(f, times(1)).migrate();
            assertThrows(IllegalStateException.class, () -> strategy.migrate(f));
            verify(f, atMostOnce()).migrate();
            verifyNoInteractions(ds);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 6, 10, 11})
    void freshUpgradeAndRestartFollowExactPlan(int version) throws Exception {
        orchestration(version, "OK");
    }

    @Test
    void failureNeverRetries() throws Exception {
        orchestration(6, "FAIL");
    }

    @Test
    void schemaDriftPreventsDdl() throws Exception {
        orchestration(6, "DRIFT");
    }

    @Test
    void unboundMigrationCallbackCannotExecute() {
        var callback = DevelopmentAutoMigration.callback(env());
        var context = mock(Context.class);
        assertThrows(
                IllegalStateException.class,
                () -> callback.handle(Event.BEFORE_EACH_MIGRATE, context));
        verify(context, never()).getConnection();
    }

    @Test
    void boundV11CallbackChecksRealContextConnectionAndRejectsSystemTimezone() throws Exception {
        var callback = DevelopmentAutoMigration.callback(env());
        var target =
                new TournamentResultSchemaVerifier.Target(
                        SCHEMA,
                        "root",
                        TournamentResultSchemaVerifierTest.UUID,
                        "8.0.46",
                        3306,
                        URL,
                        "root@localhost");
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
                callback, "bind", target, 10, RuntimeMigrationSelection.sources());
        var context = mock(Context.class);
        var info = mock(MigrationInfo.class);
        when(context.getMigrationInfo()).thenReturn(info);
        when(info.getVersion()).thenReturn(MigrationVersion.fromVersion("11"));
        when(info.getScript()).thenReturn(TournamentResultSchemaVerifier.SCRIPT);
        var connection = mock(java.sql.Connection.class);
        var metadata = mock(java.sql.DatabaseMetaData.class);
        var statement = mock(java.sql.Statement.class);
        var rows = mock(java.sql.ResultSet.class);
        when(context.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metadata);
        when(metadata.getURL()).thenReturn(URL);
        when(connection.getCatalog()).thenReturn(SCHEMA);
        when(connection.createStatement()).thenReturn(statement);
        when(statement.executeQuery(TournamentResultSchemaVerifier.IDENTITY)).thenReturn(rows);
        var facts = new HashMap<>(identity().getFirst());
        when(rows.getObject(anyString())).thenAnswer(i -> facts.get(i.getArgument(0)));
        when(rows.next()).thenReturn(true, false);
        callback.handle(Event.BEFORE_EACH_MIGRATE, context);
        verify(statement).executeQuery(TournamentResultSchemaVerifier.IDENTITY);
        facts.put("tz", "SYSTEM");
        when(rows.next()).thenReturn(true, false);
        assertThrows(
                IllegalStateException.class,
                () -> callback.handle(Event.BEFORE_EACH_MIGRATE, context));
        facts.put("tz", "+00:00");
        facts.put("uuid", "wrong");
        when(rows.next()).thenReturn(true, false);
        assertThrows(
                IllegalStateException.class,
                () -> callback.handle(Event.BEFORE_EACH_MIGRATE, context));
        when(info.getScript()).thenReturn("V11__unknown.sql");
        assertThrows(
                IllegalStateException.class,
                () -> callback.handle(Event.BEFORE_EACH_MIGRATE, context));
        verify(connection, never()).commit();
        verify(connection, never()).rollback();
    }
}
