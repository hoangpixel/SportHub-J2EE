package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import jakarta.persistence.*;
import javax.sql.DataSource;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.orm.jpa.*;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import com.sporthubrank.persistence.WorkflowRosterReader;

class TournamentCompetitionServiceTest {
    TournamentDiscoveryService discovery = mock(TournamentDiscoveryService.class);
    MatchLifecycleService lifecycle = mock(MatchLifecycleService.class);
    ObjectProvider<WorkflowRosterReader> rosters = mock(ObjectProvider.class);
    ObjectProvider<JpaTournamentResultStore.InstalledSchema> schemas = mock(ObjectProvider.class);
    EntityManager em = mock(EntityManager.class);
    EntityManagerFactory factory = mock(EntityManagerFactory.class);
    DataSource ds = mock(DataSource.class);
    JpaTransactionManager manager = mock(JpaTransactionManager.class);
    TournamentCompetitionReadService reads =
            new TournamentCompetitionReadService(
                    discovery, lifecycle, rosters, schemas, new MockEnvironment());

    @AfterEach
    void cleanup() {
        TransactionSynchronizationManager.unbindResourceIfPossible(factory);
        TransactionSynchronizationManager.unbindResourceIfPossible(ds);
        TransactionSynchronizationManager.clear();
    }

    @Test
    void persistedDiscoveryDenialHappensBeforeSchemaOrLedgerAccess() {
        when(discovery.detail(5, 7)).thenThrow(new SecurityException());
        assertThrows(SecurityException.class, () -> reads.read(5, 7));
        verifyNoInteractions(lifecycle, rosters, schemas, em, manager);
    }

    @Test
    void actualReadCompositionUsesSingleReadOnlyRepeatableManagerAndNoDml() {
        var metadata =
                new TournamentDiscoveryService.View(
                        "7",
                        "New",
                        "3",
                        "Sport",
                        "UPCOMING",
                        false,
                        null,
                        null,
                        null,
                        null,
                        4,
                        0,
                        null,
                        false,
                        null,
                        null,
                        null,
                        1,
                        2,
                        null);
        when(discovery.detail(5, 7)).thenReturn(metadata);
        when(lifecycle.seasonTransactionManager()).thenReturn(manager);
        when(lifecycle.seasonPersistenceContext()).thenReturn(em);
        when(manager.getEntityManagerFactory()).thenReturn(factory);
        when(manager.getDataSource()).thenReturn(ds);
        when(em.getEntityManagerFactory()).thenReturn(factory);
        when(em.isOpen()).thenReturn(true);
        when(em.isJoinedToTransaction()).thenReturn(true);
        when(rosters.getIfAvailable()).thenReturn(mock(WorkflowRosterReader.class));
        var schema = mock(JpaTournamentResultStore.InstalledSchema.class);
        when(schemas.orderedStream()).thenReturn(java.util.stream.Stream.of(schema));
        Query query = mock(Query.class);
        when(em.createNativeQuery(anyString(), eq(Tuple.class))).thenReturn(query);
        when(query.setParameter(anyString(), any())).thenReturn(query);
        when(query.getResultList()).thenReturn(List.of());
        var status = new SimpleTransactionStatus(true);
        when(manager.getTransaction(any()))
                .thenAnswer(
                        i -> {
                            TransactionDefinition definition = i.getArgument(0);
                            assertTrue(definition.isReadOnly());
                            assertEquals(
                                    TransactionDefinition.ISOLATION_REPEATABLE_READ,
                                    definition.getIsolationLevel());
                            TransactionSynchronizationManager.initSynchronization();
                            TransactionSynchronizationManager.setActualTransactionActive(true);
                            TransactionSynchronizationManager.setCurrentTransactionReadOnly(true);
                            TransactionSynchronizationManager.setCurrentTransactionIsolationLevel(
                                    definition.getIsolationLevel());
                            TransactionSynchronizationManager.bindResource(
                                    factory, new EntityManagerHolder(em));
                            TransactionSynchronizationManager.bindResource(
                                    ds,
                                    new ConnectionHolder(
                                            new ConnectionHandle() {
                                                public java.sql.Connection getConnection() {
                                                    throw new AssertionError("NO_DATABASE");
                                                }
                                            }));
                            return status;
                        });
        assertEquals("PENDING", reads.read(5, 7).dataStatus());
        verify(manager).commit(status);
        verify(discovery, times(2)).detail(5, 7);
        verify(schema).requireReadSnapshot(em, manager);
        verify(query, never()).executeUpdate();
        verify(em, never()).flush();
        verify(em, never()).persist(any());
        verify(em, never()).merge(any());
    }
}
