package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import jakarta.persistence.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.datasource.*;
import org.springframework.orm.jpa.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class CompetitionReadSnapshotTest {
    EntityManager em = mock(EntityManager.class);
    EntityManagerFactory factory = mock(EntityManagerFactory.class);
    DataSource ds = mock(DataSource.class);
    JpaTransactionManager manager = mock(JpaTransactionManager.class);

    @BeforeEach
    void setup() {
        when(em.getEntityManagerFactory()).thenReturn(factory);
        when(manager.getEntityManagerFactory()).thenReturn(factory);
        when(manager.getDataSource()).thenReturn(ds);
        when(em.isOpen()).thenReturn(true);
        when(em.isJoinedToTransaction()).thenReturn(true);
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(true);
        TransactionSynchronizationManager.setCurrentTransactionIsolationLevel(4);
        TransactionSynchronizationManager.bindResource(factory, new EntityManagerHolder(em));
        TransactionSynchronizationManager.bindResource(
                ds,
                new ConnectionHolder(
                        new ConnectionHandle() {
                            public java.sql.Connection getConnection() {
                                throw new AssertionError("NO_JDBC");
                            }
                        }));
    }

    @AfterEach
    void cleanup() {
        TransactionSynchronizationManager.unbindResourceIfPossible(factory);
        TransactionSynchronizationManager.unbindResourceIfPossible(ds);
        TransactionSynchronizationManager.clear();
    }

    @Test
    void exactExistingReadOnlyRepeatableUnitRequired() {
        assertDoesNotThrow(() -> CompetitionReadSnapshot.require(em, manager));
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);
        assertThrows(
                IllegalStateException.class, () -> CompetitionReadSnapshot.require(em, manager));
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(true);
        TransactionSynchronizationManager.setCurrentTransactionIsolationLevel(2);
        assertThrows(
                IllegalStateException.class, () -> CompetitionReadSnapshot.require(em, manager));
        verify(em, never()).flush();
        verify(em, never()).persist(any());
    }

    @Test
    void differentResourcesOrMissingTransactionReject() {
        TransactionSynchronizationManager.unbindResource(factory);
        TransactionSynchronizationManager.bindResource(
                factory, new EntityManagerHolder(mock(EntityManager.class)));
        assertThrows(
                IllegalStateException.class, () -> CompetitionReadSnapshot.require(em, manager));
        TransactionSynchronizationManager.setActualTransactionActive(false);
        assertThrows(
                IllegalStateException.class, () -> CompetitionReadSnapshot.require(em, manager));
    }

    @Test
    void schemaWithoutExplicitSnapshotSupportCannotBeUsed() {
        JpaTournamentResultStore.InstalledSchema schema = (e, m) -> {};
        assertThrows(IllegalStateException.class, () -> schema.requireReadSnapshot(em, manager));
    }
}
