package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.sporthub.domain.ranking.SeasonAuthorizationPort.Grant;
import jakarta.persistence.*;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.*;

/** Real grant adapter, mocked query boundaries. No role-name or JWT-authority shortcut. */
class JpaSeasonAuthorizationTest {
    EntityManager em; Query users,grants; JpaSeasonAuthorization authorization; boolean previous;
    @BeforeEach void setup() {
        previous=TransactionSynchronizationManager.isActualTransactionActive(); TransactionSynchronizationManager.setActualTransactionActive(true);
        em=mock(EntityManager.class); users=mock(Query.class); grants=mock(Query.class);
        when(em.createNativeQuery(contains("FROM users"))).thenReturn(users);
        when(em.createNativeQuery(contains("FROM permissions"))).thenReturn(grants);
        when(users.setParameter(anyString(),any())).thenReturn(users); when(grants.setParameter(anyString(),any())).thenReturn(grants);
        when(users.getResultList()).thenReturn(List.of(42L)); authorization=new JpaSeasonAuthorization(em);
    }
    @AfterEach void restore() { TransactionSynchronizationManager.setActualTransactionActive(previous); }
    @Test void missingPersistedFinalizeGrantIsDeniedEvenForAnActiveActor() {
        when(grants.getResultList()).thenReturn(List.of()); assertFalse(authorization.hasCurrentGrant(null,42,Grant.FINALIZE_RANK_SEASONS));
        verify(grants).setParameter("grant","FINALIZE_RANK_SEASONS");
    }
    @Test void exactSeparatePersistedGrantsAreQueriedOnEveryCheck() {
        when(grants.getResultList()).thenReturn(List.of(8L),List.of());
        assertTrue(authorization.hasCurrentGrant(null,42,Grant.MANAGE_RANK_SEASONS));
        assertFalse(authorization.hasCurrentGrant(null,42,Grant.FINALIZE_RANK_SEASONS));
        verify(grants).setParameter("grant","MANAGE_RANK_SEASONS"); verify(grants).setParameter("grant","FINALIZE_RANK_SEASONS");
        verify(em,times(2)).createNativeQuery(contains("JOIN role_permissions"));
    }
    @Test void inactiveActorOrMissingOwningTransactionCannotAuthorize() {
        when(users.getResultList()).thenReturn(List.of()); assertFalse(authorization.hasCurrentGrant(null,42,Grant.MANAGE_RANK_SEASONS));
        verifyNoInteractions(grants); TransactionSynchronizationManager.setActualTransactionActive(false);
        assertThrows(IllegalStateException.class,()->authorization.hasCurrentGrant(null,42,Grant.MANAGE_RANK_SEASONS));
    }
    private PlatformTransactionManager earlyManager(TransactionStatus status) {
        TransactionSynchronizationManager.setActualTransactionActive(false);
        var manager=mock(PlatformTransactionManager.class); when(status.isNewTransaction()).thenReturn(true);
        when(manager.getTransaction(any(TransactionDefinition.class))).thenAnswer(call->{
            TransactionDefinition definition=call.getArgument(0);
            assertEquals(TransactionDefinition.ISOLATION_READ_COMMITTED,definition.getIsolationLevel());
            assertEquals(TransactionDefinition.PROPAGATION_REQUIRED,definition.getPropagationBehavior());
            TransactionSynchronizationManager.setActualTransactionActive(true); return status;
        });
        doAnswer(call->{TransactionSynchronizationManager.setActualTransactionActive(false); return null;}).when(manager).commit(status);
        doAnswer(call->{TransactionSynchronizationManager.setActualTransactionActive(false); return null;}).when(manager).rollback(status);
        return manager;
    }
    @Test void earlyPrecheckCommitsBeforeReturningAndUsesOnlyPersistedActorGrantQueries() {
        var status=mock(TransactionStatus.class); var manager=earlyManager(status); when(grants.getResultList()).thenReturn(List.of(8L));
        new SeasonCommandAuthorization(em,manager).require(42,Grant.FINALIZE_RANK_SEASONS);
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive()); verify(manager).commit(status); verify(manager,never()).rollback(any());
        verify(grants).setParameter("grant","FINALIZE_RANK_SEASONS"); verify(users).setParameter("actor",42L);
        verify(em,times(2)).createNativeQuery(anyString()); verify(em,never()).createNativeQuery(contains("rank_seasons"));
    }
    @Test void earlyDenialRollsBackWithoutSeasonInventoryOrRankLocks() {
        var status=mock(TransactionStatus.class); var manager=earlyManager(status); when(grants.getResultList()).thenReturn(List.of());
        assertThrows(SecurityException.class,()->new SeasonCommandAuthorization(em,manager).require(42,Grant.MANAGE_RANK_SEASONS));
        verify(manager).rollback(status); verify(manager,never()).commit(any()); assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
        verify(em,times(2)).createNativeQuery(anyString()); verify(em,never()).find(any(),any(),any(LockModeType.class));
    }
    @Test void earlyPrecheckCannotJoinAmbientTransactionOrReturnAfterFailedCommit() {
        var manager=mock(PlatformTransactionManager.class);
        assertThrows(IllegalStateException.class,()->new SeasonCommandAuthorization(em,manager).require(42,Grant.MANAGE_RANK_SEASONS));
        verifyNoInteractions(manager);
        var status=mock(TransactionStatus.class); var failing=earlyManager(status); when(grants.getResultList()).thenReturn(List.of(8L));
        doThrow(new TransactionSystemException("Injected precheck commit failure")).when(failing).commit(status);
        assertThrows(RankPersistenceException.class,()->new SeasonCommandAuthorization(em,failing).require(42,Grant.MANAGE_RANK_SEASONS));
    }
}
