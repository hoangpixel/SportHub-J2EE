package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;
import java.util.function.Function;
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

class LocalDevelopmentV11UpgradeTest {
    static final String P = LocalDevelopmentV11Upgrade.P;

    static MockEnvironment approved() {
        return new PortableDevelopmentGuardTest()
                .env()
                .withProperty(
                        "spring.datasource.url",
                        "jdbc:mysql://localhost:3306/"
                                + LocalDevelopmentV11Upgrade.SCHEMA
                                + "?connectionTimeZone=UTC")
                .withProperty(P + "operation", LocalDevelopmentV11Upgrade.OPERATION)
                .withProperty(RuntimeMigrationSelection.LINEAGE, "11")
                .withProperty(P + "consent", LocalDevelopmentV11Upgrade.CONSENT)
                .withProperty(P + "local-upgrade-approved", "true")
                .withProperty(P + "approved-schema", LocalDevelopmentV11Upgrade.SCHEMA)
                .withProperty(P + "approved-server-port", "3306")
                .withProperty(P + "approved-server-uuid", TournamentResultSchemaVerifierTest.UUID)
                .withProperty(P + "approved-mysql-version", "8.0.46")
                .withProperty(P + "migrator-definer", "root@localhost")
                .withProperty("spring.sql.init.mode", "never");
    }

    static List<SeasonRegistrationCandidate.Applied> facts(int count) {
        var result = new ArrayList<SeasonRegistrationCandidate.Applied>();
        int i = 0;
        for (var e : RuntimeMigrationSelection.sources().entrySet()) {
            if (i == count) break;
            result.add(
                    new SeasonRegistrationCandidate.Applied(
                            ++i,
                            "" + i,
                            e.getKey(),
                            MembershipMigrationManifest.checksum(
                                    e.getKey(), new String(e.getValue(), StandardCharsets.UTF_8)),
                            true,
                            "SQL"));
        }
        return result;
    }

    static List<Map<String, Object>> history(int count) {
        return facts(count).stream()
                .map(
                        r ->
                                TournamentResultSchemaVerifierTest.row(
                                        "installed_rank",
                                        r.rank(),
                                        "version",
                                        r.version(),
                                        "script",
                                        r.script(),
                                        "checksum",
                                        r.checksum(),
                                        "success",
                                        1,
                                        "type",
                                        "SQL"))
                .toList();
    }

    static List<Map<String, Object>> identity() {
        var rows = FreshLineageInstallationGateTest.identity();
        var row = new HashMap<>(rows.getFirst());
        row.put("db", LocalDevelopmentV11Upgrade.SCHEMA);
        return List.of(row);
    }

    @Test
    void explicitLocalSelectionHasElevenWithOnlyTrustedConnectionCallback() {
        var e = approved();
        var ds = mock(DataSource.class);
        var c = FreshLineageInstallationGateTest.config(e, ds);
        assertEquals("11", c.getTarget().getVersion());
        assertEquals(11, c.getResourceProvider().getResources("V", new String[] {".sql"}).size());
        assertEquals(1, c.getCallbacks().length);
        RuntimeMigrationSelection.requireSelection(e, c);
        assertFalse(RuntimeMigrationSelection.acceptedTen(e));
        c.callbacks(mock(Callback.class));
        assertThrows(
                IllegalStateException.class,
                () -> RuntimeMigrationSelection.requireSelection(e, c));
        verifyNoInteractions(ds);
    }

    @Test
    void oneTimeOsEnvironmentSetupResolvesWithoutPerRunHashArguments() {
        var original = approved();
        var source =
                (org.springframework.core.env.EnumerablePropertySource<?>)
                        original.getPropertySources().get("mockProperties");
        var values = new HashMap<String, Object>();
        for (String key : source.getPropertyNames())
            values.put(
                    key.toUpperCase(Locale.ROOT).replace('.', '_').replace('-', '_'),
                    source.getProperty(key));
        var env = new MockEnvironment();
        env.setActiveProfiles("dev");
        env.getPropertySources()
                .addFirst(
                        new org.springframework.core.env.SystemEnvironmentPropertySource(
                                "systemEnvironment", values));
        var config = FreshLineageInstallationGateTest.config(env, mock(DataSource.class));
        assertEquals("11", config.getTarget().getVersion());
        assertFalse(env.containsProperty(P + "approved-v11-sha256"));
        assertEquals(
                11, config.getResourceProvider().getResources("V", new String[] {".sql"}).size());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "sporthub_dev_hoang",
                "sporthub_dev_other",
                "sporthub_demo_acceptance_2026",
                "sporthub"
            })
    void everyOtherSchemaRejectsBeforeDatasource(String schema) {
        var e =
                approved()
                        .withProperty(
                                "spring.datasource.url", "jdbc:mysql://localhost:3306/" + schema)
                        .withProperty(P + "approved-schema", schema);
        var ds = mock(DataSource.class);
        assertThrows(
                IllegalStateException.class, () -> FreshLineageInstallationGateTest.config(e, ds));
        verifyNoInteractions(ds);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "consent",
                "local-upgrade-approved",
                "approved-schema",
                "approved-server-uuid",
                "approved-server-port",
                "approved-mysql-version",
                "migrator-definer",
                "lineage"
            })
    void malformedOrMissingSetupRejects(String key) {
        assertThrows(
                RuntimeException.class,
                () ->
                        LocalDevelopmentV11Upgrade.approval(
                                approved().withProperty(P + key, "invalid")));
    }

    @Test
    void runtimeAndDemoActivationAndWrongTargetRemainBlocked() {
        for (String flag :
                List.of(
                        "sporthub.workflow.v2.enabled",
                        "sporthub.tournament.start.rollout-approved",
                        "sporthub.tournament.results.enabled",
                        "app.demo-accounts.enabled"))
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            LocalDevelopmentV11Upgrade.approval(
                                    approved().withProperty(flag, "true")));
        assertThrows(
                IllegalStateException.class,
                () ->
                        LocalDevelopmentV11Upgrade.approval(
                                approved().withProperty("spring.flyway.target", "7")));
        var prod = approved();
        prod.setActiveProfiles("prod");
        assertThrows(IllegalStateException.class, () -> LocalDevelopmentV11Upgrade.approval(prod));
    }

    @Test
    void onlyExactSixOrElevenAndStrictChecksumsAreAccepted() {
        var sources = RuntimeMigrationSelection.sources();
        assertEquals(6, LocalDevelopmentV11Upgrade.lineage(sources, facts(6)));
        assertEquals(11, LocalDevelopmentV11Upgrade.lineage(sources, facts(11)));
        for (int n : List.of(0, 4, 5, 7, 8, 9, 10))
            assertThrows(
                    IllegalStateException.class,
                    () -> LocalDevelopmentV11Upgrade.lineage(sources, facts(n)));
        var failed = facts(6);
        var f = failed.getLast();
        failed.set(
                5,
                new SeasonRegistrationCandidate.Applied(
                        6, "6", f.script(), f.checksum(), false, "SQL"));
        assertThrows(
                IllegalStateException.class,
                () -> LocalDevelopmentV11Upgrade.lineage(sources, failed));
        var drift = facts(6);
        drift.set(5, new SeasonRegistrationCandidate.Applied(6, "6", f.script(), 0, true, "SQL"));
        assertThrows(
                IllegalStateException.class,
                () -> LocalDevelopmentV11Upgrade.lineage(sources, drift));
        var raw = new LinkedHashMap<>(sources);
        raw.put(TournamentResultSchemaVerifier.SCRIPT, new byte[0]);
        assertThrows(
                IllegalStateException.class,
                () -> LocalDevelopmentV11Upgrade.lineage(raw, facts(6)));
    }

    @Test
    void callbackVerifiesActualExecutionConnectionAndRejectsWrongUtcOrIdentity() throws Exception {
        var e = approved();
        var callback = LocalDevelopmentV11Upgrade.callback(e);
        var context = mock(Context.class);
        var info = mock(MigrationInfo.class);
        when(context.getMigrationInfo()).thenReturn(info);
        when(info.getVersion()).thenReturn(MigrationVersion.fromVersion("7"));
        var connection = mock(Connection.class);
        var metadata = mock(DatabaseMetaData.class);
        var statement = mock(java.sql.Statement.class);
        var rows = mock(ResultSet.class);
        when(context.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metadata);
        when(metadata.getURL()).thenReturn(e.getProperty("spring.datasource.url"));
        when(connection.getCatalog()).thenReturn(LocalDevelopmentV11Upgrade.SCHEMA);
        when(connection.createStatement()).thenReturn(statement);
        when(statement.executeQuery(TournamentResultSchemaVerifier.IDENTITY)).thenReturn(rows);
        var facts = new HashMap<>(identity().getFirst());
        when(rows.getObject(anyString())).thenAnswer(i -> facts.get(i.getArgument(0)));
        when(rows.next()).thenReturn(true, false);
        assertTrue(callback.supports(Event.BEFORE_EACH_MIGRATE, context));
        assertFalse(callback.supports(Event.AFTER_MIGRATE, context));
        callback.handle(Event.BEFORE_EACH_MIGRATE, context);
        verify(statement).executeQuery(TournamentResultSchemaVerifier.IDENTITY);

        var database = mock(org.flywaydb.core.internal.database.base.Database.class);
        var wrapper = mock(org.flywaydb.core.internal.database.base.Connection.class);
        when(database.getMigrationConnection()).thenReturn(wrapper);
        when(wrapper.getJdbcConnection()).thenReturn(connection);
        var executor =
                new org.flywaydb.core.internal.callback.DefaultCallbackExecutor(
                        FreshLineageInstallationGateTest.config(e, mock(DataSource.class)),
                        database,
                        mock(org.flywaydb.core.internal.database.base.Schema.class),
                        List.of(callback));
        executor.setMigrationInfo(info);
        when(rows.next()).thenReturn(true, false);
        executor.onEachMigrateOrUndoEvent(Event.BEFORE_EACH_MIGRATE);
        verify(database).getMigrationConnection();
        verify(database, never()).getMainConnection();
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
        when(info.getVersion()).thenReturn(MigrationVersion.fromVersion("6"));
        assertThrows(
                IllegalStateException.class,
                () -> callback.handle(Event.BEFORE_EACH_MIGRATE, context));
        verify(connection, never()).commit();
        verify(connection, never()).rollback();
    }

    void orchestration(String mode) throws Exception {
        var e = approved();
        var ds = mock(DataSource.class);
        var f = mock(Flyway.class);
        var c = FreshLineageInstallationGateTest.config(e, ds);
        when(f.getConfiguration()).thenReturn(c);
        var infos = mock(MigrationInfoService.class);
        when(f.info()).thenReturn(infos);
        var pending = FreshLineageInstallationGateTest.pending();
        for (int i = 0; i < 6; i++) when(pending[i].getState()).thenReturn(MigrationState.SUCCESS);
        when(infos.all()).thenReturn(pending);
        when(infos.applied()).thenReturn(Arrays.copyOf(pending, 6));
        var result = new MigrateResult("9.22.3", LocalDevelopmentV11Upgrade.SCHEMA, null);
        result.migrationsExecuted = 5;
        when(f.migrate()).thenReturn(result);
        int initial = mode.equals("V11") ? 11 : mode.equals("PARTIAL") ? 8 : 6;
        var steps = new ArrayList<String>();
        try (var connection =
                        mockStatic(
                                PortableDevelopmentGuard.class,
                                i ->
                                        i.getMethod().getName().equals("connection")
                                                ? null
                                                : i.callRealMethod());
                var query =
                        mockConstruction(
                                JdbcTemplate.class,
                                (q, context) -> {
                                    FreshLineageInstallationGateTest.metadata(q);
                                    when(q.queryForList(TournamentResultSchemaVerifier.IDENTITY))
                                            .thenReturn(identity());
                                    doReturn(history(initial))
                                            .when(q)
                                            .queryForList(contains("FROM flyway_schema_history"));
                                });
                var upgrade =
                        mockStatic(
                                LocalDevelopmentV11Upgrade.class,
                                i ->
                                        Set.of("verifySix", "verifyInstalled")
                                                        .contains(i.getMethod().getName())
                                                ? null
                                                : i.callRealMethod())) {
            upgrade.when(() -> LocalDevelopmentV11Upgrade.verifySix(eq(e), any(), anyMap()))
                    .thenAnswer(
                            i -> {
                                steps.add("six");
                                if (mode.equals("DRIFT"))
                                    throw new IllegalStateException("bad schema");
                                return null;
                            });
            upgrade.when(() -> LocalDevelopmentV11Upgrade.verifyInstalled(e, ds))
                    .thenAnswer(
                            i -> {
                                steps.add("eleven");
                                if (mode.equals("POSTFLIGHT"))
                                    throw new IllegalStateException("bad schema");
                                return null;
                            });
            doAnswer(
                            i -> {
                                steps.add("migrate");
                                if (mode.equals("FAIL"))
                                    throw new IllegalStateException(
                                            "synthetic-private-provider-message");
                                return result;
                            })
                    .when(f)
                    .migrate();
            doAnswer(
                            i -> {
                                steps.add("validate");
                                return null;
                            })
                    .when(f)
                    .validate();
            var strategy =
                    new SafeFlywayConfiguration()
                            .safeMigrationStrategy(mock(FreshE2eGuard.class), ds, e);
            if (Set.of("FAIL", "PARTIAL", "DRIFT", "POSTFLIGHT").contains(mode)) {
                var error = assertThrows(IllegalStateException.class, () -> strategy.migrate(f));
                assertNull(error.getCause());
                assertFalse(error.getMessage().contains("synthetic-private-provider-message"));
            } else assertDoesNotThrow(() -> strategy.migrate(f));
            if (mode.equals("UPGRADE"))
                assertEquals(List.of("six", "six", "migrate", "eleven", "validate"), steps);
            if (mode.equals("V11")) {
                assertEquals(List.of("eleven", "validate"), steps);
                verify(f, never()).migrate();
            }
            if (Set.of("DRIFT", "PARTIAL").contains(mode)) verify(f, never()).migrate();
            if (Set.of("FAIL", "POSTFLIGHT").contains(mode)) verify(f, times(1)).migrate();
            assertThrows(IllegalStateException.class, () -> strategy.migrate(f));
            verify(f, atMostOnce()).migrate();
            verifyNoInteractions(ds);
        }
    }

    @Test
    void verifiedV6MigratesExactlyFiveThenContinues() throws Exception {
        orchestration("UPGRADE");
    }

    @Test
    void completeV11IsValidationOnly() throws Exception {
        orchestration("V11");
    }

    @Test
    void partialInstallationNeverRetries() throws Exception {
        orchestration("PARTIAL");
    }

    @Test
    void schemaDriftPreventsDdl() throws Exception {
        orchestration("DRIFT");
    }

    @Test
    void ambiguousMigrationFailureNeverRetriesOrReturnsSuccess() throws Exception {
        orchestration("FAIL");
    }

    @Test
    void postflightFailureStopsStartup() throws Exception {
        orchestration("POSTFLIGHT");
    }

    @Test
    void membershipAndDefaultCourtReuseFullInstalledVerificationOnly() {
        var e =
                approved()
                        .withProperty("sporthub.team.membership.rollout-approved", "true")
                        .withProperty(
                                "sporthub.team.membership.approved-migration-sha256",
                                MembershipMigrationManifest.SHA256);
        var ds = mock(DataSource.class);
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.getDataSource()).thenReturn(ds);
        try (var full =
                mockStatic(
                        LocalDevelopmentV11Upgrade.class,
                        i ->
                                Set.of("verifySix", "verifyInstalled")
                                                .contains(i.getMethod().getName())
                                        ? null
                                        : i.callRealMethod())) {
            full.when(() -> LocalDevelopmentV11Upgrade.verifyInstalled(e, ds))
                    .thenAnswer(i -> null);
            TeamMembershipRuntimePrerequisites.verifyDatabase(e, ds);
            assertEquals(7, new TournamentSchemaVerifier(jdbc, e).version());
            full.verify(() -> LocalDevelopmentV11Upgrade.verifyInstalled(e, ds), times(2));
            verifyNoInteractions(ds);
        }
    }
}
