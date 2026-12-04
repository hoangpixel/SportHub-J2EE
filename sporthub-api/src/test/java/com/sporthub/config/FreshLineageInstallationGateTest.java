package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.*;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.flywaydb.core.api.output.MigrateResult;
import org.flywaydb.core.internal.command.DbMigrate.FlywayMigrateException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

class FreshLineageInstallationGateTest {
    static final String P = FreshLineageInstallationGate.PREFIX;

    static MockEnvironment approved() throws Exception {
        var e =
                new PortableDevelopmentGuardTest()
                        .env()
                        .withProperty(
                                FreshLineageInstallationGate.OPERATION,
                                FreshLineageInstallationGate.INSTALL)
                        .withProperty(RuntimeMigrationSelection.LINEAGE, "11")
                        .withProperty("spring.flyway.target", "11")
                        .withProperty(P + "consent", FreshLineageInstallationGate.CONSENT)
                        .withProperty(P + "fresh-install-approved", "true")
                        .withProperty(P + "approved-schema", "sporthub_dev_alice")
                        .withProperty(P + "approved-server-port", "3306")
                        .withProperty(
                                P + "approved-server-uuid", TournamentResultSchemaVerifierTest.UUID)
                        .withProperty(P + "approved-mysql-version", "8.0.46")
                        .withProperty(P + "migrator-definer", "root@localhost")
                        .withProperty("spring.sql.init.mode", "never")
                        .withProperty("spring.main.web-application-type", "none");
        for (var entry : RuntimeMigrationSelection.sources().entrySet())
            e.setProperty(
                    P
                            + "approved-v"
                            + entry.getKey().substring(1, entry.getKey().indexOf("__"))
                            + "-sha256",
                    MembershipMigrationManifest.sha(entry.getValue()));
        return e;
    }

    static FluentConfiguration config(MockEnvironment e, DataSource ds) {
        return new RuntimeMigrationSelectionTest().config(e, ds);
    }

    static List<Map<String, Object>> identity() {
        return List.of(
                TournamentResultSchemaVerifierTest.row(
                        "db",
                        "sporthub_dev_alice",
                        "uuid",
                        TournamentResultSchemaVerifierTest.UUID,
                        "version",
                        "8.0.46",
                        "port",
                        3306,
                        "principal",
                        "root@localhost",
                        "roles",
                        "NONE",
                        "mandatory",
                        "",
                        "partial",
                        0,
                        "fk",
                        1,
                        "uk",
                        1,
                        "mode",
                        "STRICT_TRANS_TABLES,NO_ENGINE_SUBSTITUTION",
                        "tz",
                        "+00:00"));
    }

    static MigrationInfo[] pending() {
        var sources = RuntimeMigrationSelection.sources();
        var rows = new ArrayList<MigrationInfo>();
        int i = 0;
        for (var e : sources.entrySet()) {
            var row = mock(MigrationInfo.class);
            when(row.getVersion()).thenReturn(MigrationVersion.fromVersion("" + (++i)));
            when(row.getScript()).thenReturn(e.getKey());
            when(row.getState()).thenReturn(MigrationState.PENDING);
            when(row.getChecksum())
                    .thenReturn(
                            MembershipMigrationManifest.checksum(
                                    e.getKey(), new String(e.getValue(), StandardCharsets.UTF_8)));
            rows.add(row);
        }
        return rows.toArray(MigrationInfo[]::new);
    }

    static void metadata(JdbcTemplate q) {
        when(q.queryForList(anyString()))
                .thenAnswer(
                        i -> {
                            String sql = i.getArgument(0);
                            if (sql.equals(TournamentResultSchemaVerifier.IDENTITY))
                                return identity();
                            if (sql.contains("information_schema.SCHEMATA"))
                                return List.of(
                                        Map.of(
                                                "charset",
                                                "utf8mb4",
                                                "collation",
                                                "utf8mb4_0900_ai_ci"));
                            throw new AssertionError("Unexpected metadata query");
                        });
        when(q.queryForObject(contains("SELECT COUNT(*)"), eq(Integer.class))).thenReturn(0);
        when(q.query(
                        eq("SHOW GRANTS FOR CURRENT_USER()"),
                        org.mockito.ArgumentMatchers
                                .<org.springframework.jdbc.core.RowMapper<String>>any()))
                .thenReturn(List.of("GRANT ALL PRIVILEGES ON *.* TO 'root'@'localhost'"));
    }

    @Test
    void approvedSelectionIsElevenDefaultAndTenRemainUnchanged() throws Exception {
        var ds = mock(DataSource.class);
        var e = approved();
        var c = config(e, ds);
        assertEquals("11", c.getTarget().getVersion());
        assertEquals(11, c.getResourceProvider().getResources("V", new String[] {".sql"}).size());
        assertEquals(0, c.getIgnoreMigrationPatterns().length);
        FreshLineageInstallationGate.configuration(e, ds, c);
        var old = new RuntimeMigrationSelectionTest();
        assertEquals(7, old.names(config(old.dev(), ds)).size());
        assertEquals(10, old.names(config(old.approved(), ds)).size());
        assertFalse(RuntimeMigrationSelection.acceptedTen(e));
        assertFalse(e.getProperty("sporthub.workflow.v2.enabled", Boolean.class, false));
        verifyNoInteractions(ds);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "operation",
                "lineage",
                "consent",
                "fresh-install-approved",
                "approved-schema",
                "approved-server-uuid",
                "approved-server-port",
                "approved-mysql-version",
                "migrator-definer"
            })
    void missingOrWrongApprovalRejectsBeforeDatasource(String property) throws Exception {
        var e = approved();
        e.setProperty(P + property, "invalid");
        var ds = mock(DataSource.class);
        assertThrows(RuntimeException.class, () -> config(e, ds));
        verifyNoInteractions(ds);
    }

    @Test
    void targetElevenWithoutFreshOperationStillRejects() throws Exception {
        var e =
                new PortableDevelopmentGuardTest()
                        .env()
                        .withProperty(RuntimeMigrationSelection.LINEAGE, "11")
                        .withProperty("spring.flyway.target", "11");
        assertThrows(RuntimeException.class, () -> config(e, mock(DataSource.class)));
        for (String v : List.of("7", "10", "latest"))
            assertThrows(
                    RuntimeException.class,
                    () ->
                            config(
                                    approved().withProperty("spring.flyway.target", v),
                                    mock(DataSource.class)));
    }

    @Test
    void everyRawHashNeedsExplicitApprovalAndDriftIsRejected() throws Exception {
        var sources = RuntimeMigrationSelection.sources();
        for (int v = 1; v <= 11; v++) {
            var e = approved().withProperty(P + "approved-v" + v + "-sha256", "0".repeat(64));
            assertThrows(RuntimeException.class, () -> config(e, mock(DataSource.class)));
        }
        var drift = new LinkedHashMap<>(sources);
        drift.put(TournamentResultSchemaVerifier.SCRIPT, new byte[] {1});
        assertThrows(
                RuntimeException.class,
                () -> FreshLineageInstallationGate.approvedSources(approved(), drift));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "sporthub_dev_hoang",
                "sporthub_demo_acceptance_2026",
                "sporthub",
                "sporthub_manual_test",
                "production"
            })
    void existingOwnerAndNonDevelopmentNamesAlwaysReject(String schema) throws Exception {
        var e =
                approved()
                        .withProperty(P + "approved-schema", schema)
                        .withProperty(
                                "spring.datasource.url", "jdbc:mysql://localhost:3306/" + schema);
        assertThrows(RuntimeException.class, () -> config(e, mock(DataSource.class)));
    }

    @Test
    void remoteMixedProfileRuntimeOrDemoActivationRejects() throws Exception {
        assertThrows(
                RuntimeException.class,
                () ->
                        config(
                                approved()
                                        .withProperty(
                                                "spring.datasource.url",
                                                "jdbc:mysql://remote:3306/sporthub_dev_alice"),
                                mock(DataSource.class)));
        assertThrows(
                RuntimeException.class,
                () ->
                        config(
                                approved()
                                        .withProperty(
                                                "spring.main.web-application-type", "servlet"),
                                mock(DataSource.class)));
        assertThrows(
                RuntimeException.class,
                () ->
                        config(
                                approved().withProperty("spring.main.lazy-initialization", "true"),
                                mock(DataSource.class)));
        var mixed = approved();
        mixed.setActiveProfiles("dev", "prod");
        assertThrows(RuntimeException.class, () -> config(mixed, mock(DataSource.class)));
        for (String key :
                List.of(
                        "sporthub.workflow.v2.enabled",
                        "sporthub.tournament.start.rollout-approved",
                        "sporthub.team.membership.enabled",
                        "app.demo-accounts.enabled",
                        "sporthub.development-demo.enabled",
                        "DEMO_ACCOUNTS_ENABLED"))
            assertThrows(
                    RuntimeException.class,
                    () -> config(approved().withProperty(key, "true"), mock(DataSource.class)));
    }

    @Test
    void springMissingApprovalRejectsBeforeDatasourceCreation() throws Exception {
        var touched = new AtomicBoolean();
        try (var context =
                new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
            context.setEnvironment(approved().withProperty(P + "fresh-install-approved", "false"));
            context.registerBean(
                    DataSource.class,
                    () -> {
                        touched.set(true);
                        throw new AssertionError("CONNECTION_FORBIDDEN");
                    });
            context.registerBean(FreshE2eGuard.class, () -> mock(FreshE2eGuard.class));
            context.register(SafeFlywayConfiguration.class);
            assertThrows(Exception.class, context::refresh);
            assertFalse(touched.get());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"TABLES", "TRIGGERS", "ROUTINES", "EVENTS"})
    void anyExistingObjectIncludingHistoryOrPartialInstallationRejects(String category) {
        var q = mock(JdbcTemplate.class);
        metadata(q);
        when(q.queryForObject(contains("information_schema." + category), eq(Integer.class)))
                .thenReturn(1);
        assertThrows(IllegalStateException.class, () -> FreshLineageInstallationGate.empty(q));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"db", "uuid", "version", "port", "principal", "tz", "roles", "fk", "uk"})
    void actualIdentityMismatchRejects(String field) throws Exception {
        var q = mock(JdbcTemplate.class);
        metadata(q);
        var row = new HashMap<>(identity().getFirst());
        row.put(field, Set.of("port", "fk", "uk").contains(field) ? 999 : "wrong");
        when(q.queryForList(TournamentResultSchemaVerifier.IDENTITY)).thenReturn(List.of(row));
        assertThrows(
                IllegalStateException.class,
                () ->
                        FreshLineageInstallationGate.identity(
                                q, FreshLineageInstallationGate.approval(approved())));
    }

    @Test
    void unknownMissingDuplicateAppliedOrWrongChecksumPendingRejects() {
        var sources = RuntimeMigrationSelection.sources();
        var rows = pending();
        FreshLineageInstallationGate.pending(rows, sources);
        assertThrows(
                IllegalStateException.class,
                () -> FreshLineageInstallationGate.pending(Arrays.copyOf(rows, 10), sources));
        rows[10] = rows[9];
        assertThrows(
                IllegalStateException.class,
                () -> FreshLineageInstallationGate.pending(rows, sources));
        rows[10] = pending()[10];
        when(rows[10].getScript()).thenReturn("V12__unknown.sql");
        assertThrows(
                IllegalStateException.class,
                () -> FreshLineageInstallationGate.pending(rows, sources));
        rows[10] = pending()[10];
        when(rows[10].getState()).thenReturn(MigrationState.SUCCESS);
        assertThrows(
                IllegalStateException.class,
                () -> FreshLineageInstallationGate.pending(rows, sources));
        rows[10] = pending()[10];
        when(rows[10].getChecksum()).thenReturn(0);
        assertThrows(
                IllegalStateException.class,
                () -> FreshLineageInstallationGate.pending(rows, sources));
    }

    @Test
    void configurationTamperingAndInvisibleMetadataReject() throws Exception {
        var e = approved();
        var ds = mock(DataSource.class);
        var c = config(e, ds);
        c.baselineOnMigrate(true);
        assertThrows(
                IllegalStateException.class,
                () -> FreshLineageInstallationGate.configuration(e, ds, c));
        var q = mock(JdbcTemplate.class);
        metadata(q);
        var scoped =
                approved()
                        .withProperty("spring.datasource.username", "migrator")
                        .withProperty(P + "migrator-definer", "migrator@localhost");
        when(q.query(
                        eq("SHOW GRANTS FOR CURRENT_USER()"),
                        org.mockito.ArgumentMatchers
                                .<org.springframework.jdbc.core.RowMapper<String>>any()))
                .thenReturn(
                        List.of(
                                "GRANT SELECT, INSERT, UPDATE, DELETE, SHOW VIEW, CREATE, ALTER, INDEX, REFERENCES, TRIGGER, CREATE VIEW ON `sporthub_dev_alice`.* TO 'migrator'@'localhost'"));
        assertThrows(
                IllegalStateException.class,
                () ->
                        FreshLineageInstallationGate.privileges(
                                q, FreshLineageInstallationGate.approval(scoped)));
    }

    @Test
    void missingIdentityAndBinaryLogFactsCannotBeInferred() throws Exception {
        var q = mock(JdbcTemplate.class);
        metadata(q);
        var incomplete = new HashMap<>(identity().getFirst());
        incomplete.remove("partial");
        when(q.queryForList(TournamentResultSchemaVerifier.IDENTITY))
                .thenReturn(List.of(incomplete));
        assertThrows(
                IllegalStateException.class,
                () ->
                        FreshLineageInstallationGate.identity(
                                q, FreshLineageInstallationGate.approval(approved())));
        var scoped =
                approved()
                        .withProperty("spring.datasource.username", "migrator")
                        .withProperty(P + "migrator-definer", "migrator@localhost");
        when(q.query(
                        eq("SHOW GRANTS FOR CURRENT_USER()"),
                        org.mockito.ArgumentMatchers
                                .<org.springframework.jdbc.core.RowMapper<String>>any()))
                .thenReturn(
                        List.of(
                                "GRANT ALL PRIVILEGES ON \u0060sporthub_dev_alice\u0060.* TO 'migrator'@'localhost'"));
        assertThrows(
                IllegalStateException.class,
                () ->
                        FreshLineageInstallationGate.privileges(
                                q, FreshLineageInstallationGate.approval(scoped)));
        when(q.queryForObject("SELECT @@log_bin", Boolean.class)).thenReturn(false);
        assertDoesNotThrow(
                () ->
                        FreshLineageInstallationGate.privileges(
                                q, FreshLineageInstallationGate.approval(scoped)));
    }

    void orchestration(String mode) throws Exception {
        var e = approved();
        var ds = mock(DataSource.class);
        var flyway = mock(Flyway.class);
        var configured = config(e, ds);
        when(flyway.getConfiguration()).thenReturn(configured);
        var info = mock(MigrationInfoService.class);
        when(flyway.info()).thenReturn(info);
        var pendingRows = pending();
        when(info.all()).thenReturn(pendingRows);
        when(info.applied()).thenReturn(new MigrationInfo[0]);
        var result = new MigrateResult("9.22.3", "sporthub_dev_alice", null);
        result.migrationsExecuted = 11;
        when(flyway.migrate()).thenReturn(result);
        var steps = new ArrayList<String>();
        try (var connection =
                        mockStatic(
                                PortableDevelopmentGuard.class,
                                i ->
                                        i.getMethod().getName().equals("connection")
                                                ? null
                                                : i.callRealMethod());
                var queries =
                        mockConstruction(
                                JdbcTemplate.class,
                                (q, context) -> {
                                    assertSame(ds, context.arguments().getFirst());
                                    metadata(q);
                                    if (mode.equals("NONEMPTY"))
                                        when(q.queryForObject(
                                                        contains("information_schema.TABLES"),
                                                        eq(Integer.class)))
                                                .thenReturn(1);
                                });
                var installed =
                        mockStatic(TournamentResultSchemaVerifier.class, CALLS_REAL_METHODS)) {
            connection
                    .when(() -> PortableDevelopmentGuard.connection(e, ds, false))
                    .thenAnswer(
                            i -> {
                                steps.add("identity");
                                return null;
                            });
            installed
                    .when(
                            () ->
                                    TournamentResultSchemaVerifier.verify(
                                            any(), anyMap(), any(byte[].class), any()))
                    .thenAnswer(
                            i -> {
                                steps.add("postflight");
                                if (mode.equals("POSTFLIGHT"))
                                    throw new IllegalStateException("drift");
                                return null;
                            });
            doAnswer(
                            i -> {
                                steps.add("migrate");
                                if (mode.equals("MIGRATE"))
                                    throw new IllegalStateException(
                                            "provider secret (must not escape)");
                                return result;
                            })
                    .when(flyway)
                    .migrate();
            doAnswer(
                            i -> {
                                steps.add("validate");
                                return null;
                            })
                    .when(flyway)
                    .validate();
            var strategy =
                    new SafeFlywayConfiguration()
                            .safeMigrationStrategy(mock(FreshE2eGuard.class), ds, e);
            if (mode.equals("SUCCESS"))
                assertThrows(
                        FreshLineageInstallationGate.InstallationComplete.class,
                        () -> strategy.migrate(flyway));
            else {
                var error =
                        assertThrows(IllegalStateException.class, () -> strategy.migrate(flyway));
                assertNull(error.getCause());
                assertFalse(error.getMessage().contains("provider secret"));
            }
            if (mode.equals("NONEMPTY")) {
                verify(flyway, never()).migrate();
                verify(flyway, never()).validate();
            } else {
                verify(flyway, times(1)).migrate();
                if (mode.equals("SUCCESS"))
                    assertEquals(List.of("identity", "migrate", "postflight", "validate"), steps);
                else verify(flyway, never()).validate();
            }
            assertThrows(IllegalStateException.class, () -> strategy.migrate(flyway));
            verify(flyway, atMostOnce()).migrate();
            verifyNoInteractions(ds);
        }
    }

    @Test
    void singleMigrateThenFullPostflightAndValidateStopsBeforeRuntime() throws Exception {
        orchestration("SUCCESS");
    }

    @Test
    void nonemptyGuardPreventsMigrate() throws Exception {
        orchestration("NONEMPTY");
    }

    @Test
    void uncertainFailureNeverRetriesOrReturnsSuccess() throws Exception {
        orchestration("MIGRATE");
    }

    @Test
    void postflightFailureCannotReturnInstallationSuccess() throws Exception {
        orchestration("POSTFLIGHT");
    }

    @Test
    void failureDiagnosticRetainsOnlyKnownMigrationVersion() {
        var error = mock(FlywayMigrateException.class);
        var info = mock(MigrationInfo.class);
        when(error.getMigration()).thenReturn(info);
        when(info.getVersion()).thenReturn(MigrationVersion.fromVersion("9"));
        var safe = FreshLineageInstallationGate.diagnostic("MIGRATE", error);
        assertTrue(safe.getMessage().contains("VERSION=9"));
        assertNull(safe.getCause());
    }
}
