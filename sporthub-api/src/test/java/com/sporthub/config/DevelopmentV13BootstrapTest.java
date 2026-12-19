package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DevelopmentV13BootstrapTest {
    @Test
    void customNamesKeepExactEscapedGrantsAndSystemSchemasBlocked() {
        for (String name : List.of("sporthub", "nhom14", "hoang_test", "my_database"))
            assertTrue(DevelopmentV13Bootstrap.validSchema(name));
        for (String name :
                List.of(
                        "mysql",
                        "sys",
                        "information_schema",
                        "performance_schema",
                        "bad/name",
                        "bad.name",
                        "bad`name",
                        "bad ")) assertFalse(DevelopmentV13Bootstrap.validSchema(name));
        assertDoesNotThrow(
                () ->
                        DevelopmentV13Bootstrap.requireExactSchemaGrants(
                                List.of(
                                        "GRANT USAGE ON *.* TO `dev`@`localhost`",
                                        "GRANT ALL PRIVILEGES ON `my\\_database`.* TO `dev`@`localhost`"),
                                "my_database"));
        assertThrows(
                IllegalStateException.class,
                () ->
                        DevelopmentV13Bootstrap.requireExactSchemaGrants(
                                List.of(
                                        "GRANT ALL PRIVILEGES ON `my_database`.* TO `dev`@`localhost`"),
                                "my_database"));
        assertThrows(
                IllegalStateException.class,
                () ->
                        DevelopmentV13Bootstrap.requireExactSchemaGrants(
                                List.of("GRANT ALL PRIVILEGES ON `other`.* TO `dev`@`localhost`"),
                                "my_database"));
    }

    @Test
    void teamRuntimeRequiresMigrationOptInAndSelectsRealForwardComposition() {
        var e =
                env().withProperty("TEAM_RANK_RUNTIME_ENABLED", "true")
                        .withProperty(LocalV11WorkflowConfiguration.ENABLED, "true")
                        .withProperty("sporthub.team.membership.enabled", "true")
                        .withProperty(RankTerminalSchemaVerifier.ENABLED, "true");
        assertTrue(DevelopmentV13Bootstrap.runtime(e));
        assertDoesNotThrow(() -> LocalV11WorkflowConfiguration.approval(e));
        assertTrue(RankTerminalSchemaVerifier.enabled(e));
        e.setProperty("DB_AUTO_MIGRATE_V13", "false");
        assertFalse(DevelopmentV13Bootstrap.runtime(e));
        assertThrows(IllegalStateException.class, () -> LocalV11WorkflowConfiguration.approval(e));
    }

    org.springframework.mock.env.MockEnvironment env() {
        return DevelopmentAutoMigrationTest.env()
                .withProperty("spring.datasource.username", "team_dev")
                .withProperty("DB_AUTO_MIGRATE_V11", "false")
                .withProperty("DB_AUTO_MIGRATE_V13", "true");
    }

    @Test
    void explicitModeSelectsExactlyFourteenAndExistingModesStayBounded() {
        var ds = mock(javax.sql.DataSource.class);
        var e = env();
        var c = FreshLineageInstallationGateTest.config(e, ds);
        assertEquals("14", c.getTarget().getVersion());
        assertEquals(14, c.getResourceProvider().getResources("V", new String[] {".sql"}).size());
        RuntimeMigrationSelection.requireSelection(e, c);
        assertEquals(
                11,
                FreshLineageInstallationGateTest.config(DevelopmentAutoMigrationTest.env(), ds)
                        .getResourceProvider()
                        .getResources("V", new String[] {".sql"})
                        .size());
        assertEquals(
                7,
                FreshLineageInstallationGateTest.config(
                                new PortableDevelopmentGuardTest().env(), ds)
                        .getResourceProvider()
                        .getResources("V", new String[] {".sql"})
                        .size());
        verifyNoInteractions(ds);
    }

    @Test
    void venueModeRequiresDedicatedSchemaAndAuthenticForwardHistory() {
        var env =
                env().withProperty("DB_AUTO_MIGRATE_V13", "false")
                        .withProperty("DB_AUTO_MIGRATE_V15", "true");
        var config = FreshLineageInstallationGateTest.config(env, mock(javax.sql.DataSource.class));
        assertEquals("22", config.getTarget().getVersion());
        RuntimeMigrationSelection.requireSelection(env, config);
        var sources = DevelopmentV13Bootstrap.sources(env);
        var rows = new ArrayList<SeasonRegistrationCandidate.Applied>();
        for (var entry : sources.entrySet()) {
            int rank = rows.size() + 1;
            int checksum =
                    MembershipMigrationManifest.checksum(
                            entry.getKey(), new String(entry.getValue(), StandardCharsets.UTF_8));
            rows.add(
                    new SeasonRegistrationCandidate.Applied(
                            rank, Integer.toString(rank), entry.getKey(), checksum, true, "SQL"));
        }
        assertEquals(22, rows.size());
        for (int size : List.of(0, 14, 15, 16, 17, 18, 19, 20, 21, 22))
            assertDoesNotThrow(
                    () -> DevelopmentV13Bootstrap.history(sources, rows.subList(0, size)));
        for (int size : List.of(6, 13))
            assertThrows(
                    IllegalStateException.class,
                    () -> DevelopmentV13Bootstrap.history(sources, rows.subList(0, size)));
        rows.set(
                14,
                new SeasonRegistrationCandidate.Applied(
                        15, "15", VenueMigration.SCRIPT, 0, true, "SQL"));
        assertThrows(
                IllegalStateException.class, () -> DevelopmentV13Bootstrap.history(sources, rows));
        env.setProperty("DB_AUTO_MIGRATE_V13", "true");
        assertThrows(IllegalStateException.class, () -> DevelopmentV13Bootstrap.configured(env));
        env.setProperty("DB_AUTO_MIGRATE_V13", "false");
        for (String schema : List.of("sporthub", "sporthub_dev_hoang")) {
            env.setProperty(
                    "spring.datasource.url",
                    DevelopmentAutoMigrationTest.URL.replace(
                            DevelopmentAutoMigrationTest.SCHEMA, schema));
            assertThrows(
                    IllegalStateException.class, () -> DevelopmentV13Bootstrap.configured(env));
        }
    }

    @Test
    void onlyEmptyOrAuthenticCompleteHistoryIsAccepted() {
        var source = DevelopmentV13Bootstrap.sources();
        var history = new ArrayList<SeasonRegistrationCandidate.Applied>();
        int rank = 0;
        for (var e : source.entrySet()) {
            String version = Integer.toString(++rank);
            history.add(
                    new SeasonRegistrationCandidate.Applied(
                            rank,
                            version,
                            e.getKey(),
                            MembershipMigrationManifest.checksum(
                                    e.getKey(), new String(e.getValue(), StandardCharsets.UTF_8)),
                            true,
                            "SQL"));
        }
        assertDoesNotThrow(() -> DevelopmentV13Bootstrap.history(source, List.of()));
        assertDoesNotThrow(() -> DevelopmentV13Bootstrap.history(source, history));
        assertDoesNotThrow(() -> DevelopmentV13Bootstrap.history(source, history.subList(0, 13)));
        for (int n = 1; n < 13; n++) {
            int count = n;
            assertThrows(
                    IllegalStateException.class,
                    () -> DevelopmentV13Bootstrap.history(source, history.subList(0, count)));
        }
        var corrupt = new ArrayList<>(history);
        var row = corrupt.getLast();
        corrupt.set(
                12,
                new SeasonRegistrationCandidate.Applied(
                        13, "13", row.script(), row.checksum() + 1, true, "SQL"));
        assertThrows(
                IllegalStateException.class,
                () -> DevelopmentV13Bootstrap.history(source, corrupt));
    }

    @Test
    void rootProductionRemoteAndConflictingModesRejectBeforeConnections() {
        assertDoesNotThrow(
                () ->
                        DevelopmentV13Bootstrap.configured(
                                env().withProperty("spring.datasource.username", "root")));
        assertThrows(
                IllegalStateException.class,
                () ->
                        DevelopmentV13Bootstrap.configured(
                                env().withProperty("spring.datasource.username", "root")
                                        .withProperty(
                                                "spring.datasource.url",
                                                DevelopmentAutoMigrationTest.URL.replace(
                                                        ":3306", ":3307"))));
        var prod = env().withProperty("spring.datasource.username", "root");
        prod.setActiveProfiles("prod");
        assertThrows(IllegalStateException.class, () -> DevelopmentV13Bootstrap.configured(prod));
        assertThrows(
                IllegalStateException.class,
                () ->
                        DevelopmentV13Bootstrap.configured(
                                env().withProperty("DB_AUTO_MIGRATE_V11", "true")));
        assertThrows(
                IllegalStateException.class,
                () ->
                        DevelopmentV13Bootstrap.configured(
                                env().withProperty("spring.datasource.username", "root")
                                        .withProperty(
                                                "spring.datasource.url",
                                                DevelopmentAutoMigrationTest.URL.replace(
                                                        "localhost", "remote.example"))));
        for (String schema : List.of("sporthub", "nhom14", "hoang_test", "my_database"))
            assertEquals(
                    schema,
                    DevelopmentV13Bootstrap.configured(
                                    env().withProperty(
                                                    "spring.datasource.url",
                                                    DevelopmentAutoMigrationTest.URL.replace(
                                                            DevelopmentAutoMigrationTest.SCHEMA,
                                                            schema)))
                            .schema());
        assertThrows(
                IllegalStateException.class,
                () ->
                        DevelopmentV13Bootstrap.configured(
                                env().withProperty("spring.flyway.target", "12")));
    }

    @Test
    void localRootGrantsAndInstalledDefinerRemainStrict() {
        var grants = List.of("GRANT ALL PRIVILEGES ON *.* TO `root`@`localhost` WITH GRANT OPTION");
        assertDoesNotThrow(
                () -> DevelopmentV13Bootstrap.requireGrants(grants, "my_database", "root"));
        assertThrows(
                IllegalStateException.class,
                () -> DevelopmentV13Bootstrap.requireGrants(grants, "my_database", "team_dev"));
        assertTrue(
                MembershipSchemaVerifier.approvedDevelopmentViewDefiner(
                        "root@localhost", "root@localhost", "root", "root@localhost"));
        assertFalse(
                MembershipSchemaVerifier.approvedDevelopmentViewDefiner(
                        "root@localhost", "root@localhost", "team_dev", "team_dev@localhost"));
        assertFalse(
                MembershipSchemaVerifier.approvedDevelopmentViewDefiner(
                        "root@remote", "root@remote", "root", "root@remote"));
        assertFalse(
                MembershipSchemaVerifier.approvedDevelopmentViewDefiner(
                        "other@localhost", "root@localhost", "root", "root@localhost"));
        assertTrue(
                MembershipSchemaVerifier.approvedDevelopmentViewDefiner(
                        "migrator@localhost", "migrator@localhost", "root", "root@localhost"));
    }

    @Test
    void rootInstalledTargetUsesAuthenticatedCompleteHistoryAndOriginalDefiner() {
        var query = mock(org.springframework.jdbc.core.JdbcTemplate.class);
        var target =
                new TournamentResultSchemaVerifier.Target(
                        "sporthub_rank_demo",
                        "root",
                        TournamentResultSchemaVerifierTest.UUID,
                        "8.0.46",
                        3306,
                        "jdbc:mysql://localhost:3306/sporthub_rank_demo",
                        "root@localhost");
        when(query.queryForObject(anyString(), eq(Integer.class))).thenReturn(1);
        var facts = new ArrayList<Map<String, Object>>();
        int rank = 0;
        for (var entry : DevelopmentV13Bootstrap.sources().entrySet())
            facts.add(
                    Map.of(
                            "installed_rank",
                            ++rank,
                            "version",
                            Integer.toString(rank),
                            "script",
                            entry.getKey(),
                            "checksum",
                            MembershipMigrationManifest.checksum(
                                    entry.getKey(),
                                    new String(entry.getValue(), StandardCharsets.UTF_8)),
                            "success",
                            1,
                            "type",
                            "SQL"));
        when(query.queryForList(
                        "SELECT installed_rank,version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank"))
                .thenReturn(facts);
        String view =
                "SELECT DEFINER FROM information_schema.VIEWS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='team_membership_schema_triggers'";
        when(query.queryForList(view))
                .thenReturn(List.of(Map.of("DEFINER", "rank_demo_migrator@localhost")));
        assertEquals(
                "rank_demo_migrator@localhost",
                DevelopmentV13Bootstrap.installedTarget(query, target).definer());
        when(query.queryForList(view)).thenReturn(List.of());
        assertThrows(
                IllegalStateException.class,
                () -> DevelopmentV13Bootstrap.installedTarget(query, target));
        when(query.queryForList(view)).thenReturn(List.of(Map.of("DEFINER", "invalid definer")));
        assertThrows(
                IllegalStateException.class,
                () -> DevelopmentV13Bootstrap.installedTarget(query, target));
        when(query.queryForList(
                        "SELECT installed_rank,version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank"))
                .thenReturn(facts.subList(0, 12));
        assertThrows(
                IllegalStateException.class,
                () -> DevelopmentV13Bootstrap.installedTarget(query, target));
        verify(query, never()).execute(anyString());
    }

    @Test
    void defaultsOffAndDemoUsesOnlyVerifiedAccountsPath() throws Exception {
        assertFalse(
                DevelopmentV13Bootstrap.enabled(
                        new org.springframework.mock.env.MockEnvironment()));
        assertTrue(PortableDevelopmentGuard.demoAccountsOnly(env()));
        assertEquals(12, RuntimeMigrationSelection.repositorySources().size());
        assertEquals(14, DevelopmentV13Bootstrap.sources().size());
        assertEquals(
                RankTerminalSchemaVerifier.SHA,
                MembershipMigrationManifest.sha(
                        DevelopmentV13Bootstrap.sources().get(RankTerminalSchemaVerifier.SCRIPT)));
    }

    @Test
    void pendingFourteenIsValidatedByMigrateAndCompleteFourteenNeverMigrates() {
        var flyway = mock(org.flywaydb.core.Flyway.class);
        assertFalse(DevelopmentV13Bootstrap.validateIfComplete(flyway, 13));
        verifyNoInteractions(flyway);
        assertTrue(DevelopmentV13Bootstrap.validateIfComplete(flyway, 14));
        verify(flyway).validate();
        verify(flyway, never()).migrate();
        assertThrows(
                IllegalStateException.class,
                () -> DevelopmentV13Bootstrap.validateIfComplete(flyway, 12));
    }

    @Test
    void onlyThePinnedLocalRefundTailQualifiesForTheStoredProgramException() {
        var e = env().withProperty("DB_AUTO_MIGRATE_V13", "false")
                .withProperty("DB_AUTO_MIGRATE_V15", "true")
                .withProperty("sporthub.batch.enabled", "true");
        e.setActiveProfiles("dev");
        var sources = DevelopmentV13Bootstrap.sources(e);
        for (int installed : List.of(27, 28, 29, 30))
            assertTrue(DevelopmentV13Bootstrap.verifiedRefundTail(e, sources, installed));
        for (int installed : List.of(0, 14, 26, 31))
            assertFalse(DevelopmentV13Bootstrap.verifiedRefundTail(e, sources, installed));
        var changed = new LinkedHashMap<>(sources);
        changed.put(BookingRefundRequestMigration.TRANSFER_SCRIPT, new byte[] {1});
        assertFalse(DevelopmentV13Bootstrap.verifiedRefundTail(e, changed, 27));
        e.setActiveProfiles("dev", "runtime");
        assertFalse(DevelopmentV13Bootstrap.verifiedRefundTail(e, sources, 27));
    }

    @Test
    void refundPendingRejectsWrongCountOrderStateAndChecksum() {
        var sources = DevelopmentV13Bootstrap.integratedSources(true);
        var first = refundMigration(sources, 28, BookingRefundRequestMigration.SCRIPT);
        var second = refundMigration(sources, 29, BookingRefundRequestMigration.TRANSFER_SCRIPT);
        var third = refundMigration(sources, 30, SupportVisibilityMigration.SCRIPT);
        assertDoesNotThrow(() -> DevelopmentV13Bootstrap.requireRefundPending(
                new org.flywaydb.core.api.MigrationInfo[] {first, second, third}, 27, sources));
        assertDoesNotThrow(() -> DevelopmentV13Bootstrap.requireRefundPending(
                new org.flywaydb.core.api.MigrationInfo[] {second, third}, 28, sources));
        assertDoesNotThrow(() -> DevelopmentV13Bootstrap.requireRefundPending(
                new org.flywaydb.core.api.MigrationInfo[] {third}, 29, sources));
        assertThrows(IllegalStateException.class, () -> DevelopmentV13Bootstrap.requireRefundPending(
                new org.flywaydb.core.api.MigrationInfo[] {second}, 27, sources));
        assertThrows(IllegalStateException.class, () -> DevelopmentV13Bootstrap.requireRefundPending(
                new org.flywaydb.core.api.MigrationInfo[] {second, first, third}, 27, sources));
        int originalChecksum = second.getChecksum();
        when(second.getChecksum()).thenReturn(originalChecksum + 1);
        assertThrows(IllegalStateException.class, () -> DevelopmentV13Bootstrap.requireRefundPending(
                new org.flywaydb.core.api.MigrationInfo[] {first, second, third}, 27, sources));
        when(second.getChecksum()).thenReturn(originalChecksum);
        when(first.getState()).thenReturn(org.flywaydb.core.api.MigrationState.FAILED);
        assertThrows(IllegalStateException.class, () -> DevelopmentV13Bootstrap.requireRefundPending(
                new org.flywaydb.core.api.MigrationInfo[] {first, second, third}, 27, sources));
    }

    private static org.flywaydb.core.api.MigrationInfo refundMigration(
            Map<String, byte[]> sources, int version, String script) {
        var info = mock(org.flywaydb.core.api.MigrationInfo.class);
        when(info.getVersion()).thenReturn(org.flywaydb.core.api.MigrationVersion.fromVersion(Integer.toString(version)));
        when(info.getScript()).thenReturn(script);
        when(info.getState()).thenReturn(org.flywaydb.core.api.MigrationState.PENDING);
        when(info.getChecksum()).thenReturn(MembershipMigrationManifest.checksum(
                script, new String(sources.get(script), StandardCharsets.UTF_8)));
        return info;
    }
}
