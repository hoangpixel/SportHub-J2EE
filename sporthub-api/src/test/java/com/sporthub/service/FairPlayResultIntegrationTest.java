package com.sporthub.service;

import com.sporthub.domain.tournament.TournamentMatchResultCommand;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FairPlayResultIntegrationTest {
    final JpaTournamentResultStoreTest f = new JpaTournamentResultStoreTest();
    JpaTournamentResultStore store;
    JpaTournamentResultStore.FairPlaySource source;
    final String REPORT = "00000000-0000-4000-8000-000000000099";
    final TournamentMatchResultCommand.Scope scope =
            new TournamentMatchResultCommand.Scope(
                    99,
                    4,
                    9,
                    1,
                    2,
                    5,
                    JpaTournamentResultStoreTest.START,
                    JpaTournamentResultStoreTest.GEN,
                    null,
                    901,
                    902);

    @BeforeEach
    void setup() {
        f.setup();
        source = mock(JpaTournamentResultStore.FairPlaySource.class);
        store =
                spy(
                        new JpaTournamentResultStore(
                                f.em, f.lifecycle, f.rosters, (e, m) -> {}, source));
    }

    JpaTournamentResultStore.FairPlay fact() {
        return new JpaTournamentResultStore.FairPlay(
                0,
                -2,
                TournamentMatchResultCommand.json(
                        List.of(
                                "FAIR_PLAY_SOURCE_V1",
                                REPORT,
                                "4",
                                "9",
                                "1",
                                "2",
                                "5",
                                scope.startCommand(),
                                scope.generation(),
                                "3",
                                "901",
                                "902",
                                JpaTournamentFairPlayRecorder.POLICY,
                                "0",
                                "-2",
                                "77",
                                "45",
                                "2026-11-30T01:00:00.000000Z",
                                "A".repeat(64),
                                "B".repeat(64),
                                "C".repeat(64))),
                REPORT);
    }

    @Test
    void resultInsertPersistsExactSourceAndTotalsWithoutChangingCanonicalRequest() {
        var fact = fact();
        var input = f.input();
        var writes = new ArrayList<Object[]>();
        doAnswer(
                        i -> {
                            writes.add(i.getRawArguments());
                            return null;
                        })
                .when(store)
                .update(anyString(), any(Object[].class));
        Object evidence =
                ReflectionTestUtils.invokeMethod(store, "verifiedFairPlay", fact, scope, 3L);
        assertNotNull(evidence);
        ReflectionTestUtils.invokeMethod(
                store,
                "insertResult",
                input,
                scope,
                fact,
                901L,
                input.fingerprint(scope, 0, -2),
                "proof",
                java.time.Instant.EPOCH);
        String sql = (String) writes.getFirst()[0];
        assertTrue(sql.contains("fair_play_command_id"));
        Object[] params = (Object[]) writes.getFirst()[1];
        Map<String, Object> values = new HashMap<>();
        for (int i = 0; i < params.length; i += 2) values.put((String) params[i], params[i + 1]);
        assertEquals(REPORT, values.get("fairCommand"));
        assertEquals(0, values.get("hf"));
        assertEquals(-2, values.get("af"));
        assertEquals(input.fingerprint(scope, 0, -2), values.get("hash"));
    }

    Map<String, Object> command() throws Exception {
        var row = f.command("RESULT", 3, null);
        row.put("fair_play_command_id", REPORT);
        row.put("occurred_at", java.time.LocalDateTime.parse("2026-11-30T01:01:00"));
        row.put("home_fair_play", 0);
        row.put("away_fair_play", -2);
        Object evidence =
                new com.fasterxml.jackson.databind.ObjectMapper()
                        .readValue(fact().canonicalEvidence(), Object.class);
        row.put(
                "evidence_json",
                TournamentMatchResultCommand.json(
                        Arrays.asList(
                                "RESULT_EVIDENCE_V2", "canonical", List.of(), evidence, Map.of())));
        return row;
    }

    @Test
    void replayAuthenticatesOriginalSourceAndRejectsChangedEvidence() throws Exception {
        var command = command();
        when(source.historical(4, 9, REPORT, 3)).thenReturn(fact());
        assertDoesNotThrow(
                () ->
                        ReflectionTestUtils.invokeMethod(
                                store, "verifyStoredFairPlay", f.row(command)));
        command.put(
                "evidence_json",
                TournamentMatchResultCommand.json(
                        List.of(
                                "RESULT_EVIDENCE_V2",
                                "canonical",
                                List.of(),
                                List.of("forged"),
                                Map.of())));
        assertThrows(
                RuntimeException.class,
                () ->
                        ReflectionTestUtils.invokeMethod(
                                store, "verifyStoredFairPlay", f.row(command)));
        verify(source, times(2)).historical(4, 9, REPORT, 3);
    }

    @Test
    void missingSourceLinkMismatchOrWrongVersionRejects() throws Exception {
        var command = command();
        assertThrows(
                RuntimeException.class,
                () ->
                        ReflectionTestUtils.invokeMethod(
                                store, "verifyStoredFairPlay", f.row(command)));
        when(source.historical(4, 9, REPORT, 3))
                .thenReturn(
                        new JpaTournamentResultStore.FairPlay(
                                -1, -2, fact().canonicalEvidence(), REPORT));
        assertThrows(
                RuntimeException.class,
                () ->
                        ReflectionTestUtils.invokeMethod(
                                store, "verifyStoredFairPlay", f.row(command)));
        command.remove("fair_play_command_id");
        assertThrows(
                RuntimeException.class,
                () ->
                        ReflectionTestUtils.invokeMethod(
                                store, "verifyStoredFairPlay", f.row(command)));
    }

    @Test
    void legacyShapeOnlySourceCannotAuthorizeNewResult() {
        assertThrows(
                RuntimeException.class,
                () ->
                        ReflectionTestUtils.invokeMethod(
                                store,
                                "verifiedFairPlay",
                                new JpaTournamentResultStore.FairPlay(0, 0, "[\"fact\"]"),
                                scope,
                                3L));
        var forged =
                new JpaTournamentResultStore.FairPlay(
                        0, -2, fact().canonicalEvidence().replace("901", "999"), REPORT);
        assertThrows(
                RuntimeException.class,
                () ->
                        ReflectionTestUtils.invokeMethod(
                                store, "verifiedFairPlay", forged, scope, 3L));
    }

    @Test
    void laterAttestationCannotBeRetroactivelyAttachedToEarlierResult() throws Exception {
        var command = command();
        command.put("occurred_at", java.time.LocalDateTime.parse("2026-11-30T00:59:59"));
        when(source.historical(4, 9, REPORT, 3)).thenReturn(fact());
        assertThrows(
                RuntimeException.class,
                () ->
                        ReflectionTestUtils.invokeMethod(
                                store, "verifyStoredFairPlay", f.row(command)));
    }
}
