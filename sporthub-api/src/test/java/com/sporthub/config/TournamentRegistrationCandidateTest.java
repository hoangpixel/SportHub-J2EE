package com.sporthub.config;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class TournamentRegistrationCandidateTest {
    static byte[] candidate() throws Exception {
        return Files.readAllBytes(
                Path.of(
                        "../docs/database/drafts/tournament-registration/V9__tournament_registration.READY-FOR-REVIEW.sql"));
    }

    static Map<String, byte[]> inventory() throws Exception {
        var sources = new TreeMap<String, byte[]>();
        SeasonCompatibilityCandidate.baseline()
                .forEach((name, sql) -> sources.put(name, sql.getBytes(StandardCharsets.UTF_8)));
        sources.put(
                SeasonCompatibilityCandidate.SCRIPT, SeasonCompatibilityCandidateTest.candidate());
        sources.put(TournamentRegistrationCandidate.SCRIPT, candidate());
        return sources;
    }

    static List<SeasonCompatibilityCandidate.Applied> history(int count) throws Exception {
        var rows = new ArrayList<SeasonCompatibilityCandidate.Applied>();
        int rank = 0;
        for (var source : TournamentRegistrationCandidate.inventory(inventory()).entrySet()) {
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

    static byte[] render(List<TournamentRegistrationCandidate.Statement> statements) {
        var text = new StringBuilder();
        for (var s : statements)
            text.append(
                    s.kind().equals("CREATE TRIGGER")
                            ? "DELIMITER $$\n" + s.sql() + "$$\nDELIMITER ;\n"
                            : s.sql() + ";\n");
        return text.toString().getBytes(StandardCharsets.UTF_8);
    }

    static void rejected(String expected, byte[] bytes) {
        assertEquals(
                expected,
                assertThrows(
                                IllegalStateException.class,
                                () -> TournamentRegistrationCandidate.schema(bytes))
                        .getMessage());
    }

    @Test
    void canonicalCandidateHasExactlyThreeTablesThreeParentAltersNineOrderedTriggers()
            throws Exception {
        var bytes = candidate();
        var schema = TournamentRegistrationCandidate.schema(bytes);
        assertEquals(
                TournamentRegistrationCandidate.SHA256, MembershipMigrationManifest.sha(bytes));
        assertEquals(15, schema.statements().size());
        for (String kind : List.of("CREATE TABLE", "ALTER TABLE", "CREATE TRIGGER"))
            assertEquals(
                    kind.equals("CREATE TRIGGER") ? 9 : 3,
                    schema.statements().stream().filter(s -> kind.equals(s.kind())).count());
        assertEquals(
                Set.of(
                        "tournament_roster_submissions",
                        "tournament_team_members",
                        "tournament_registration_audits"),
                schema.columns().keySet());
        assertEquals(9, schema.foreignKeys().size());
        assertThrows(UnsupportedOperationException.class, () -> schema.statements().clear());
        assertThrows(
                UnsupportedOperationException.class,
                () -> schema.columns().get("tournament_team_members").clear());
        assertTrue(
                Files.readString(
                                Path.of(
                                        "../docs/database/drafts/tournament-registration/.gitattributes"))
                        .contains("V9__tournament_registration.READY-FOR-REVIEW.sql text eol=lf"));
    }

    @Test
    void canonicalLfBomFinalNewlineAndSqlFingerprintDriftFailClosed() throws Exception {
        String sql = new String(candidate(), StandardCharsets.UTF_8);
        for (String bad :
                List.of(
                        "\uFEFF" + sql,
                        sql.replace("\n", "\r\n"),
                        sql.replaceFirst("\n", "\r\n"),
                        sql.stripTrailing()))
            rejected("V9_CANONICAL_LF_REQUIRED", bad.getBytes(StandardCharsets.UTF_8));
        for (String bad :
                List.of(
                        sql.replace("expected_member_count > 0", "expected_member_count >= 0"),
                        sql.replace("reason IS NULL)", "reason IS NULL OR reason = 'override')"),
                        sql.replace(
                                "tm.accepted_by_user_id = tm.user_id",
                                "tm.accepted_by_user_id > 0")))
            rejected("V9_SOURCE_SHA256_MISMATCH", bad.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void missingDuplicateReorderedAndUnknownObjectsAreRejectedStructurally() throws Exception {
        var original = TournamentRegistrationCandidate.schema(candidate()).statements();
        var missing = new ArrayList<>(original);
        missing.removeLast();
        rejected("V9_EXACT_OBJECT_COUNT_REQUIRED", render(missing));
        var duplicate = new ArrayList<>(original);
        duplicate.set(2, original.get(1));
        rejected("V9_DUPLICATE_OBJECT", render(duplicate));
        var reordered = new ArrayList<>(original);
        Collections.swap(reordered, 3, 4);
        rejected("V9_OBJECT_ORDER_REJECTED", render(reordered));
        var unknown = new ArrayList<>(original);
        unknown.set(
                2,
                new TournamentRegistrationCandidate.Statement(
                        "DROP TABLE", "teams", "teams", "DROP TABLE teams"));
        rejected("V9_UNEXPECTED_OBJECT", render(unknown));
        var extra = new ArrayList<>(original);
        extra.add(original.getLast());
        rejected("V9_EXACT_OBJECT_COUNT_REQUIRED", render(extra));
    }

    @Test
    void duplicateColumnsWrongTriggerTargetOrderAndDelimiterAreRejected() throws Exception {
        String sql = new String(candidate(), StandardCharsets.UTF_8);
        rejected(
                "V9_DUPLICATE_COLUMN",
                sql.replace(
                                "    sport_id BIGINT NOT NULL,",
                                "    sport_id BIGINT NOT NULL,\n    sport_id BIGINT NOT NULL,")
                        .getBytes(StandardCharsets.UTF_8));
        rejected(
                "V9_TRIGGER_SCOPE_REJECTED",
                sql.replace(
                                "BEFORE INSERT ON tournament_team_members",
                                "BEFORE INSERT ON team_members")
                        .getBytes(StandardCharsets.UTF_8));
        rejected(
                "V9_TRIGGER_ORDER_REJECTED",
                sql.replace(
                                "FOLLOWS tr_roster_member_insert",
                                "FOLLOWS tr_roster_submission_insert")
                        .getBytes(StandardCharsets.UTF_8));
        rejected(
                "V9_UNSUPPORTED_DELIMITER",
                sql.replace("DELIMITER $$", "DELIMITER //").getBytes(StandardCharsets.UTF_8));
        rejected(
                "V9_DELIMITER_INSIDE_STATEMENT",
                sql.replace("END$$\nDELIMITER ;", "END\nDELIMITER ;")
                        .getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void exactInventoryPreservesV8AndRejectsMissingUnknownOrDriftedPrefix() throws Exception {
        assertEquals(9, TournamentRegistrationCandidate.inventory(inventory()).size());
        var missing = inventory();
        missing.remove(SeasonCompatibilityCandidate.SCRIPT);
        assertThrows(
                IllegalStateException.class,
                () -> TournamentRegistrationCandidate.inventory(missing));
        var unknown = inventory();
        unknown.put("V10__unexpected.sql", new byte[0]);
        assertThrows(
                IllegalStateException.class,
                () -> TournamentRegistrationCandidate.inventory(unknown));
        for (String script : inventory().keySet()) {
            var changed = inventory();
            changed.put(
                    script,
                    (new String(changed.get(script), StandardCharsets.UTF_8) + "-- changed\n")
                            .getBytes(StandardCharsets.UTF_8));
            assertThrows(
                    IllegalStateException.class,
                    () -> TournamentRegistrationCandidate.inventory(changed),
                    script);
        }
        for (String script :
                List.of(RuntimeMigrationManifest.SCRIPT, TournamentLocationCandidate.SCRIPT)) {
            var policy = inventory();
            policy.put(
                    script,
                    new String(policy.get(script), StandardCharsets.UTF_8)
                            .replace("\r\n", "\n")
                            .replace("\n", "\r\n")
                            .getBytes(StandardCharsets.UTF_8));
            assertEquals(
                    9,
                    TournamentRegistrationCandidate.inventory(policy).size(),
                    "Existing V6/V7 normalization policy");
        }
        var strict = inventory();
        strict.put(
                SeasonCompatibilityCandidate.SCRIPT,
                new String(strict.get(SeasonCompatibilityCandidate.SCRIPT), StandardCharsets.UTF_8)
                        .replace("\n", "\r\n")
                        .getBytes(StandardCharsets.UTF_8));
        assertThrows(
                IllegalStateException.class,
                () -> TournamentRegistrationCandidate.inventory(strict));
    }

    @Test
    void onlyExactOrderedSuccessfulV8OrV9HistoryFactsAreRecognized() throws Exception {
        var sources = inventory();
        assertEquals(
                TournamentRegistrationCandidate.History.REVIEWED_V8,
                TournamentRegistrationCandidate.history(sources, history(8)));
        assertEquals(
                TournamentRegistrationCandidate.History.REVIEWED_V9,
                TournamentRegistrationCandidate.history(sources, history(9)));
        assertThrows(
                IllegalStateException.class,
                () -> TournamentRegistrationCandidate.history(sources, history(7)));
        assertThrows(
                IllegalStateException.class,
                () -> TournamentRegistrationCandidate.history(sources, List.of()));
        var extra = history(9);
        extra.add(
                new SeasonCompatibilityCandidate.Applied(
                        10, "10", "V10__unknown.sql", 0, true, "SQL"));
        assertThrows(
                IllegalStateException.class,
                () -> TournamentRegistrationCandidate.history(sources, extra));
        var reversed = history(9);
        Collections.swap(reversed, 0, 1);
        assertThrows(
                IllegalStateException.class,
                () -> TournamentRegistrationCandidate.history(sources, reversed));
    }

    @Test
    void alteredHistoryChecksumScriptVersionRankTypeAndFailureCannotAuthorizeAnything()
            throws Exception {
        var sources = inventory();
        var original = history(9);
        var last = original.getLast();
        for (var changed :
                List.of(
                        new SeasonCompatibilityCandidate.Applied(
                                9, "9", last.script(), 0, true, "SQL"),
                        new SeasonCompatibilityCandidate.Applied(
                                9, "9", last.script(), last.checksum(), false, "SQL"),
                        new SeasonCompatibilityCandidate.Applied(
                                8, "9", last.script(), last.checksum(), true, "SQL"),
                        new SeasonCompatibilityCandidate.Applied(
                                9, "09", last.script(), last.checksum(), true, "SQL"),
                        new SeasonCompatibilityCandidate.Applied(
                                9,
                                "9",
                                "V9__match_season_provenance.sql",
                                last.checksum(),
                                true,
                                "SQL"),
                        new SeasonCompatibilityCandidate.Applied(
                                9, "9", last.script(), last.checksum(), true, "BASELINE"))) {
            var rows = new ArrayList<>(original);
            rows.set(8, changed);
            assertThrows(
                    IllegalStateException.class,
                    () -> TournamentRegistrationCandidate.history(sources, rows));
        }
        var prefixDrift = new ArrayList<>(original);
        prefixDrift.set(
                4,
                new SeasonCompatibilityCandidate.Applied(
                        5, "5", "V5__team_membership.sql", 0, true, "SQL"));
        assertThrows(
                IllegalStateException.class,
                () -> TournamentRegistrationCandidate.history(sources, prefixDrift));
    }

    @Test
    void promotedRuntimeKeepsBothHistoricalCandidatesRejectedAndDefaultSubsetGuarded()
            throws Exception {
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
                SeasonCompatibilityCandidate.baseline().keySet(),
                selected.getResourceProvider().getResources("V", new String[] {".sql"}).stream()
                        .map(org.flywaydb.core.api.resource.LoadableResource::getFilename)
                        .collect(java.util.stream.Collectors.toSet()));
        var proposed = new TreeMap<>(TournamentRegistrationCandidate.inventory(inventory()));
        assertThrows(
                IllegalStateException.class,
                () -> RuntimeMigrationManifest.requireSources(proposed));
        assertThrows(
                IllegalStateException.class,
                () ->
                        RuntimeMigrationManifest.through(
                                new org.springframework.mock.env.MockEnvironment(), 9));
    }
}
