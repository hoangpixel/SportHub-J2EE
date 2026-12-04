package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.sporthub.entity.*;
import com.sporthub.repository.SportRepository;
import jakarta.persistence.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;

class JpaTeamMembershipTransactionTest {
    final EntityManager em = mock(EntityManager.class);
    final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    final SportRepository sports = mock(SportRepository.class);
    final Sport sport = new Sport();
    final User one = new User(), two = new User();
    JpaTeamMembershipTransaction runner;

    @BeforeEach
    void setup() {
        when(em.getEntityManagerFactory()).thenReturn(mock(EntityManagerFactory.class));
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus(true));
        when(sports.findLockedById(3L)).thenReturn(Optional.of(sport));
        when(em.find(User.class, 1L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(one);
        when(em.find(User.class, 2L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(two);
        runner = new JpaTeamMembershipTransaction(em, manager, sports);
    }

    @Test
    void readCommittedSportThenUsersAndCommitBeforeResult() {
        var value =
                runner.execute(
                        3,
                        s -> {
                            s.lockUser(1);
                            s.lockUser(2);
                            assertSame(one, s.lockedUser(1));
                            return "receipt";
                        });
        assertEquals("receipt", value);
        var definition = ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(manager).getTransaction(definition.capture());
        assertEquals(
                TransactionDefinition.ISOLATION_READ_COMMITTED,
                definition.getValue().getIsolationLevel());
        var order = inOrder(sports, em, manager);
        order.verify(sports).findLockedById(3L);
        order.verify(em).find(User.class, 1L, LockModeType.PESSIMISTIC_WRITE);
        order.verify(em).find(User.class, 2L, LockModeType.PESSIMISTIC_WRITE);
        order.verify(em).flush();
        order.verify(manager).commit(any());
        verify(em, never()).createQuery(anyString());
        verify(em, never()).createNativeQuery(anyString());
    }

    @Test
    void descendingUserLocksRejectAndRollback() {
        assertThrows(
                IllegalStateException.class,
                () ->
                        runner.execute(
                                3,
                                s -> {
                                    s.lockUser(2);
                                    s.lockUser(1);
                                    return "invalid";
                                }));
        verify(manager).rollback(any());
        verify(manager, never()).commit(any());
    }

    @Test
    void commitFailureNeverReturnsReceipt() {
        doThrow(new TransactionSystemException("offline failure")).when(manager).commit(any());
        assertThrows(RankPersistenceException.class, () -> runner.execute(3, s -> "not returned"));
        verify(em).flush();
    }

    @Test
    void ambientEntryRejectsBeforeAnyEntityAccess() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            assertThrows(IllegalStateException.class, runner::requireCleanEntry);
            verifyNoInteractions(em, manager, sports);
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
    }
}
