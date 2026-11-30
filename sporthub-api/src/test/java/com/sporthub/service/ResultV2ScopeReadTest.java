package com.sporthub.service;

import java.util.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Actual recorder scoped boundary and Store read projection over mocked persistence. */
class ResultV2ScopeReadTest {
    JpaTournamentFairPlaySourceTest sourceFixture=new JpaTournamentFairPlaySourceTest();JpaTournamentFairPlayRecorderTest f;JpaTournamentResultStore store;
    @BeforeEach void setup()throws Exception{sourceFixture.setup();f=sourceFixture.f;store=spy(new JpaTournamentResultStore(f.em,f.lifecycle,mock(com.sporthubrank.persistence.WorkflowRosterReader.class),(e,m)->{},sourceFixture.source));doAnswer(i->f.ledger.one(i.getArgument(0),(Object[])i.getRawArguments()[1])).when(store).one(anyString(),any(Object[].class));doAnswer(i->f.ledger.rows(i.getArgument(0),(Object[])i.getRawArguments()[1])).when(store).rows(anyString(),any(Object[].class));doAnswer(i->f.ledger.startProof(i.getArgument(0))).when(store).startProof(anyLong());doReturn("IN_PROGRESS").when(store).verifyChain(any());doAnswer(i->((java.util.function.Supplier<?>)i.getArgument(2)).get()).when(f.lifecycle).readResultEvidence(eq(9L),eq("manager"),any());}
    @AfterEach void cleanup(){sourceFixture.cleanup();}
    @Test void minimalReadAuthenticatesOriginalFixtureVersionAndAttestation(){var view=store.readActualMatch("manager",4,9);assertEquals("4",view.tournamentId());assertEquals("9",view.matchId());assertEquals("3",view.version());assertEquals("901",view.homeEntryId());assertEquals(JpaTournamentFairPlayRecorderTest.ID,view.attestationCommandId());assertEquals(2,f.writes);}
    @Test void wrongTournamentCannotAttestOrRead(){assertThrows(RuntimeException.class,()->f.recorder.recordForTournament(5,9,f.input()));assertThrows(RuntimeException.class,()->store.readActualMatch("manager",5,9));assertEquals(2,f.writes);}
    @Test void originalScopedAttestationRetryKeepsReceiptAndWrongScopeRejects(){assertNotNull(f.recorder.recordForTournament(4,9,f.input()));assertThrows(RuntimeException.class,()->f.recorder.recordForTournament(5,9,f.input()));assertEquals(2,f.writes);}
}
