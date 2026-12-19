package com.sporthub.service;

import java.util.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ResultV2ScopeReadTest {
    JpaTournamentFairPlaySourceTest sourceFixture = new JpaTournamentFairPlaySourceTest();
    JpaTournamentFairPlayRecorderTest f;
    JpaTournamentResultStore store;

    @BeforeEach
    void setup() throws Exception {
        sourceFixture.setup();
        f = sourceFixture.f;
        store =
                spy(
                        new JpaTournamentResultStore(
                                f.em,
                                f.lifecycle,
                                mock(com.sporthubrank.persistence.WorkflowRosterReader.class),
                                (e, m) -> {},
                                sourceFixture.source));
        doAnswer(i -> f.ledger.one(i.getArgument(0), (Object[]) i.getRawArguments()[1]))
                .when(store)
                .one(anyString(), any(Object[].class));
        doAnswer(i -> f.ledger.rows(i.getArgument(0), (Object[]) i.getRawArguments()[1]))
                .when(store)
                .rows(anyString(), any(Object[].class));
        doAnswer(i -> f.ledger.startProof(i.getArgument(0))).when(store).startProof(anyLong());
        doReturn("IN_PROGRESS").when(store).verifyChain(any());
        doAnswer(i -> ((java.util.function.Supplier<?>) i.getArgument(2)).get())
                .when(f.lifecycle)
                .readResultEvidence(eq(9L), eq("manager"), any());
        currentReadInventory();
    }

    @AfterEach
    void cleanup() {
        sourceFixture.cleanup();
    }

    void currentReadInventory() {
        doReturn(f.row(Map.of("status", "ONGOING")))
                .when(store)
                .one(eq("SELECT status FROM tournaments WHERE id=:t"), any(Object[].class));

        doAnswer(i -> List.of(f.row(f.state)))
                .when(f.ledger)
                .rows(
                        eq("SELECT * FROM tournament_match_states WHERE match_id=:m"),
                        any(Object[].class));

        doAnswer(i -> f.ledger.startProof(4L)).when(store).startProof(anyLong());
    }

    @Test
    void minimalReadAuthenticatesOriginalFixtureVersionAndAttestation() {
        var view = store.readActualMatch("manager", 4, 9);
        assertEquals("4", view.tournamentId());
        assertEquals("9", view.matchId());
        assertEquals("3", view.version());
        assertEquals("901", view.homeEntryId());
        assertEquals(JpaTournamentFairPlayRecorderTest.ID, view.attestationCommandId());
        assertEquals(2, f.writes);
    }

    @Test
    void wrongTournamentCannotAttestOrRead() {
        assertThrows(
                com.sporthub.exception.ConflictException.class,
                () -> f.recorder.recordForTournament(5, 9, f.input()));
        var conflict =
                assertThrows(
                        com.sporthub.exception.ConflictException.class,
                        () -> store.readActualMatch("manager", 5, 9));
        assertEquals("ORIGINAL_READ_SCOPE_REQUIRED", conflict.getMessage());
        assertEquals(2, f.writes);
    }

    @Test
    void originalScopedAttestationRetryKeepsReceiptAndWrongScopeRejects() {
        assertNotNull(f.recorder.recordForTournament(4, 9, f.input()));
        assertThrows(RuntimeException.class, () -> f.recorder.recordForTournament(5, 9, f.input()));
        assertEquals(2, f.writes);
    }
}
