package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

class BatchSchemaVerifierTest {
    @Test
    void csvRowNumberColumnAndCompositeKeyMatchMySqlSafeSource() {
        assertEquals(
                614510414,
                MembershipMigrationManifest.checksum(
                        BatchSchemaVerifier.SCRIPT,
                        new String(BatchSchemaVerifier.source(), StandardCharsets.UTF_8)));
        var reports = BatchSchemaVerifier.model().tables.get("sporthub_batch_row_reports");
        assertEquals(
                Set.of("execution_id", "csv_row_number", "outcome", "code"),
                reports.columns.keySet());
        assertEquals("int", reports.columns.get("csv_row_number").type());
        assertFalse(reports.columns.get("csv_row_number").nullable());
        assertEquals(
                List.of("execution_id", "csv_row_number"), reports.keys.get("PRIMARY").columns());
        assertFalse(
                java.util.regex.Pattern.compile("(?i)\\brow_number\\b")
                        .matcher(new String(BatchSchemaVerifier.source(), StandardCharsets.UTF_8))
                        .find());
        var expected =
                TournamentUnrankedSchemaVerifier.model(
                        RuntimeMigrationSelection.sources(),
                        RuntimeMigrationSelection.repositorySources()
                                .get(TournamentUnrankedSchemaVerifier.SCRIPT));
        BatchSchemaVerifier.extend(expected, q -> List.of(Map.of("lower_case_tables", 0)));
        var fixture = new TournamentResultSchemaVerifierTest.Fixture(expected);
        fixture.verify();
        fixture.facts.get("COLUMNS").stream()
                .filter(
                        r ->
                                "sporthub_batch_row_reports".equals(r.get("TABLE_NAME"))
                                        && "csv_row_number".equals(r.get("COLUMN_NAME")))
                .findFirst()
                .orElseThrow()
                .put("COLUMN_NAME", "row_number");
        assertThrows(IllegalStateException.class, fixture::verify);
    }

    @Test
    void explicitBatchOptInSelectsExactlyFifteenOnExistingProviderWithoutConnection() {
        var env =
                new DevelopmentV13BootstrapTest()
                        .env()
                        .withProperty("TEAM_RANK_RUNTIME_ENABLED", "true")
                        .withProperty("sporthub.batch.enabled", "true");
        var ds = org.mockito.Mockito.mock(javax.sql.DataSource.class);
        var config = FreshLineageInstallationGateTest.config(env, ds);
        assertEquals("15", config.getTarget().getVersion());
        assertEquals(
                15, config.getResourceProvider().getResources("V", new String[] {".sql"}).size());
        RuntimeMigrationSelection.requireSelection(env, config);
        org.mockito.Mockito.verifyNoInteractions(ds);
        env.setProperty("TEAM_RANK_RUNTIME_ENABLED", "false");
        assertThrows(
                IllegalStateException.class,
                () -> FreshLineageInstallationGateTest.config(env, ds));
    }

    @Test
    void exactVendorMetadataAndApplicationReportsAreModelled() {
        var model = BatchSchemaVerifier.model();
        assertEquals(11, model.tables.size());
        assertEquals(
                "varchar(100)",
                model.tables.get("BATCH_JOB_INSTANCE").columns.get("JOB_NAME").type());
        assertTrue(model.tables.get("BATCH_JOB_EXECUTION").fks.containsKey("JOB_INST_EXEC_FK"));
        assertTrue(
                model.tables
                        .get("sporthub_batch_row_reports")
                        .checks
                        .containsKey("ck_batch_row_outcome"));
    }

    @Test
    void fifteenRequiresOptInAndOriginalFourteenRemainExact() {
        var env = new MockEnvironment();
        assertEquals(14, DevelopmentV13Bootstrap.sources(env).size());
        assertEquals(14, DevelopmentV13Bootstrap.target(env));
        env.withProperty("sporthub.batch.enabled", "true");
        assertEquals(15, DevelopmentV13Bootstrap.target(env));
        var sources = DevelopmentV13Bootstrap.sources(env);
        assertEquals(15, sources.size());
        assertArrayEquals(BatchSchemaVerifier.source(), sources.get(BatchSchemaVerifier.SCRIPT));
        assertEquals(14, DevelopmentV13Bootstrap.sources().size());
    }

    @Test
    void exactHistoryRejectsModifiedMissingDuplicateOrUnknownEvidence() {
        var env = new MockEnvironment().withProperty("sporthub.batch.enabled", "true");
        var sources = DevelopmentV13Bootstrap.sources(env);
        var facts = new ArrayList<SeasonRegistrationCandidate.Applied>();
        int i = 0;
        for (var e : sources.entrySet()) {
            i++;
            facts.add(
                    new SeasonRegistrationCandidate.Applied(
                            i,
                            Integer.toString(i),
                            e.getKey(),
                            MembershipMigrationManifest.checksum(
                                    e.getKey(), new String(e.getValue(), StandardCharsets.UTF_8)),
                            true,
                            "SQL"));
        }
        DevelopmentV13Bootstrap.history(sources, facts);
        BatchSchemaVerifier.history(
                RuntimeMigrationSelection.sources(),
                RuntimeMigrationSelection.repositorySources()
                        .get(TournamentUnrankedSchemaVerifier.SCRIPT),
                facts);
        var bad = new ArrayList<>(facts);
        var last = bad.getLast();
        bad.set(
                14,
                new SeasonRegistrationCandidate.Applied(
                        15, "15", last.script(), last.checksum() + 1, true, "SQL"));
        assertThrows(
                IllegalStateException.class, () -> DevelopmentV13Bootstrap.history(sources, bad));
        assertThrows(
                IllegalStateException.class,
                () -> DevelopmentV13Bootstrap.history(DevelopmentV13Bootstrap.sources(), facts));
        bad.set(
                14,
                new SeasonRegistrationCandidate.Applied(
                        15, "15", "V15__unknown.sql", last.checksum(), true, "SQL"));
        assertThrows(
                IllegalStateException.class, () -> DevelopmentV13Bootstrap.history(sources, bad));
        bad.add(last);
        assertThrows(
                IllegalStateException.class, () -> DevelopmentV13Bootstrap.history(sources, bad));
        var altered = new LinkedHashMap<>(sources);
        altered.put(BatchSchemaVerifier.SCRIPT, new byte[] {1});
        assertThrows(
                IllegalStateException.class, () -> DevelopmentV13Bootstrap.history(altered, facts));
    }

    @Test
    void absentOrWrongEngineFailsClosed() {
        assertThrows(
                IllegalStateException.class, () -> BatchSchemaVerifier.storage(q -> List.of()));
        assertThrows(
                IllegalStateException.class,
                () ->
                        BatchSchemaVerifier.storage(
                                q ->
                                        List.of(
                                                Map.of(
                                                        "ENGINE",
                                                        "MyISAM",
                                                        "TABLE_COLLATION",
                                                        "utf8mb4_0900_ai_ci"))));
    }

    @Test
    void mysqlTableCaseModeIsExplicitAndUnknownModesReject() {
        var windows =
                BatchSchemaVerifier.installedModel(q -> List.of(Map.of("lower_case_tables", 1)));
        assertTrue(windows.tables.containsKey("batch_job_instance"));
        assertEquals(
                "batch_job_instance",
                windows.tables.get("batch_job_execution").fks.get("JOB_INST_EXEC_FK").parent());
        assertThrows(
                IllegalStateException.class,
                () ->
                        BatchSchemaVerifier.installedModel(
                                q -> List.of(Map.of("lower_case_tables", 2))));
    }

    @Test
    void batchColumnsKeysForeignKeysAndChecksAreVerifiedNotOnlyTablePresence() {
        var expected =
                TournamentUnrankedSchemaVerifier.model(
                        RuntimeMigrationSelection.sources(),
                        RuntimeMigrationSelection.repositorySources()
                                .get(TournamentUnrankedSchemaVerifier.SCRIPT));
        BatchSchemaVerifier.extend(expected, q -> List.of(Map.of("lower_case_tables", 0)));
        var fixture = new TournamentResultSchemaVerifierTest.Fixture(expected);
        fixture.verify();
        fixture.facts.get("COLUMNS").stream()
                .filter(r -> "PARAMETER_VALUE".equals(r.get("COLUMN_NAME")))
                .findFirst()
                .orElseThrow()
                .put("COLUMN_TYPE", "varchar(100)");
        assertThrows(IllegalStateException.class, fixture::verify);
        for (String group : List.of("STATISTICS", "KEY_COLUMN_USAGE", "TABLE_CONSTRAINTS")) {
            var altered = new TournamentResultSchemaVerifierTest.Fixture(expected);
            var row =
                    altered.facts.get(group).stream()
                            .filter(
                                    r ->
                                            r.get("TABLE_NAME").toString().startsWith("BATCH_")
                                                    || r.get("TABLE_NAME")
                                                            .equals("sporthub_batch_row_reports"))
                            .findFirst()
                            .orElseThrow();
            altered.facts.get(group).remove(row);
            assertThrows(IllegalStateException.class, altered::verify, group);
        }
    }
}
