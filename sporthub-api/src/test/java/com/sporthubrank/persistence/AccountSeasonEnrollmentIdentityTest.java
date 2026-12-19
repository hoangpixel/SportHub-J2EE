package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.config.*;
import jakarta.persistence.*;
import java.time.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.hibernate.Session;
import org.junit.jupiter.api.*;
import org.springframework.orm.jpa.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class AccountSeasonEnrollmentIdentityTest {
    EntityManagerFactory emf;
    EntityManager target, first, second;
    Query history;
    AccountSeasonEnrollment participant;
    Map<String, byte[]> sources;

    @BeforeEach
    void setup() throws Exception {
        emf = mock(EntityManagerFactory.class);
        target = mock(EntityManager.class);
        when(target.getEntityManagerFactory()).thenReturn(emf);
        when(target.isOpen()).thenReturn(true);
        when(target.isJoinedToTransaction()).thenReturn(true);
        var model = mock(jakarta.persistence.metamodel.Metamodel.class);
        when(target.getMetamodel()).thenReturn(model);
        when(emf.getMetamodel()).thenReturn(model);
        first =
                SharedEntityManagerCreator.createSharedEntityManager(
                        emf, null, true, EntityManager.class, Session.class);
        second =
                SharedEntityManagerCreator.createSharedEntityManager(
                        emf, null, true, EntityManager.class, Session.class);
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.bindResource(emf, new EntityManagerHolder(target));
        sources = new TreeMap<String, byte[]>();
        SeasonCompatibilityCandidate.baseline()
                .forEach((k, v) -> sources.put(k, v.getBytes(StandardCharsets.UTF_8)));
        for (String name : List.of(SeasonRegistrationCandidate.V8, SeasonRegistrationCandidate.V9))
            sources.put(
                    name,
                    Files.readAllBytes(
                            Path.of(
                                    "../docs/database/drafts/season-registration-v2/"
                                            + name.replace(".sql", ".READY-FOR-REVIEW.sql"))));
        history = mock(Query.class);
        var rows = new ArrayList<Object[]>();
        int i = 0;
        for (var entry : SeasonRegistrationCandidate.inventory(sources).entrySet())
            rows.add(
                    new Object[] {
                        ++i,
                        Integer.toString(i),
                        entry.getKey(),
                        MembershipMigrationManifest.checksum(entry.getKey(), entry.getValue()),
                        true,
                        "SQL"
                    });
        when(history.getResultList()).thenReturn(rows);
        when(target.createNativeQuery(startsWith("SELECT installed_rank"))).thenReturn(history);
        participant = new AccountSeasonEnrollment(first, sources, Clock.systemUTC());
    }

    @AfterEach
    void cleanup() {
        TransactionSynchronizationManager.unbindResourceIfPossible(emf);
        if (TransactionSynchronizationManager.isSynchronizationActive())
            TransactionSynchronizationManager.clearSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(false);
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);
    }

    void rejects(EntityManager candidate) {
        assertThrows(IllegalStateException.class, () -> participant.verifyLineage(candidate));
        verify(target, never()).createNativeQuery(anyString());
        verify(target, never()).getTransaction();
    }

    @Test
    void differentSessionProxiesWithSameActualContextAreAccepted() {
        assertNotSame(first, second);
        assertNotSame(first.unwrap(Session.class), second.unwrap(Session.class));
        assertSame(target, ((EntityManagerProxy) first).getTargetEntityManager());
        assertSame(target, ((EntityManagerProxy) second).getTargetEntityManager());
        assertDoesNotThrow(() -> participant.verifyLineage(second));
        verify(history).getResultList();
        verify(target, never()).unwrap(Session.class);
        verify(target, never()).getTransaction();
    }

    @Test
    void differentFactoryRejected() {
        var other = mock(EntityManager.class);
        when(other.getEntityManagerFactory()).thenReturn(mock(EntityManagerFactory.class));
        rejects(other);
    }

    @Test
    void unrelatedEntityManagerInSameFactoryRejected() {
        var other = mock(EntityManager.class);
        when(other.getEntityManagerFactory()).thenReturn(emf);
        when(other.isJoinedToTransaction()).thenReturn(true);
        rejects(other);
    }

    @Test
    void arbitraryActiveTransactionWithoutResourceRejected() {
        TransactionSynchronizationManager.unbindResource(emf);
        rejects(second);
    }

    @Test
    void missingTransactionRejected() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
        rejects(second);
    }

    @Test
    void readOnlyOrUnjoinedContextRejected() {
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(true);
        rejects(second);
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);
        when(target.isJoinedToTransaction()).thenReturn(false);
        rejects(second);
    }

    @Test
    void missingSynchronizationRejected() {
        TransactionSynchronizationManager.clearSynchronization();
        rejects(second);
    }

    @Test
    void resourceBoundToAnotherContextRejected() {
        TransactionSynchronizationManager.unbindResource(emf);
        TransactionSynchronizationManager.bindResource(
                emf, new EntityManagerHolder(mock(EntityManager.class)));
        rejects(target);
    }

    @Test
    void closedContextRejected() {
        when(target.isOpen()).thenReturn(false);
        rejects(second);
    }

    @Test
    void enrollmentAndSeasonLockAlsoRequireOwningContext() {
        TransactionSynchronizationManager.unbindResource(emf);
        assertThrows(IllegalStateException.class, () -> participant.lockSeasons(List.of(2L)));
        assertThrows(
                IllegalStateException.class,
                () ->
                        participant.complete(
                                new com.sporthub.domain.ranking.RankCreationPolicy.Rank(
                                        11, 7, 2, 0, "IRON", 0, 0, 0, 0),
                                true,
                                Optional.empty()));
        verify(target, never()).persist(any());
    }

    @Test
    void validContextDoesNotBypassDriftedHistory() {
        var row = new Object[] {1, "1", "unknown.sql", 0, true, "SQL"};
        when(history.getResultList()).thenReturn(Collections.singletonList(row));
        assertThrows(IllegalStateException.class, () -> participant.verifyLineage(second));
        verify(history).getResultList();
    }

    @Test
    void foreignFactoryHiddenInResourceBindingRejected() {
        when(target.getEntityManagerFactory()).thenReturn(mock(EntityManagerFactory.class));
        rejects(second);
    }

    @Test
    void springFactoryWrapperAcceptsOnlyItsExactNativeFactory() {
        var wrapper =
                mock(
                        EntityManagerFactory.class,
                        withSettings().extraInterfaces(EntityManagerFactoryInfo.class));
        var nativeFactory = mock(EntityManagerFactory.class);
        when(((EntityManagerFactoryInfo) wrapper).getNativeEntityManagerFactory())
                .thenReturn(nativeFactory);
        var model = target.getMetamodel();
        when(wrapper.getMetamodel()).thenReturn(model);
        when(target.getEntityManagerFactory()).thenReturn(nativeFactory);
        var a =
                SharedEntityManagerCreator.createSharedEntityManager(
                        wrapper, null, true, EntityManager.class, Session.class);
        var b =
                SharedEntityManagerCreator.createSharedEntityManager(
                        wrapper, null, true, EntityManager.class, Session.class);
        TransactionSynchronizationManager.bindResource(wrapper, new EntityManagerHolder(target));
        try {
            assertDoesNotThrow(
                    () ->
                            new AccountSeasonEnrollment(a, sources, Clock.systemUTC())
                                    .verifyLineage(b));
        } finally {
            TransactionSynchronizationManager.unbindResource(wrapper);
        }
    }
}
