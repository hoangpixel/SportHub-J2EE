package com.sporthub.config;

import java.util.*;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TournamentHistoryProjectionTest {
    static final String FULL =
            "SELECT installed_rank,version,script,checksum,success,type FROM flyway_schema_history ORDER BY installed_rank";
    static final String POINT =
            "SELECT script,checksum,success FROM flyway_schema_history WHERE version='7'";

    Function<String, List<Map<String, Object>>> nested(
            Map<String, List<Map<String, Object>>> data) {
        return sql -> {
            var found = TournamentLocationCandidateTest.query(sql, data);
            if (sql.contains("FROM flyway_schema_history")) {
                found = TournamentResultSchemaVerifier.historyForPrefix(sql, found);
                found = TournamentStartSchemaVerifier.historyForPrefix(sql, found);
            }
            return found;
        };
    }

    @Test
    void completeV7MetadataPassesThroughBothHistoricalAdapters() {
        var data = TournamentLocationCandidateTest.fixture();
        assertEquals(1, data.get("history").size());
        assertDoesNotThrow(() -> TournamentLocationCandidate.verifyMetadata(nested(data)));
    }

    @Test
    void missingDuplicateOrAlteredV7EvidenceStillRejects() {
        for (String fault :
                List.of("missing", "duplicate", "checksum", "script", "success", "column")) {
            var data = TournamentLocationCandidateTest.fixture();
            switch (fault) {
                case "missing" -> data.get("history").clear();
                case "duplicate" ->
                        data.get("history").add(new HashMap<>(data.get("history").getFirst()));
                case "checksum" -> data.get("history").getFirst().put("checksum", 0);
                case "script" -> data.get("history").getFirst().put("script", "V7__unexpected.sql");
                case "success" -> data.get("history").getFirst().put("success", false);
                case "column" -> data.get("columns").removeFirst();
            }
            assertThrows(
                    IllegalStateException.class,
                    () -> TournamentLocationCandidate.verifyMetadata(nested(data)),
                    fault);
        }
    }

    @Test
    void exactFullHistoryProjectsElevenToTenToNineAndKeepsChecksumAuthentication()
            throws Exception {
        var facts = TournamentResultSchemaVerifierTest.history();
        var rows =
                facts.stream()
                        .map(
                                r ->
                                        WorkflowSchemaVerifierTest.row(
                                                "installed_rank",
                                                r.rank(),
                                                "version",
                                                r.version(),
                                                "script",
                                                r.script(),
                                                "checksum",
                                                r.checksum(),
                                                "success",
                                                r.success(),
                                                "type",
                                                r.type()))
                        .toList();
        TournamentResultSchemaVerifier.history(
                TournamentResultSchemaVerifierTest.prefix(),
                TournamentResultSchemaVerifierTest.candidate(),
                facts);
        var ten = TournamentResultSchemaVerifier.historyForPrefix(FULL, rows);
        assertEquals(10, ten.size());
        var nine = TournamentStartSchemaVerifier.historyForPrefix(FULL, ten);
        assertEquals(9, nine.size());
        assertEquals("9", nine.getLast().get("version"));
        assertEquals("11", rows.getLast().get("version"));
        var corrupt = new ArrayList<>(facts);
        var old = corrupt.get(6);
        corrupt.set(
                6,
                new SeasonRegistrationCandidate.Applied(
                        old.rank(), old.version(), old.script(), 0, true, "SQL"));
        assertThrows(
                IllegalStateException.class,
                () ->
                        TournamentResultSchemaVerifier.history(
                                TournamentResultSchemaVerifierTest.prefix(),
                                TournamentResultSchemaVerifierTest.candidate(),
                                corrupt));
    }

    @Test
    void incompleteOrUnexpectedFullHistoryFailsWithGuardInsteadOfIndexError() throws Exception {
        var facts = TournamentResultSchemaVerifierTest.history();
        var rows =
                facts.stream()
                        .map(r -> WorkflowSchemaVerifierTest.row("version", r.version()))
                        .toList();
        for (int size : List.of(0, 1, 9, 10))
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            TournamentResultSchemaVerifier.historyForPrefix(
                                    FULL, rows.subList(0, size)));
        for (int size : List.of(0, 1, 9, 11))
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            TournamentStartSchemaVerifier.historyForPrefix(
                                    FULL, rows.subList(0, size)));
        var extra = new ArrayList<>(rows);
        extra.add(WorkflowSchemaVerifierTest.row("version", "12"));
        assertThrows(
                IllegalStateException.class,
                () -> TournamentResultSchemaVerifier.historyForPrefix(FULL, extra));
    }

    @Test
    void filteredReadPreservesItsActualCardinalityAndContents() {
        var rows = TournamentLocationCandidateTest.fixture().get("history");
        assertSame(rows, TournamentResultSchemaVerifier.historyForPrefix(POINT, rows));
        assertSame(rows, TournamentStartSchemaVerifier.historyForPrefix(POINT, rows));
        assertTrue(TournamentResultSchemaVerifier.historyForPrefix(POINT, List.of()).isEmpty());
    }
}
