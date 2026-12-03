package com.sporthub.service;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthubrank.persistence.AccountSeasonEnrollment;
import java.util.*;
import org.junit.jupiter.api.*;
/** MOCK transaction participation contract; not real SQL rollback or deployed lineage proof. */
class AccountSeasonEnrollmentIntegrationTest {
    AccountRankInitializationTest fixture;
    @BeforeEach void setup(){fixture=new AccountRankInitializationTest();fixture.setup();}
    @AfterEach void cleanup(){fixture.cleanup();}
    @Test void optionalSeasonParticipantLocksBeforeUserAndCompletesBothSports(){var participant=mock(AccountSeasonEnrollment.class);fixture.initializer.seasonEnrollment(participant);when(participant.lockAccountInventory(any())).thenReturn(Map.of(2L,List.of(),4L,List.of()));when(participant.accountPlan(any())).thenReturn(new AccountSeasonEnrollment.AccountPlan(java.time.Instant.EPOCH,Map.of(2L,Optional.empty(),4L,Optional.empty()),List.of()));var scope=fixture.initializer.prepare();scope.initialize(fixture.user);var order=inOrder(participant,fixture.em);order.verify(participant).verifyLineage(fixture.em);order.verify(participant).lockAccountInventory(argThat(ids->new ArrayList<>(ids).equals(List.of(2L,4L))));order.verify(fixture.em).lock(fixture.user,jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);verify(participant,times(2)).completeAt(any(),eq(true),eq(Optional.empty()),eq(java.time.Instant.EPOCH));assertEquals(2,fixture.stored.size());verify(fixture.em,never()).clear();}
    @Test void enrollmentFailureMarksTheOwningAccountTransactionRollbackOnly(){var participant=mock(AccountSeasonEnrollment.class);fixture.initializer.seasonEnrollment(participant);when(participant.lockAccountInventory(any())).thenReturn(Map.of(2L,List.of(),4L,List.of()));when(participant.accountPlan(any())).thenReturn(new AccountSeasonEnrollment.AccountPlan(java.time.Instant.EPOCH,Map.of(2L,Optional.empty(),4L,Optional.empty()),List.of()));doThrow(new IllegalStateException("injected enrollment failure")).when(participant).completeAt(any(),anyBoolean(),any(),any());var scope=fixture.initializer.prepare();assertThrows(IllegalStateException.class,()->scope.initialize(fixture.user));verify(fixture.em.getTransaction()).setRollbackOnly();verify(fixture.em,never()).clear();}
    @Test void rejectedWorkflowLineagePreventsAnyRankOrAccountLock(){var participant=mock(AccountSeasonEnrollment.class);fixture.initializer.seasonEnrollment(participant);doThrow(new IllegalStateException("unverified lineage")).when(participant).verifyLineage(fixture.em);assertThrows(IllegalStateException.class,fixture.initializer::prepare);verify(fixture.em,never()).lock(any(),any());verify(fixture.em,never()).persist(any());}
    @Test void deferredSportNeverChangesTerminalInventoryAndLaterExplicitCatchupIsIdempotent(){
        var p=mock(AccountSeasonEnrollment.class);fixture.initializer.seasonEnrollment(p);
        when(p.lockAccountInventory(any())).thenReturn(Map.of(2L,List.of(),4L,List.of()));
        when(p.accountPlan(any())).thenReturn(new AccountSeasonEnrollment.AccountPlan(java.time.Instant.EPOCH,Map.of(4L,Optional.empty()),List.of(2L)));
        var scope=fixture.initializer.prepare();scope.initialize(fixture.user);assertEquals(List.of(2L),scope.deferredSportIds());assertEquals(Set.of("7:4"),fixture.stored.keySet());
        when(p.accountPlan(any())).thenReturn(new AccountSeasonEnrollment.AccountPlan(java.time.Instant.EPOCH,Map.of(2L,Optional.empty(),4L,Optional.empty()),List.of()));
        scope.initialize(fixture.user);scope.initialize(fixture.user);assertEquals(2,fixture.stored.size());assertTrue(scope.deferredSportIds().isEmpty());verify(fixture.em,times(2)).persist(any(com.sporthub.entity.UserSportRank.class));
    }
}
