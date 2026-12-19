package com.sporthub.service;

import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JpaTournamentFairPlaySourceTest {
    final JpaTournamentFairPlayRecorderTest f = new JpaTournamentFairPlayRecorderTest();
    JpaTournamentFairPlaySource source;

    @BeforeEach
    void setup() throws Exception {
        f.setup();
        f.record();
        source =
                new JpaTournamentFairPlaySource(
                        f.em,
                        f.lifecycle,
                        mock(com.sporthubrank.persistence.WorkflowRosterReader.class),
                        (e, m) -> {});
        ReflectionTestUtils.setField(source, "ledger", f.ledger);
        ReflectionTestUtils.setField(source, "verifier", f.recorder);
        doAnswer(i -> f.row(Map.of("code", "MANAGE_MATCHES")))
                .when(f.ledger)
                .one(startsWith("SELECT code FROM permissions"), any(Object[].class));
        doAnswer(
                        i ->
                                List.of(
                                        f.row(
                                                Map.of(
                                                        "command_id",
                                                        JpaTournamentFairPlayRecorderTest.ID,
                                                        "expected_match_version",
                                                        3L))))
                .when(f.ledger)
                .rows(startsWith("SELECT command_id,expected_match_version"), any(Object[].class));
        doAnswer(
                        i ->
                                List.of(
                                        f.row(
                                                Map.of(
                                                        "tournament_id",
                                                        4L,
                                                        "team1_entry_id",
                                                        901L,
                                                        "team2_entry_id",
                                                        902L,
                                                        "start_command_id",
                                                        JpaTournamentFairPlayRecorderTest.START,
                                                        "generation_fingerprint",
                                                        JpaTournamentFairPlayRecorderTest.GEN))))
                .when(f.ledger)
                .rows(
                        startsWith("SELECT * FROM tournament_match_commands WHERE match_id"),
                        any(Object[].class));
        clearInvocations(f.ledger, f.em);
    }

    @AfterEach
    void cleanup() {
        f.cleanup();
    }

    JpaTournamentResultStore.FairPlay fact() {
        return source.require(4, 9);
    }

    @Test
    void immutableFactSupportsVerifiedReadSnapshotWithoutWeakeningWriterOwner() {
        var sync = org.springframework.transaction.support.TransactionSynchronizationManager.class;
        org.springframework.transaction.support.TransactionSynchronizationManager
                .setCurrentTransactionReadOnly(true);
        org.springframework.transaction.support.TransactionSynchronizationManager
                .setCurrentTransactionIsolationLevel(4);
        assertEquals(
                0,
                f.recorder
                        .verifiedFactSnapshot(4, 9, JpaTournamentFairPlayRecorderTest.ID, 3)
                        .home());
        assertThrows(IllegalStateException.class, this::fact);
        verify(f.em, never()).flush();
        assertEquals(2, f.writes);
        f.storedReceipt = null;
        assertThrows(
                RuntimeException.class,
                () ->
                        f.recorder.verifiedFactSnapshot(
                                4, 9, JpaTournamentFairPlayRecorderTest.ID, 3));
        org.springframework.transaction.support.TransactionSynchronizationManager
                .setCurrentTransactionReadOnly(false);
        assertThrows(
                IllegalStateException.class,
                () ->
                        f.recorder.verifiedFactSnapshot(
                                4, 9, JpaTournamentFairPlayRecorderTest.ID, 3));
    }

    @Test
    void genuineZeroNegativeSealedReceiptAndOriginalIdentity() {
        var fact = fact();
        assertEquals(0, fact.home());
        assertEquals(-2, fact.away());
        assertEquals(JpaTournamentFairPlayRecorderTest.ID, fact.sourceCommandId());
        assertTrue(fact.canonicalEvidence().contains("FAIR_PLAY_SOURCE_V1"));
        assertEquals(2, f.writes);
        verify(f.em, never()).flush();
    }

    @Test
    void laterRevocationOrInactiveAttesterDoesNotRewriteOriginalFact() {
        f.grant = false;
        f.active = false;
        SecurityContextHolder.clearContext();
        f.physical.put("status", "COMPLETED");
        f.state.put("version", 4L);
        assertEquals(0, source.historical(4, 9, JpaTournamentFairPlayRecorderTest.ID, 3).home());
        verify(f.ledger, never()).rows(startsWith("SELECT p.id"), any(Object[].class));
    }

    @Test
    void missingDuplicateOrIncompleteReportFailsClosed() {
        doReturn(List.of())
                .when(f.ledger)
                .rows(startsWith("SELECT command_id,expected_match_version"), any(Object[].class));
        assertThrows(RuntimeException.class, this::fact);
        doReturn(List.of(f.row(Map.of()), f.row(Map.of())))
                .when(f.ledger)
                .rows(startsWith("SELECT command_id,expected_match_version"), any(Object[].class));
        assertThrows(RuntimeException.class, this::fact);
    }

    @Test
    void wrongMatchTournamentVersionOrSidesReject() {
        assertThrows(
                RuntimeException.class,
                () -> source.historical(5, 9, JpaTournamentFairPlayRecorderTest.ID, 3));
        assertThrows(
                RuntimeException.class,
                () -> source.historical(4, 10, JpaTournamentFairPlayRecorderTest.ID, 3));
        assertThrows(
                RuntimeException.class,
                () -> source.historical(4, 9, JpaTournamentFairPlayRecorderTest.ID, 4));
        f.report.put("team1_entry_id", 999L);
        f.seal();
        assertThrows(RuntimeException.class, this::fact);
    }

    @Test
    void alteredGenerationPolicyOrServerSealsReject() {
        f.report.put("generation_fingerprint", "B".repeat(64));
        f.seal();
        assertThrows(RuntimeException.class, this::fact);
        f.report.put("generation_fingerprint", JpaTournamentFairPlayRecorderTest.GEN);
        f.report.put("policy_version", "UNKNOWN");
        f.seal();
        assertThrows(RuntimeException.class, this::fact);
        f.report.put("policy_version", JpaTournamentFairPlayRecorder.POLICY);
        f.seal();
        f.corruptReport = true;
        assertThrows(RuntimeException.class, this::fact);
    }

    @Test
    void missingOrCorruptReceiptRejects() {
        var receipt = f.storedReceipt;
        f.storedReceipt = null;
        assertThrows(RuntimeException.class, this::fact);
        f.storedReceipt =
                Map.of(
                        "receipt_json",
                        receipt.get("receipt_json"),
                        "receipt_fingerprint",
                        "B".repeat(64));
        assertThrows(RuntimeException.class, this::fact);
    }

    @Test
    void missingOriginalStartOrPermissionCatalogIdentityRejects() {
        doReturn(List.of())
                .when(f.ledger)
                .rows(
                        startsWith("SELECT * FROM tournament_match_commands WHERE match_id"),
                        any(Object[].class));
        assertThrows(RuntimeException.class, this::fact);
    }

    @Test
    void wrongPermissionAndPositiveOrMissingTotalsCannotBecomeZero() {
        doReturn(f.row(Map.of("code", "VIEW_MATCHES")))
                .when(f.ledger)
                .one(startsWith("SELECT code FROM permissions"), any(Object[].class));
        assertThrows(RuntimeException.class, this::fact);
        doReturn(f.row(Map.of("code", "MANAGE_MATCHES")))
                .when(f.ledger)
                .one(startsWith("SELECT code FROM permissions"), any(Object[].class));
        f.report.put("home_fair_play", 1);
        f.seal();
        assertThrows(RuntimeException.class, this::fact);
        f.report.remove("home_fair_play");
        assertThrows(RuntimeException.class, this::fact);
    }

    @Test
    void noSchemaOrTransactionMeansNoSource() {
        f.ready = false;
        assertThrows(IllegalStateException.class, this::fact);
        f.ready = true;
        org.springframework.transaction.support.TransactionSynchronizationManager
                .setCurrentTransactionReadOnly(true);
        assertThrows(IllegalStateException.class, this::fact);
    }

    @Test
    void actualSourceAndStoreReplayAgreeAfterAttesterRevocation() throws Exception {
        var original = fact();
        Object proof =
                new com.fasterxml.jackson.databind.ObjectMapper()
                        .readValue(original.canonicalEvidence(), Object.class);
        f.grant = false;
        f.active = false;
        SecurityContextHolder.clearContext();
        f.physical.put("status", "COMPLETED");
        f.state.put("version", 4L);
        var store =
                new JpaTournamentResultStore(
                        f.em,
                        f.lifecycle,
                        mock(com.sporthubrank.persistence.WorkflowRosterReader.class),
                        (e, m) -> {},
                        source);
        Map<String, Object> command = new HashMap<>();
        command.put("actor_user_id", 99L);
        command.put("tournament_id", 4L);
        command.put("match_id", 9L);
        command.put("fixture_number", 1L);
        command.put("sport_id", 2L);
        command.put("season_id", 5L);
        command.put("start_command_id", JpaTournamentFairPlayRecorderTest.START);
        command.put("generation_fingerprint", JpaTournamentFairPlayRecorderTest.GEN);
        command.put("expected_version", 3L);
        command.put("team1_entry_id", 901L);
        command.put("team2_entry_id", 902L);
        command.put("home_fair_play", 0);
        command.put("away_fair_play", -2);
        command.put("fair_play_command_id", JpaTournamentFairPlayRecorderTest.ID);
        command.put("occurred_at", java.time.LocalDateTime.parse("2026-11-30T01:01:00"));
        command.put(
                "evidence_json",
                new com.fasterxml.jackson.databind.ObjectMapper()
                        .writeValueAsString(
                                Arrays.asList(
                                        "RESULT_EVIDENCE_V2",
                                        "request",
                                        List.of(),
                                        proof,
                                        Map.of())));
        assertDoesNotThrow(
                () ->
                        ReflectionTestUtils.invokeMethod(
                                store, "verifyStoredFairPlay", f.row(command)));
        command.put("home_fair_play", -1);
        assertThrows(
                RuntimeException.class,
                () ->
                        ReflectionTestUtils.invokeMethod(
                                store, "verifyStoredFairPlay", f.row(command)));
        assertEquals(2, f.writes);
        assertFalse(
                JpaTournamentFairPlaySource.class.isAnnotationPresent(
                        org.springframework.stereotype.Component.class));
    }
}
