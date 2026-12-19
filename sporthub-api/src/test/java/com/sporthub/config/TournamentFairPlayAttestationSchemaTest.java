package com.sporthub.config;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TournamentFairPlayAttestationSchemaTest {
    String sql() throws Exception {
        return TournamentMatchResultCandidateTest.source();
    }

    TournamentResultSchemaVerifierTest.Fixture fixture() throws Exception {
        return new TournamentResultSchemaVerifierTest.Fixture();
    }

    @Test
    void bothTotalsRequiredWithExplicitZeroAndNoAutomaticDefault() throws Exception {
        var f = fixture();
        var report = f.expected.model.tables.get("tournament_fair_play_reports");
        for (String col : List.of("home_fair_play", "away_fair_play")) {
            var c = report.columns.get(col);
            assertFalse(c.nullable());
            assertNull(c.defaultValue());
            assertEquals("int", c.type());
        }
        assertTrue(report.checks.get("ck_fair_play_values").contains("home_fair_play<=0"));
        assertTrue(report.checks.get("ck_fair_play_values").contains("away_fair_play<=0"));
        assertFalse(sql().contains("yellow"));
        assertFalse(sql().contains("red_card"));
    }

    @Test
    void sourceHasOneFinalReportAndDistinctCommandAndImmutableReceipt() throws Exception {
        var f = fixture();
        var report = f.expected.model.tables.get("tournament_fair_play_reports");
        assertEquals(List.of("command_id"), report.keys.get("PRIMARY").columns());
        assertTrue(report.keys.get("uk_fair_play_final_match").unique());
        assertEquals(List.of("match_id"), report.keys.get("uk_fair_play_final_match").columns());
        assertTrue(sql().contains("V11 distinct attestation command identity required"));
        assertTrue(
                sql().contains(
                                "JOIN tournament_fair_play_receipts r ON r.command_id=p.command_id AND r.match_id=p.match_id"));
        for (String name :
                List.of(
                        "tr_fair_play_report_no_update",
                        "tr_fair_play_report_no_delete",
                        "tr_fair_play_receipt_no_update",
                        "tr_fair_play_receipt_no_delete"))
            assertTrue(f.expected.newTriggers.contains(name));
    }

    @Test
    void persistedScopeAndCurrentGrantAreMandatorySourcePredicates() throws Exception {
        String s = sql();
        for (String term :
                List.of(
                        "p.code='MANAGE_MATCHES'",
                        "BINARY u.status='ACTIVE'",
                        "rp.permission_id",
                        "ur.role_id",
                        "s.version=NEW.expected_match_version",
                        "m.tournament_team1_id=NEW.team1_entry_id",
                        "m.tournament_team2_id=NEW.team2_entry_id",
                        "s.generation_fingerprint=NEW.generation_fingerprint",
                        "m.status='IN_PROGRESS'",
                        "m.policy_id='RANK_SEASON_MATCH_V1'",
                        "c.operation='START'",
                        "SET NEW.finalized_at=UTC_TIMESTAMP(6)",
                        "SET NEW.request_fingerprint=UPPER(SHA2(CONCAT(",
                        "SET NEW.audit_fingerprint=UPPER(SHA2(CONCAT("))
            assertTrue(s.contains(term), term);
        var f = fixture();
        assertEquals(
                "tournament_match_states",
                f.expected
                        .model
                        .tables
                        .get("tournament_fair_play_reports")
                        .fks
                        .get("fk_fair_play_state")
                        .parent());
        assertEquals(
                "tournament_fair_play_reports",
                f.expected
                        .model
                        .tables
                        .get("tournament_match_commands")
                        .fks
                        .get("fk_result_fair_play_report")
                        .parent());
        assertTrue(
                s.contains(
                        "p.home_fair_play=NEW.home_fair_play AND p.away_fair_play=NEW.away_fair_play"));
    }

    @Test
    void missingUniqueFkCheckAndWrongProvenanceMetadataFailClosed() throws Exception {
        for (String category : List.of("STATISTICS", "KEY_COLUMN_USAGE", "TABLE_CONSTRAINTS")) {
            var f = fixture();
            assertTrue(
                    f.facts
                            .get(category)
                            .removeIf(
                                    r ->
                                            "tournament_fair_play_reports"
                                                    .equals(r.get("TABLE_NAME"))));
            assertThrows(IllegalStateException.class, f::verify);
        }
        var f = fixture();
        var fk =
                f.facts.get("KEY_COLUMN_USAGE").stream()
                        .filter(r -> "fk_result_fair_play_report".equals(r.get("CONSTRAINT_NAME")))
                        .findFirst()
                        .orElseThrow();
        fk.put("REFERENCED_COLUMN_NAME", "wrong_entry");
        assertThrows(IllegalStateException.class, f::verify);
    }

    @Test
    void missingOrAlteredAttestationTriggerRejectedByPinnedSourceAndMetadata() throws Exception {
        var f = fixture();
        f.verify();
        var tr =
                f.facts.get("TRIGGERS").stream()
                        .filter(r -> "tr_fair_play_report_insert".equals(r.get("TRIGGER_NAME")))
                        .findFirst()
                        .orElseThrow();
        tr.put(
                "ACTION_STATEMENT",
                tr.get("ACTION_STATEMENT").toString().replace("MANAGE_MATCHES", "VIEW_MATCHES"));
        assertThrows(IllegalStateException.class, f::verify);
        for (String bad :
                List.of(
                        sql().replace("tr_fair_play_report_insert", "tr_result_state_insert"),
                        sql().replace("home_fair_play<=0", "home_fair_play>=0"),
                        sql().replace(
                                        "CREATE TABLE tournament_fair_play_receipts",
                                        "CREATE TABLE absent_receipts")))
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            TournamentResultSchemaVerifier.source(
                                    TournamentResultSchemaVerifierTest.prefix(),
                                    bad.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void receiptScalarShapeAndOriginalResultSemanticsRemainStrict() throws Exception {
        String s = sql();
        assertTrue(s.contains("JSON_LENGTH(NEW.receipt_json)=8"));
        assertTrue(s.contains("JSON_TYPE(JSON_EXTRACT(NEW.receipt_json,'$.matchId'))='STRING'"));
        assertTrue(s.contains("FAIR_PLAY_RECEIPT_V1|"));
        assertTrue(s.contains("operation='RESULT' AND fair_play_command_id IS NOT NULL"));
        assertTrue(s.contains("operation<>'RESULT' AND fair_play_command_id IS NULL"));
        assertTrue(s.contains("V11 DRAW requires original GROUP fixture"));
        assertTrue(s.stripTrailing().endsWith("DROP TRIGGER tr_start_match_guard;"));
    }

    @Test
    void canonicalScalarDigestVectorIsIndependentOfJsonSerialization() throws Exception {
        String preimage =
                "FAIR_PLAY_ATTEST_V1|00000000-0000-4000-8000-000000000099|4|9|1|2|5|00000000-0000-4000-8000-000000000001|AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA|3|901|902|0|-2|99|45|MANAGER_FINAL_TOTALS_V1";
        String request =
                TournamentMatchResultCandidateTest.hash(
                                preimage.getBytes(StandardCharsets.US_ASCII))
                        .toUpperCase(java.util.Locale.ROOT);
        assertEquals("EEDC9846E49AC9193E3104FAD8BCB52AB74A5386A46D0A13E529B12FD7462837", request);
        String audit =
                TournamentMatchResultCandidateTest.hash(
                                ("FAIR_PLAY_AUDIT_V1|00000000-0000-4000-8000-000000000099|"
                                                + request
                                                + "|2026-11-30T01:00:00.123456Z")
                                        .getBytes(StandardCharsets.US_ASCII))
                        .toUpperCase(java.util.Locale.ROOT);
        assertEquals("509F0EF841AFF90D07C46A3AC62C7C8FE1A0E03990BDF3E8B088D00DA3FA75CF", audit);
        assertEquals(
                "65C86E456610E0C4CEC4B8EE0A1D4756D541531B5B586F6D86C4923074D938E9",
                TournamentMatchResultCandidateTest.hash(
                                ("FAIR_PLAY_RECEIPT_V1|00000000-0000-4000-8000-000000000099|9|4|"
                                                + request
                                                + "|"
                                                + audit
                                                + "|2026-11-30T01:00:00.123456Z|1")
                                        .getBytes(StandardCharsets.US_ASCII))
                        .toUpperCase(java.util.Locale.ROOT));
    }
}
