package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.entity.Sport;
import jakarta.persistence.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;

class WorkflowTransactionTest {
    EntityManager em;
    JpaTransactionManager manager;
    WorkflowTransaction workflow;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        em = mock(EntityManager.class);
        var emf = mock(EntityManagerFactory.class);
        when(em.getEntityManagerFactory()).thenReturn(emf);
        when(emf.getProperties()).thenReturn(Map.of("hibernate.jdbc.time_zone", "UTC"));
        manager = mock(JpaTransactionManager.class);
        when(manager.getEntityManagerFactory()).thenReturn(emf);
        when(manager.getDataSource()).thenReturn(mock(javax.sql.DataSource.class));
        when(manager.getTransaction(any()))
                .thenAnswer(
                        call -> {
                            TransactionSynchronizationManager.setActualTransactionActive(true);
                            return new SimpleTransactionStatus(true);
                        });
        var sport = new Sport();
        sport.setId(2L);
        when(em.find(Sport.class, 2L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(sport);
        var query = mock(TypedQuery.class, RETURNS_SELF);
        when(query.getResultList()).thenReturn(List.of());
        when(em.createQuery(
                        startsWith("select s from RankSeasonEntity"), eq(RankSeasonEntity.class)))
                .thenReturn(query);
        workflow = new WorkflowTransaction(em, manager);
    }

    @AfterEach
    void cleanup() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    void returnOccursAfterCommitBoundary() {
        assertEquals("receipt", workflow.write(2, scope -> "receipt"));
        var order = inOrder(em, manager);
        order.verify(em).flush();
        order.verify(manager).commit(any());
        verify(em, never()).clear();
    }

    @Test
    void commitFailureNeverReturnsReceiptOrRetries() {
        doThrow(new TransactionSystemException("uncertain commit")).when(manager).commit(any());
        assertThrows(TransactionSystemException.class, () -> workflow.write(2, scope -> "receipt"));
        verify(manager, times(1)).getTransaction(any());
        verify(manager, times(1)).commit(any());
        verify(em, never()).clear();
    }

    @Test
    void callbackFailureRollsBackWithoutCommit() {
        assertThrows(
                IllegalStateException.class,
                () ->
                        workflow.write(
                                2,
                                scope -> {
                                    throw new IllegalStateException("capture failure");
                                }));
        verify(manager).rollback(any());
        verify(manager, never()).commit(any());
    }

    @Test
    void ambientTransactionRejectedBeforeAnyQuery() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        assertThrows(IllegalStateException.class, () -> workflow.write(2, scope -> "receipt"));
        verify(manager, never()).getTransaction(any());
        verify(em, never()).find(any(), any(), any(LockModeType.class));
    }

    @Test
    void installedSchemaRecheckRunsInsideOwnerBeforeSportLock() {
        Runnable ready = mock(Runnable.class);
        var guarded = new WorkflowTransaction(em, manager, ready);
        doAnswer(
                        i -> {
                            assertTrue(
                                    TransactionSynchronizationManager.isActualTransactionActive());
                            return null;
                        })
                .when(ready)
                .run();
        assertEquals("receipt", guarded.write(2, scope -> "receipt"));
        var order = inOrder(manager, ready, em);
        order.verify(manager).getTransaction(any());
        order.verify(ready).run();
        order.verify(em).find(com.sporthub.entity.Sport.class, 2L, LockModeType.PESSIMISTIC_WRITE);
        order.verify(em).flush();
        order.verify(manager).commit(any());
    }

    @Test
    void schemaDriftRollsBackBeforeBusinessLocksAndNeverReturnsReceipt() {
        Runnable ready =
                () -> {
                    throw new IllegalStateException("V11_DRIFT");
                };
        var guarded = new WorkflowTransaction(em, manager, ready);
        assertThrows(IllegalStateException.class, () -> guarded.write(2, scope -> "receipt"));
        verify(manager).rollback(any());
        verify(manager, never()).commit(any());
        verify(em, never()).find(any(), any(), any(LockModeType.class));
    }
}
