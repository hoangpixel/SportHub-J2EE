package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.nio.file.*;
import java.util.*;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.flywaydb.core.internal.parser.ParsingContext;
import org.flywaydb.database.mysql.MySQLParser;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

class RuntimeMigrationSelectionTest {
    MockEnvironment dev() {
        return new PortableDevelopmentGuardTest().env();
    }

    MockEnvironment approved() {
        return dev().withProperty(RuntimeMigrationSelection.LINEAGE, "10")
                .withProperty(
                        "sporthub.workflow.migrations.consent", RuntimeMigrationSelection.CONSENT)
                .withProperty("sporthub.workflow.migrations.acceptance-approved", "true")
                .withProperty("sporthub.workflow.migrations.approved-schema", "sporthub_dev_alice")
                .withProperty(
                        "sporthub.workflow.migrations.approved-server-uuid",
                        "00000000-0000-4000-8000-000000000001")
                .withProperty("sporthub.workflow.migrations.approved-mysql-version", "8.0.46")
                .withProperty(
                        "sporthub.workflow.migrations.migrator-definer",
                        "fixture_migrator@localhost")
                .withProperty(
                        "sporthub.workflow.migrations.approved-v8-sha256",
                        SeasonRegistrationCandidate.V8_SHA)
                .withProperty(
                        "sporthub.workflow.migrations.approved-v9-sha256",
                        SeasonRegistrationCandidate.V9_SHA)
                .withProperty(
                        "sporthub.workflow.migrations.approved-v10-sha256",
                        TournamentStartSchemaVerifier.SHA);
    }

    FluentConfiguration config(MockEnvironment env, DataSource ds) {
        var config =
                spy(
                        new FluentConfiguration()
                                .locations("classpath:db/migration")
                                .cleanDisabled(true)
                                .baselineOnMigrate(false)
                                .createSchemas(false)
                                .outOfOrder(false)
                                .validateOnMigrate(true));
        doReturn(ds).when(config).getDataSource();
        new SafeFlywayConfiguration().membershipMigrationTarget(env).customize(config);
        return config;
    }

    List<String> names(FluentConfiguration config) {
        return config.getResourceProvider().getResources("V", new String[] {".sql"}).stream()
                .map(r -> r.getFilename())
                .toList();
    }

    @Test
    void exactRepositoryInventoryAndCopiesRetainReviewedRawBytes() throws Exception {
        var all = RuntimeMigrationSelection.sources();
        assertEquals(11, all.size());
        var paths =
                Map.of(
                        SeasonRegistrationCandidate.V8,
                        "season-registration-v2/V8__season_enrollment_workflow.READY-FOR-REVIEW.sql",
                        SeasonRegistrationCandidate.V9,
                        "season-registration-v2/V9__registration_approval_workflow.READY-FOR-REVIEW.sql",
                        TournamentStartSchemaVerifier.SCRIPT,
                        "tournament-start/V10__tournament_start.READY-FOR-REVIEW.sql",
                        TournamentResultSchemaVerifier.SCRIPT,
                        "tournament-results/V11__tournament_match_results.READY-FOR-REVIEW.sql");
        var hashes =
                Map.of(
                        SeasonRegistrationCandidate.V8,
                        SeasonRegistrationCandidate.V8_SHA,
                        SeasonRegistrationCandidate.V9,
                        SeasonRegistrationCandidate.V9_SHA,
                        TournamentStartSchemaVerifier.SCRIPT,
                        TournamentStartSchemaVerifier.SHA,
                        TournamentResultSchemaVerifier.SCRIPT,
                        TournamentResultSchemaVerifier.SHA);
        for (var e : paths.entrySet()) {
            assertArrayEquals(
                    Files.readAllBytes(Path.of("../docs/database/drafts/" + e.getValue())),
                    all.get(e.getKey()));
            assertEquals(
                    hashes.get(e.getKey()), MembershipMigrationManifest.sha(all.get(e.getKey())));
        }
        assertEquals(
                List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11"),
                all.keySet().stream().map(n -> n.substring(1, n.indexOf("__"))).toList());
        assertEquals(7, RuntimeMigrationManifest.all(dev()).size());
        assertEquals(9, SeasonRegistrationCandidate.inventory(prefix(all)).size());
    }

    static Map<String, byte[]> prefix(Map<String, byte[]> all) {
        var nine = new LinkedHashMap<>(all);
        nine.remove(TournamentStartSchemaVerifier.SCRIPT);
        nine.remove(TournamentResultSchemaVerifier.SCRIPT);
        return nine;
    }

    @Test
    void unknownMissingDuplicateAndDriftedSourcesRejectBeforeSelection() {
        var all = RuntimeMigrationSelection.sources();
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
                IllegalStateException.class, () -> RuntimeMigrationSelection.inventory(missing));
        var duplicate = new ArrayList<>(entries);
        duplicate.add(entries.getFirst());
        assertThrows(
                IllegalStateException.class, () -> RuntimeMigrationSelection.inventory(duplicate));
        var unknown = new ArrayList<>(entries);
        unknown.add(new RuntimeMigrationSelection.Source("V8__historical.sql", new byte[] {1}));
        assertThrows(
                IllegalStateException.class, () -> RuntimeMigrationSelection.inventory(unknown));
        for (String name :
                List.of(
                        SeasonRegistrationCandidate.V8,
                        SeasonRegistrationCandidate.V9,
                        TournamentStartSchemaVerifier.SCRIPT,
                        TournamentResultSchemaVerifier.SCRIPT)) {
            var drift = new ArrayList<>(entries);
            byte[] bytes = all.get(name).clone();
            bytes[10] ^= 1;
            drift.removeIf(s -> s.name().equals(name));
            drift.add(new RuntimeMigrationSelection.Source(name, bytes));
            assertThrows(
                    IllegalStateException.class, () -> RuntimeMigrationSelection.inventory(drift));
        }
    }

    @Test
    void defaultRealBootCustomizerExposesOnlySevenAndPreservesLegacyTargets() {
        var ds = mock(DataSource.class);
        var env = dev();
        var six = config(env, ds);
        assertEquals("6", six.getTarget().getVersion());
        assertEquals(7, names(six).size());
        assertNull(six.getResourceProvider().getResource(SeasonRegistrationCandidate.V8));
        assertNull(six.getResourceProvider().getResource(TournamentStartSchemaVerifier.SCRIPT));
        assertNull(six.getResourceProvider().getResource(TournamentResultSchemaVerifier.SCRIPT));
        env.setProperty("spring.flyway.target", "7");
        assertEquals("7", config(env, ds).getTarget().getVersion());
        assertEquals("4", config(new MockEnvironment(), ds).getTarget().getVersion());
        verifyNoInteractions(ds);
    }

    @Test
    void unapprovedTargetsAndPartialApprovalFailWithoutDatabaseOrFlywayCalls() {
        var ds = mock(DataSource.class);
        for (String version : List.of("8", "9", "10", "11"))
            assertThrows(
                    IllegalStateException.class,
                    () -> config(dev().withProperty("spring.flyway.target", version), ds));
        assertThrows(
                IllegalStateException.class,
                () -> config(dev().withProperty(RuntimeMigrationSelection.LINEAGE, "10"), ds));
        for (String name :
                List.of(
                        "consent",
                        "acceptance-approved",
                        "approved-schema",
                        "approved-server-uuid",
                        "approved-mysql-version",
                        "migrator-definer",
                        "approved-v8-sha256",
                        "approved-v9-sha256",
                        "approved-v10-sha256")) {
            var e = approved();
            e.setProperty("sporthub.workflow.migrations." + name, "invalid");
            assertThrows(RuntimeException.class, () -> config(e, ds), name);
        }
        verifyNoInteractions(ds);
    }

    @Test
    void ownerProductionAndRemoteTargetsCannotSelectTen() {
        for (String url :
                List.of(
                        "jdbc:mysql://localhost:3306/sporthub_demo_acceptance_2026",
                        "jdbc:mysql://remote:3306/sporthub_dev_alice"))
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            config(
                                    approved().withProperty("spring.datasource.url", url),
                                    mock(DataSource.class)));
        var e = approved();
        e.setActiveProfiles("prod");
        assertThrows(IllegalStateException.class, () -> config(e, mock(DataSource.class)));
    }

    @Test
    void springPreflightRejectsMissingApprovalBeforeDatasourceBeanCreation() {
        var touched = new java.util.concurrent.atomic.AtomicBoolean();
        try (var context =
                new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
            context.setEnvironment(dev().withProperty(RuntimeMigrationSelection.LINEAGE, "10"));
            context.registerBean(
                    DataSource.class,
                    () -> {
                        touched.set(true);
                        throw new AssertionError("DATASOURCE_CREATION_FORBIDDEN");
                    });
            context.registerBean(FreshE2eGuard.class, () -> mock(FreshE2eGuard.class));
            context.register(SafeFlywayConfiguration.class);
            var failure = assertThrows(Exception.class, context::refresh);
            String chain = "";
            for (Throwable t = failure; t != null; t = t.getCause()) chain += t.getMessage();
            assertTrue(chain.contains("V1_V10_ACCEPTANCE_AND_TARGET_APPROVAL_REQUIRED"), chain);
            assertFalse(touched.get());
        }
    }

    @Test
    void acceptedTenSelectionDoesNotEnableWorkflowOrStartRuntime() {
        var e = approved();
        var ds = mock(DataSource.class);
        var c = config(e, ds);
        assertEquals("10", c.getTarget().getVersion());
        assertEquals(10, names(c).size());
        assertNull(c.getResourceProvider().getResource(TournamentResultSchemaVerifier.SCRIPT));
        RuntimeMigrationSelection.requireSelection(e, c);
        assertFalse(e.getProperty("sporthub.workflow.v2.enabled", Boolean.class, false));
        assertFalse(
                e.getProperty("sporthub.tournament.start.rollout-approved", Boolean.class, false));
        assertThrows(IllegalStateException.class, () -> WorkflowRuntimeReady.approval(e));
        verifyNoInteractions(ds);
    }

    @Test
    void realMysqlParserReadsOnlySelectedNumericLineageWithoutConnection() throws Exception {
        for (var e : List.of(dev(), approved())) {
            var c = config(e, mock(DataSource.class));
            var versions = new ArrayList<MigrationVersion>();
            for (var resource : c.getResourceProvider().getResources("V", new String[] {".sql"})) {
                versions.add(
                        MigrationVersion.fromVersion(
                                resource.getFilename()
                                        .substring(1, resource.getFilename().indexOf("__"))));
                try (var statements = new MySQLParser(c, new ParsingContext()).parse(resource)) {
                    int count = 0;
                    while (statements.hasNext()) {
                        assertFalse(statements.next().getSql().isBlank());
                        count++;
                    }
                    assertTrue(count > 0);
                }
            }
            assertEquals(versions.stream().sorted().toList(), versions);
            assertEquals(RuntimeMigrationSelection.acceptedTen(e) ? 10 : 7, versions.size());
        }
    }

    @Test
    void replacedProviderRejectsBeforeAnyDatabaseAccess() {
        var e = dev();
        var ds = mock(DataSource.class);
        var f = mock(Flyway.class);
        var config = config(e, ds);
        config.resourceProvider(null);
        when(f.getConfiguration()).thenReturn(config);
        var guard = mock(FreshE2eGuard.class);
        assertThrows(
                IllegalStateException.class,
                () -> new SafeFlywayConfiguration().safeMigrationStrategy(guard, ds, e).migrate(f));
        verify(f, never()).migrate();
        verifyNoInteractions(ds, guard);
    }

    @Test
    void missingInstalledSchemaRejectsAndNeverMigratesEvenWithAllApprovals() {
        var e = approved();
        var ds = mock(DataSource.class);
        var f = mock(Flyway.class);
        var selected = config(e, ds);
        when(f.getConfiguration()).thenReturn(selected);
        var guard = mock(FreshE2eGuard.class);
        try (var connections =
                        mockStatic(
                                PortableDevelopmentGuard.class,
                                i ->
                                        i.getMethod().getName().equals("connection")
                                                ? null
                                                : i.callRealMethod());
                var jdbc =
                        mockConstruction(
                                JdbcTemplate.class,
                                (mock, context) -> {
                                    when(mock.queryForMap(anyString()))
                                            .thenReturn(
                                                    Map.of(
                                                            "uuid",
                                                            e.getProperty(
                                                                    "sporthub.workflow.migrations.approved-server-uuid"),
                                                            "version",
                                                            "8.0.46"));
                                    when(mock.queryForList(anyString())).thenReturn(List.of());
                                })) {
            connections
                    .when(() -> PortableDevelopmentGuard.connection(e, ds, false))
                    .thenAnswer(i -> null);
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            new SafeFlywayConfiguration()
                                    .safeMigrationStrategy(guard, ds, e)
                                    .migrate(f));
        }
        verify(f, never()).migrate();
        verify(f, never()).validate();
        verifyNoInteractions(ds, guard);
    }

    @Test
    void acceptedInstalledOrchestrationVerifiesActualMetadataBoundaryBeforeValidateNeverMigrate() {
        var e = approved();
        var ds = mock(DataSource.class);
        var f = mock(Flyway.class);
        var selected = config(e, ds);
        when(f.getConfiguration()).thenReturn(selected);
        var order = new ArrayList<String>();
        try (var connections =
                        mockStatic(
                                PortableDevelopmentGuard.class,
                                i ->
                                        i.getMethod().getName().equals("connection")
                                                ? null
                                                : i.callRealMethod());
                var jdbc =
                        mockConstruction(
                                JdbcTemplate.class,
                                (mock, context) ->
                                        when(mock.queryForMap(anyString()))
                                                .thenReturn(
                                                        Map.of(
                                                                "uuid",
                                                                e.getProperty(
                                                                        "sporthub.workflow.migrations.approved-server-uuid"),
                                                                "version",
                                                                "8.0.46")));
                var schema = mockStatic(TournamentStartSchemaVerifier.class, CALLS_REAL_METHODS)) {
            connections
                    .when(() -> PortableDevelopmentGuard.connection(e, ds, false))
                    .thenAnswer(
                            i -> {
                                order.add("target");
                                return null;
                            });
            schema.when(
                            () ->
                                    TournamentStartSchemaVerifier.verify(
                                            any(),
                                            anyMap(),
                                            any(byte[].class),
                                            eq("sporthub_dev_alice"),
                                            eq("root")))
                    .thenAnswer(
                            i -> {
                                order.add("schema");
                                return null;
                            });
            schema.when(
                            () ->
                                    TournamentStartSchemaVerifier.verifyDefiners(
                                            any(),
                                            anyMap(),
                                            any(byte[].class),
                                            eq("fixture_migrator@localhost")))
                    .thenAnswer(
                            i -> {
                                order.add("definers");
                                return null;
                            });
            doAnswer(
                            i -> {
                                order.add("validate");
                                return null;
                            })
                    .when(f)
                    .validate();
            new SafeFlywayConfiguration()
                    .safeMigrationStrategy(mock(FreshE2eGuard.class), ds, e)
                    .migrate(f);
            assertEquals(List.of("target", "schema", "definers", "validate"), order);
        }
        verify(f, never()).migrate();
        verifyNoInteractions(ds);
    }

    @Test
    void elevenLineageAndTargetAreRejectedEvenWhenSourceAndVerifierApprovalsExist() {
        var ds = mock(DataSource.class);
        var e =
                approved()
                        .withProperty(
                                "sporthub.tournament.results.schema-verification-approved", "true")
                        .withProperty(
                                "sporthub.tournament.results.approved-v11-sha256",
                                TournamentResultSchemaVerifier.SHA);
        var approvedVerifier = e;
        assertThrows(
                IllegalStateException.class,
                () ->
                        config(
                                approvedVerifier.withProperty(
                                        RuntimeMigrationSelection.LINEAGE, "11"),
                                ds));
        var explicit = approved().withProperty("spring.flyway.target", "11");
        assertThrows(IllegalStateException.class, () -> config(explicit, ds));
        verifyNoInteractions(ds);
    }

    @Test
    void manuallyInjectedElevenProviderFailsBeforeMigrationStrategyCanTouchDatabase() {
        var ds = mock(DataSource.class);
        var e = dev();
        var c = config(e, ds);
        var original = c.getResourceProvider();
        var bytes = RuntimeMigrationSelection.sources().get(TournamentResultSchemaVerifier.SCRIPT);
        var resource =
                MembershipMigrationManifest.resource(
                        TournamentResultSchemaVerifier.SCRIPT,
                        new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
        c.resourceProvider(
                new org.flywaydb.core.api.ResourceProvider() {
                    public org.flywaydb.core.api.resource.LoadableResource getResource(String n) {
                        return n.equals(TournamentResultSchemaVerifier.SCRIPT)
                                ? resource
                                : original.getResource(n);
                    }

                    public Collection<org.flywaydb.core.api.resource.LoadableResource> getResources(
                            String prefix, String[] suffix) {
                        var list = new ArrayList<>(original.getResources(prefix, suffix));
                        list.add(resource);
                        return list;
                    }
                });
        var f = mock(Flyway.class);
        when(f.getConfiguration()).thenReturn(c);
        assertThrows(
                IllegalStateException.class,
                () ->
                        new SafeFlywayConfiguration()
                                .safeMigrationStrategy(mock(FreshE2eGuard.class), ds, e)
                                .migrate(f));
        verify(f, never()).migrate();
        verify(f, never()).validate();
        verifyNoInteractions(ds);
    }

    @Test
    void reverseDiscoveryStillProducesExactlyNumericOneThroughEleven() {
        var entries =
                new ArrayList<>(
                        RuntimeMigrationSelection.sources().entrySet().stream()
                                .map(
                                        e ->
                                                new RuntimeMigrationSelection.Source(
                                                        e.getKey(), e.getValue()))
                                .toList());
        Collections.reverse(entries);
        assertEquals(
                List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11"),
                RuntimeMigrationSelection.inventory(entries).keySet().stream()
                        .map(n -> n.substring(1, n.indexOf("__")))
                        .toList());
    }
}
