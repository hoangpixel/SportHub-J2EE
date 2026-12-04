package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.Pattern;
import org.flywaydb.core.api.configuration.ClassicConfiguration;
import org.flywaydb.core.internal.parser.ParsingContext;
import org.flywaydb.database.mysql.MySQLParser;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TournamentMatchResultCandidateTest {
    static final Path ROOT = Path.of("..");
    static final Path CANDIDATE =
            ROOT.resolve(
                    "docs/database/drafts/tournament-results/V11__tournament_match_results.READY-FOR-REVIEW.sql");
    static final String SHA = "9650cc6acc06f60ad80a86f6f6069b2b77775b87160fff63552167eade3bfbf5";

    static String source() throws Exception {
        return Files.readString(CANDIDATE);
    }

    static String hash(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    static List<String> names(String sql, String prefix) {
        return Pattern.compile("(?m)^" + prefix + " (\\w+)")
                .matcher(sql)
                .results()
                .map(m -> m.group(1))
                .toList();
    }

    static void verify(byte[] bytes) throws Exception {
        String s = new String(bytes, StandardCharsets.UTF_8);
        assertFalse(s.contains("\r"));
        assertFalse(s.startsWith("\ufeff"));
        assertTrue(s.endsWith("\n"));
        assertEquals(
                List.of(
                        "tournament_match_states",
                        "tournament_fair_play_reports",
                        "tournament_fair_play_receipts",
                        "tournament_match_commands",
                        "tournament_match_actual_players",
                        "tournament_match_participant_links",
                        "tournament_match_qualifications",
                        "tournament_match_progressions",
                        "tournament_match_receipts"),
                names(s, "CREATE TABLE"));
        assertEquals(
                List.of(
                        "tr_fair_play_report_insert",
                        "tr_fair_play_receipt_insert",
                        "tr_fair_play_report_no_update",
                        "tr_fair_play_report_no_delete",
                        "tr_fair_play_receipt_no_update",
                        "tr_fair_play_receipt_no_delete",
                        "tr_result_state_insert",
                        "tr_result_command_insert",
                        "tr_result_actual_insert",
                        "tr_result_link_insert",
                        "tr_result_qualification_insert",
                        "tr_result_effect_insert",
                        "tr_result_match_guard",
                        "tr_result_state_update",
                        "tr_result_receipt_insert",
                        "tr_result_participant_insert",
                        "tr_result_state_no_delete",
                        "tr_result_command_no_update",
                        "tr_result_command_no_delete",
                        "tr_result_actual_no_update",
                        "tr_result_actual_no_delete",
                        "tr_result_link_no_update",
                        "tr_result_link_no_delete",
                        "tr_result_qualification_no_update",
                        "tr_result_qualification_no_delete",
                        "tr_result_effect_no_update",
                        "tr_result_effect_no_delete",
                        "tr_result_receipt_no_update",
                        "tr_result_receipt_no_delete",
                        "tr_result_participant_no_update",
                        "tr_result_participant_no_delete"),
                names(s, "CREATE TRIGGER"));
        assertEquals(
                new HashSet<>(names(s, "CREATE TRIGGER")).size(),
                names(s, "CREATE TRIGGER").size());
        assertTrue(
                s.indexOf("CREATE TRIGGER tr_result_match_guard")
                        < s.indexOf("DROP TRIGGER tr_start_match_guard;"));
        assertTrue(s.stripTrailing().endsWith("DROP TRIGGER tr_start_match_guard;"));
        assertEquals(SHA, hash(bytes));
    }

    @Test
    void exactCanonicalCandidate() throws Exception {
        verify(Files.readAllBytes(CANDIDATE));
    }

    @Test
    void mysqlParserConsumesCompleteStatementsWithoutDatabase() throws Exception {
        var c = new ClassicConfiguration();
        c.setPlaceholderReplacement(false);
        var sql = source();
        int count = 0;
        try (var it =
                new MySQLParser(c, new ParsingContext())
                        .parse(
                                MembershipMigrationManifest.resource(
                                        "V11__tournament_match_results.sql", sql))) {
            while (it.hasNext()) {
                String statement = it.next().getSql();
                assertFalse(statement.contains("DELIMITER"));
                assertFalse(statement.isBlank());
                count++;
            }
        }
        assertEquals(45, count);
    }

    @Test
    void driftCrLfBomMissingDuplicateAlteredTriggerAndOrderingReject() throws Exception {
        String s = source();
        for (String bad :
                List.of(
                        s + "-- drift\n",
                        s.replace("\n", "\r\n"),
                        "\ufeff" + s,
                        s.replace(
                                "CREATE TRIGGER tr_result_actual_insert",
                                "CREATE TRIGGER tr_result_actual_missing"),
                        s.replace("tr_result_link_insert", "tr_result_actual_insert"),
                        s.replace(
                                "NEW.home_score=NEW.away_score", "NEW.home_score<>NEW.away_score"),
                        "DROP TRIGGER tr_start_match_guard;\n"
                                + s.replace("DROP TRIGGER tr_start_match_guard;", "")))
            assertThrows(AssertionError.class, () -> verify(bad.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void originalStartScopeAndDestinationUniquenessAreExplicit() throws Exception {
        String s = source();
        for (String required :
                List.of(
                        "uk_result_start_scope",
                        "fk_result_state_start",
                        "fk_result_state_fixture",
                        "PRIMARY KEY(tournament_id,destination_fixture,slot)",
                        "REFERENCES tournament_start_sources(tournament_id,fixture_number,slot)",
                        "uk_result_expected_version(match_id,expected_version)",
                        "uk_result_new_version(match_id,resulting_version)",
                        "fk_result_state_command")) assertTrue(s.contains(required), required);
    }

    @Test
    void groupDrawAndKnockoutWinnerConstraintsAreFailClosed() throws Exception {
        String s = source();
        for (String required :
                List.of(
                        "home_score=away_score AND winner_entry_id IS NULL",
                        "winner_entry_id=team1_entry_id",
                        "winner_entry_id=team2_entry_id",
                        "f.stage='GROUP' AND f.group_number IS NOT NULL AND f.third_place=0",
                        "V11 DRAW requires original GROUP fixture",
                        "THEN 'DRAW'",
                        "p.rating_after<>p.rating_before+p.rating_change"))
            assertTrue(s.contains(required), required);
        assertFalse(s.contains("UPDATE user_sport_ranks"));
        assertFalse(s.contains("INSERT INTO matches"));
    }

    @Test
    void selectedPlayersReferenceOriginalRosterAndExistingHistory() throws Exception {
        String s = source();
        for (String required :
                List.of(
                        "PRIMARY KEY(command_id,user_id)",
                        "REFERENCES tournament_approved_players(request_id,user_id)",
                        "h.capture_state='FROZEN'",
                        "p.membership_generation>0",
                        "p.enrollment_id IS NOT NULL",
                        "p.sport_id=c.sport_id",
                        "p.season_id=c.season_id",
                        "REFERENCES match_participants(id,match_id,user_id,tournament_team_id)",
                        "V11 incomplete settlement history or progression receipt"))
            assertTrue(s.contains(required), required);
        assertFalse(s.contains("INSERT INTO tournament_match_actual_players"));
        assertTrue(s.contains("match_id=OLD.match_id OR match_id=NEW.match_id"));
    }

    @Test
    void receiptAndAllEvidenceAreAppendOnly() throws Exception {
        String s = source();
        for (String prefix :
                List.of("command", "actual", "link", "qualification", "effect", "receipt"))
            for (String event : List.of("update", "delete"))
                assertTrue(s.contains("CREATE TRIGGER tr_result_" + prefix + "_no_" + event));
        assertTrue(s.contains("V11 receipt requires finalized ordered state"));
        assertTrue(s.contains("$.generationFingerprint"));
        assertTrue(s.contains("receipt_fingerprint"));
    }

    @Test
    void lifecycleGuardDoesNotUseClientSessionBypass() throws Exception {
        String s = source();
        for (String required :
                List.of(
                        "V11 immutable START topology",
                        "V11 prepared versioned command required",
                        "V11 START provenance is immutable",
                        "NEW.status='COMPLETED'",
                        "NEW.status='IN_PROGRESS'",
                        "m.status='CREATED'",
                        "V11 only derived assignment changes entries"))
            assertTrue(s.contains(required), required);
        assertFalse(s.contains("@"));
        assertFalse(s.contains("DISABLE"));
        assertFalse(s.contains("DROP TABLE"));
        assertEquals(List.of("tr_start_match_guard"), names(s, "DROP TRIGGER"));
    }

    @Test
    void completeRuntimeOneThroughTenSourceBytesPreserved() throws Exception {
        Map<String, String> pins =
                Map.ofEntries(
                        Map.entry(
                                "sporthub-api/src/main/resources/db/migration/V10__tournament_start.sql",
                                "96ef6e4d811974c5de0a58ea20447f32b737b4a529ef1d4a4b9fbb1cf13f1503"),
                        Map.entry(
                                "sporthub-api/src/main/resources/db/migration/V8__season_enrollment_workflow.sql",
                                "b2121ac10b673d9b01f411c08c1d02b5a07673df78d12edd5f7c80752fc402d2"),
                        Map.entry(
                                "sporthub-api/src/main/resources/db/migration/V9__registration_approval_workflow.sql",
                                "aa08a7e790ea90dd7f734f33d5aa27491dde16674ea7961733e765929700a051"),
                        Map.entry(
                                "sporthub-api/src/main/resources/db/migration/V1__core_schema.sql",
                                "4fab3c5795909fde576d00e75f5d48a3807cf56daa69ae91b5c3d75714eb63b0"),
                        Map.entry(
                                "sporthub-api/src/main/resources/db/migration/V2__password_reset.sql",
                                "055d560069d87927fd0b9be650e6f4d5d1fa7b33a131aa01007443361a6353a5"),
                        Map.entry(
                                "sporthub-api/src/main/resources/db/migration/V3__venue_court_schedule.sql",
                                "5ff33244dc2799703dd01dff44e4f676b06f90fabba6bd7b8d606e81d69f4d4e"),
                        Map.entry(
                                "sporthub-api/src/main/resources/db/migration/V4__court_reservations.sql",
                                "502754de8c7fa45eb5bac3af539dc799ed3a293bd478681f31a1aa8bb62ee6fc"),
                        Map.entry(
                                "sporthub-api/src/main/resources/db/migration/V5__team_membership.sql",
                                "03f858bf51add8f645370f9442f5e60150b4df230fa80191d7fa08734813b1e4"),
                        Map.entry(
                                "sporthub-api/src/main/resources/db/migration/V6__tournament_management.sql",
                                "61ea3711ac93b795bf5f0531fd2491ff5257d69ad11b8e24bd1a9e1f8b32adfa"),
                        Map.entry(
                                "sporthub-api/src/main/resources/db/migration/V7__tournament_default_courts.sql",
                                "1c1705bd02979025b95999de9a93a978d6e2acbfbbbd7b629c8c738c9f2dc2de"));
        assertEquals(10, pins.size());
        for (var e : pins.entrySet())
            assertEquals(
                    e.getValue(), hash(Files.readAllBytes(ROOT.resolve(e.getKey()))), e.getKey());
        assertArrayEquals(
                Files.readAllBytes(CANDIDATE),
                Files.readAllBytes(
                        ROOT.resolve(
                                "sporthub-api/src/main/resources/db/migration/V11__tournament_match_results.sql")));
        var configuration = new org.flywaydb.core.api.configuration.FluentConfiguration();
        RuntimeMigrationSelection.customize(
                new org.springframework.mock.env.MockEnvironment(), configuration);
        assertNull(
                configuration
                        .getResourceProvider()
                        .getResource("V11__tournament_match_results.sql"));
    }

    @Test
    void compositeReferencesUseActualExistingCandidateKeys() throws Exception {
        String v9 =
                Files.readString(
                        ROOT.resolve(
                                "sporthub-api/src/main/resources/db/migration/V9__registration_approval_workflow.sql"));
        String v10 =
                Files.readString(
                        ROOT.resolve(
                                "sporthub-api/src/main/resources/db/migration/V10__tournament_start.sql"));
        assertTrue(v9.contains("PRIMARY KEY (request_id,user_id)"));
        assertTrue(v10.contains("PRIMARY KEY (tournament_id,fixture_number,slot)"));
        assertTrue(v10.contains("source_round<round_number"));
        assertTrue(source().contains("x.source_fixture=c.fixture_number"));
        assertTrue(source().contains("NEW.entry_id=m.winner_tournament_team_id"));
        assertTrue(source().contains("x.kind='Loser'"));
    }
}
