package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class SeasonCompatibilityCandidateTest {
    static byte[] candidate() throws Exception {
        return Files.readAllBytes(
                Path.of(
                        "../docs/database/drafts/tournament-registration/V8__season_compatibility.READY-FOR-REVIEW.sql"));
    }

    static Map<String, byte[]> inventory() throws Exception {
        var result = new TreeMap<String, byte[]>();
        SeasonCompatibilityCandidate.baseline()
                .forEach((name, sql) -> result.put(name, sql.getBytes(StandardCharsets.UTF_8)));
        result.put(SeasonCompatibilityCandidate.SCRIPT, candidate());
        return result;
    }

    static List<SeasonCompatibilityCandidate.Applied> history(int count) throws Exception {
        var rows = new ArrayList<SeasonCompatibilityCandidate.Applied>();
        int rank = 0;
        for (var source : SeasonCompatibilityCandidate.inventory(inventory()).entrySet()) {
            if (rank == count) break;
            rank++;
            rows.add(
                    new SeasonCompatibilityCandidate.Applied(
                            rank,
                            "" + rank,
                            source.getKey(),
                            MembershipMigrationManifest.checksum(
                                    source.getKey(), source.getValue()),
                            true,
                            "SQL"));
        }
        return rows;
    }

    @Test
    void canonicalLfCandidateHasOnlyOneTableAndReviewedIntegrity() throws Exception {
        byte[] bytes = candidate();
        String sql = new String(bytes, StandardCharsets.UTF_8);
        assertEquals(SeasonCompatibilityCandidate.SHA256, MembershipMigrationManifest.sha(bytes));
        var shape = SeasonCompatibilityCandidate.schema(bytes);
        assertEquals(16, shape.size());
        assertEquals(
                new SeasonCompatibilityCandidate.Column("BIGINT", true, true),
                shape.get("occupied_sport_id"));
        assertEquals(
                new SeasonCompatibilityCandidate.Column("VARCHAR(30)", false, false),
                shape.get("status"));
        assertThrows(UnsupportedOperationException.class, () -> shape.clear());
        String statements = sql.replaceAll("(?m)^--[^\\n]*", "");
        assertEquals(1, statements.split("CREATE TABLE ", -1).length - 1);
        assertEquals(1, statements.split("CREATE TRIGGER ", -1).length - 1);
        for (String forbidden :
                List.of(
                        "ALTER TABLE",
                        "INSERT INTO",
                        "CREATE PROCEDURE",
                        "CREATE VIEW",
                        "CREATE DATABASE",
                        "user_season_enrollments",
                        "tournament_team_members")) assertFalse(statements.contains(forbidden));
        for (String contract :
                List.of(
                        "uk_rank_season_identity",
                        "uk_rank_season_number",
                        "uk_rank_season_occupied",
                        "idx_rank_season_window",
                        "fk_rank_season_sport",
                        "ON UPDATE RESTRICT ON DELETE RESTRICT",
                        "ck_rank_season_period",
                        "ck_rank_season_number",
                        "ck_rank_season_version",
                        "ck_rank_season_sequence",
                        "ck_rank_season_ratio",
                        "ck_rank_season_status",
                        "ck_rank_season_activation",
                        "ck_rank_season_closed",
                        "ck_rank_season_voided",
                        "THEN sport_id ELSE NULL END) VIRTUAL",
                        "NEW.version = OLD.version + 1"))
            assertTrue(sql.contains(contract), contract);
    }

    @Test
    void crlfBomMixedEndingsAndSqlDriftFailClosed() throws Exception {
        String sql = new String(candidate(), StandardCharsets.UTF_8);
        for (String changed :
                List.of(
                        sql.replace("\n", "\r\n"),
                        "\uFEFF" + sql,
                        sql.replaceFirst("\n", "\r\n"),
                        sql.replace("reset_ratio = 0.50", "reset_ratio = 0.25"),
                        sql.replace("UNIQUE (occupied_sport_id)", "UNIQUE (sport_id)"),
                        sql.replace("REFERENCES sports(id)", "REFERENCES users(id)"),
                        sql + "SELECT 1;\n",
                        sql.stripTrailing()))
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            SeasonCompatibilityCandidate.schema(
                                    changed.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void inventoryRejectsMissingUnknownAndModifiedBaseline() throws Exception {
        var missing = inventory();
        missing.remove(SeasonCompatibilityCandidate.SCRIPT);
        assertThrows(
                IllegalStateException.class, () -> SeasonCompatibilityCandidate.inventory(missing));
        var unknown = inventory();
        unknown.put("V9__unexpected.sql", new byte[0]);
        assertThrows(
                IllegalStateException.class, () -> SeasonCompatibilityCandidate.inventory(unknown));
        var renamed = inventory();
        renamed.put(
                "V8__season_results_and_terminal_audits.sql",
                renamed.remove(SeasonCompatibilityCandidate.SCRIPT));
        assertThrows(
                IllegalStateException.class, () -> SeasonCompatibilityCandidate.inventory(renamed));
        for (String name : SeasonCompatibilityCandidate.baseline().keySet()) {
            var changed = inventory();
            changed.put(
                    name,
                    (new String(changed.get(name), StandardCharsets.UTF_8) + "-- drift")
                            .getBytes(StandardCharsets.UTF_8));
            assertThrows(
                    IllegalStateException.class,
                    () -> SeasonCompatibilityCandidate.inventory(changed),
                    name);
        }
    }

    @Test
    void onlyExactSuccessfulV7AndV8HistoryIsRecognizedNotPermissionToMigrate() throws Exception {
        var sources = inventory();
        assertEquals(
                SeasonCompatibilityCandidate.History.REVIEWED_V7,
                SeasonCompatibilityCandidate.history(sources, history(7)));
        assertEquals(
                SeasonCompatibilityCandidate.History.REVIEWED_V8,
                SeasonCompatibilityCandidate.history(sources, history(8)));
        assertThrows(
                IllegalStateException.class,
                () -> SeasonCompatibilityCandidate.history(sources, List.of()));
        assertThrows(
                IllegalStateException.class,
                () -> SeasonCompatibilityCandidate.history(sources, history(6)));
        var extra = history(8);
        extra.add(
                new SeasonCompatibilityCandidate.Applied(
                        9, "9", "V9__unapproved.sql", 0, true, "SQL"));
        assertThrows(
                IllegalStateException.class,
                () -> SeasonCompatibilityCandidate.history(sources, extra));
    }

    @Test
    void checksumOrderRankTypeVersionAndStatusDriftAreRejected() throws Exception {
        var sources = inventory();
        var original = history(8);
        var last = original.getLast();
        for (var bad :
                List.of(
                        new SeasonCompatibilityCandidate.Applied(
                                8, "8", last.script(), last.checksum() + 1, true, "SQL"),
                        new SeasonCompatibilityCandidate.Applied(
                                8, "8", last.script(), last.checksum(), false, "SQL"),
                        new SeasonCompatibilityCandidate.Applied(
                                9, "8", last.script(), last.checksum(), true, "SQL"),
                        new SeasonCompatibilityCandidate.Applied(
                                8, "08", last.script(), last.checksum(), true, "SQL"),
                        new SeasonCompatibilityCandidate.Applied(
                                8, "8", last.script(), last.checksum(), true, "BASELINE"))) {
            var rows = new ArrayList<>(original);
            rows.set(7, bad);
            assertThrows(
                    IllegalStateException.class,
                    () -> SeasonCompatibilityCandidate.history(sources, rows));
        }
        Collections.swap(original, 0, 1);
        assertThrows(
                IllegalStateException.class,
                () -> SeasonCompatibilityCandidate.history(sources, original));
    }

    @Test
    void promotedRuntimeInventoryKeepsHistoricalCandidateRejectedAndDefaultSubsetGuarded()
            throws Exception {
        var baseline = SeasonCompatibilityCandidate.baseline();
        var approved = RuntimeMigrationSelection.repositorySources();
        try (var files = Files.list(Path.of("src/main/resources/db/migration"))) {
            var expected = new TreeSet<>(approved.keySet());
            expected.add(".gitattributes");
            assertEquals(
                    expected, new TreeSet<>(files.map(p -> p.getFileName().toString()).toList()));
        }
        var selected = new org.flywaydb.core.api.configuration.FluentConfiguration();
        RuntimeMigrationSelection.customize(
                new org.springframework.mock.env.MockEnvironment(), selected);
        assertEquals(
                baseline.keySet(),
                selected.getResourceProvider().getResources("V", new String[] {".sql"}).stream()
                        .map(org.flywaydb.core.api.resource.LoadableResource::getFilename)
                        .collect(java.util.stream.Collectors.toSet()));
        var proposed = new TreeMap<>(SeasonCompatibilityCandidate.inventory(inventory()));
        assertThrows(
                IllegalStateException.class,
                () -> RuntimeMigrationManifest.requireSources(proposed));
        assertThrows(
                IllegalStateException.class,
                () ->
                        RuntimeMigrationManifest.through(
                                new org.springframework.mock.env.MockEnvironment(), 8));
        assertTrue(
                Files.readString(Path.of("../.gitattributes"))
                        .contains(
                                "/docs/database/drafts/tournament-registration/V8__season_compatibility.READY-FOR-REVIEW.sql text eol=lf"));
    }
}
