package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.domain.ranking.*;
import com.sporthub.domain.ranking.RankCreationPolicy.*;
import com.sporthub.entity.*;
import com.sporthub.repository.*;
import com.sporthub.service.*;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class WorkflowMatchEvidenceIntegrationTest {
    EntityManager em;
    EntityManagerFactory emf;
    Query metadata, inventory;
    JpaMatchSeasonCoordinator coordinator;
    MatchLifecycleService matches;
    SeasonLifecycleStore.Context context;
    SeasonLifecyclePolicy.State state;
    final Instant start = Instant.parse("2026-01-01T00:00:00Z"),
            end = Instant.parse("2027-01-01T00:00:00Z");

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        em = mock(EntityManager.class);
        emf = mock(EntityManagerFactory.class);
        when(em.getEntityManagerFactory()).thenReturn(emf);
        when(em.isJoinedToTransaction()).thenReturn(true);
        when(em.unwrap(org.hibernate.Session.class)).thenReturn(mock(org.hibernate.Session.class));
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.bindResource(emf, new EntityManagerHolder(em));
        metadata = mock(Query.class, RETURNS_SELF);
        inventory = mock(Query.class, RETURNS_SELF);
        when(em.createNativeQuery(startsWith("SELECT COUNT(*) FROM information_schema.columns")))
                .thenReturn(metadata);
        when(metadata.getSingleResult()).thenReturn(4L);
        when(em.createNativeQuery(startsWith("SELECT m.id,t.sport_id"))).thenReturn(inventory);
        when(inventory.getResultList()).thenReturn(List.of());
        var runner =
                new JpaSportTransactionRunner(
                        em,
                        mock(org.springframework.transaction.PlatformTransactionManager.class),
                        mock(SportRepository.class),
                        mock(RankSeasonJpaRepository.class),
                        mock(UserRepository.class),
                        mock(UserSportRankRepository.class));
        coordinator = new JpaMatchSeasonCoordinator(runner, em, Clock.fixed(start, ZoneOffset.UTC));
        matches =
                new MatchLifecycleService(
                        mock(MatchRepository.class),
                        mock(UserRepository.class),
                        mock(RankService.class),
                        mock(EloService.class),
                        mock(MatchHistoryService.class),
                        mock(TournamentRosterGateway.class),
                        em,
                        mock(org.springframework.beans.factory.ObjectProvider.class));
        state =
                new SeasonLifecyclePolicy.State(
                        new Season(1, 2, SeasonStatus.UPCOMING, 1, start, end, null),
                        1,
                        "Season",
                        0);
        context =
                new SeasonLifecycleStore.Context(
                        2,
                        true,
                        true,
                        List.of(state),
                        List.of(),
                        List.of(),
                        Set.of(SeasonStatus.UPCOMING));
    }

    @AfterEach
    void cleanup() {
        TransactionSynchronizationManager.unbindResourceIfPossible(emf);
        TransactionSynchronizationManager.setActualTransactionActive(false);
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);
    }

    @Test
    void missingOrUninstalledCoordinatorNeverCertifiesNullableMetadata() {
        assertEquals(
                SeasonEvidencePort.Status.UNKNOWN,
                new JpaSeasonMatchEvidence(em).unboundMatches(context, state).status());
        assertEquals(
                SeasonEvidencePort.Status.UNKNOWN,
                new JpaSeasonMatchEvidence(em, coordinator)
                        .unboundMatches(context, state)
                        .status());
        verifyNoInteractions(inventory);
    }

    @Test
    void realInstalledCoordinatorUsesTheSameBoundUnitAndActualReader() {
        matches.configureSeasonCoordinator(coordinator);
        assertTrue(matches.usesSeasonCoordinator(coordinator, em));
        assertEquals(
                SeasonEvidencePort.Status.VERIFIED,
                new JpaSeasonMatchEvidence(em, coordinator)
                        .unboundMatches(context, state)
                        .status());
        verify(inventory).setParameter("season", 1L);
        verify(inventory).getResultList();
        assertSame(em, matches.seasonPersistenceContext());
    }

    @Test
    void unrelatedSpringTransactionCannotCertifyEvidence() {
        matches.configureSeasonCoordinator(coordinator);
        TransactionSynchronizationManager.unbindResource(emf);
        assertEquals(
                SeasonEvidencePort.Status.UNKNOWN,
                new JpaSeasonMatchEvidence(em, coordinator)
                        .unboundMatches(context, state)
                        .status());
        verifyNoInteractions(inventory);
    }

    @Test
    void unjoinedOrReadOnlyUnitStaysUnknown() {
        matches.configureSeasonCoordinator(coordinator);
        when(em.isJoinedToTransaction()).thenReturn(false);
        assertEquals(
                SeasonEvidencePort.Status.UNKNOWN,
                new JpaSeasonMatchEvidence(em, coordinator)
                        .unboundMatches(context, state)
                        .status());
        when(em.isJoinedToTransaction()).thenReturn(true);
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(true);
        assertEquals(
                SeasonEvidencePort.Status.UNKNOWN,
                new JpaSeasonMatchEvidence(em, coordinator)
                        .unboundMatches(context, state)
                        .status());
        verifyNoInteractions(inventory);
    }

    @Test
    void missingProvenanceIsMissingEvenWithInstalledCoordinator() {
        matches.configureSeasonCoordinator(coordinator);
        when(metadata.getSingleResult()).thenReturn(3L);
        assertEquals(
                SeasonEvidencePort.Status.MISSING,
                new JpaSeasonMatchEvidence(em, coordinator)
                        .unboundMatches(context, state)
                        .status());
        verifyNoInteractions(inventory);
    }

    @Test
    void legacyRankedMatchWithoutProvenanceCannotPassActivation() {
        matches.configureSeasonCoordinator(coordinator);
        Object[] legacy = {
            3L,
            2L,
            null,
            null,
            null,
            null,
            "COMPLETED",
            null,
            null,
            null,
            null,
            null,
            null,
            0L,
            0L,
            0L,
            0L
        };
        when(inventory.getResultList()).thenReturn(Collections.singletonList(legacy));
        var evidence = new JpaSeasonMatchEvidence(em, coordinator).unboundMatches(context, state);
        assertEquals(SeasonEvidencePort.Status.UNKNOWN, evidence.status());
        assertInstanceOf(
                SeasonLifecyclePolicy.NotReady.class,
                SeasonLifecyclePolicy.activate(context, state, 1, 7, start, evidence));
    }

    @Test
    void activeMatchInventoryBlocksCloseRatherThanAssumingNoPendingWork() {
        matches.configureSeasonCoordinator(coordinator);
        var active = new Season(1, 2, SeasonStatus.ACTIVE, 2, start, end, start);
        state = new SeasonLifecyclePolicy.State(active, 1, "Season", 0);
        context =
                new SeasonLifecycleStore.Context(
                        2,
                        true,
                        true,
                        List.of(state),
                        List.of(),
                        List.of(),
                        Set.of(SeasonStatus.UPCOMING, SeasonStatus.ACTIVE));
        Object[] inProgress = {
            3L,
            2L,
            1L,
            2,
            null,
            JpaMatchSeasonCoordinator.POLICY,
            "IN_PROGRESS",
            null,
            null,
            null,
            null,
            null,
            null,
            0L,
            0L,
            0L,
            0L
        };
        when(inventory.getResultList()).thenReturn(Collections.singletonList(inProgress));
        var evidence = new JpaSeasonMatchEvidence(em, coordinator).unboundMatches(context, state);
        assertEquals(SeasonEvidencePort.Status.BLOCKED, evidence.status());
        assertInstanceOf(
                SeasonLifecyclePolicy.NotReady.class,
                SeasonLifecyclePolicy.close(context, state, 2, 7, end, evidence));
    }

    @Test
    void evidenceOnlyCoordinatorVerifiesActualInventoryInSharedOwnerButCannotExecuteMatch() {
        var ds = mock(javax.sql.DataSource.class);
        var manager = mock(org.springframework.orm.jpa.JpaTransactionManager.class);
        when(manager.getEntityManagerFactory()).thenReturn(emf);
        when(manager.getDataSource()).thenReturn(ds);
        when(emf.getProperties()).thenReturn(Map.of("hibernate.jdbc.time_zone", "UTC"));
        when(em.isOpen()).thenReturn(true);
        var holder = (EntityManagerHolder) TransactionSynchronizationManager.getResource(emf);
        holder.setSynchronizedWithTransaction(true);
        TransactionSynchronizationManager.bindResource(
                ds,
                new org.springframework.jdbc.datasource.ConnectionHolder(
                        mock(java.sql.Connection.class)));
        TransactionSynchronizationManager.initSynchronization();
        org.springframework.test.util.ReflectionTestUtils.setField(
                matches, "transactionManager", manager);
        var runner =
                JpaSportTransactionRunner.forWorkflowMatches(
                        em,
                        manager,
                        mock(SportRepository.class),
                        mock(RankSeasonJpaRepository.class),
                        mock(UserRepository.class),
                        mock(UserSportRankRepository.class));
        var reader = new WorkflowRosterReader(em, mock(RegistrationWorkflowV2.class));
        var evidenceCoordinator =
                JpaMatchSeasonCoordinator.forSeasonEvidenceOnly(
                        runner, em, Clock.fixed(start, ZoneOffset.UTC), reader);
        try {
            matches.configureSeasonCoordinator(evidenceCoordinator);
            var evidence = new JpaSeasonMatchEvidence(em, evidenceCoordinator);
            var verified = evidence.unboundMatches(context, state);
            assertEquals(SeasonEvidencePort.Status.VERIFIED, verified.status());
            verify(inventory).getResultList();
            var activation =
                    assertInstanceOf(
                            SeasonLifecyclePolicy.ActivationPlan.class,
                            SeasonLifecyclePolicy.activate(context, state, 1, 7, start, verified));
            assertTrue(activation.baselines().isEmpty());
            Object[] legacy = {
                3L,
                2L,
                null,
                null,
                null,
                null,
                "COMPLETED",
                null,
                null,
                null,
                null,
                null,
                null,
                0L,
                0L,
                0L,
                0L
            };
            when(inventory.getResultList()).thenReturn(Collections.singletonList(legacy));
            assertEquals(
                    SeasonEvidencePort.Status.UNKNOWN,
                    evidence.unboundMatches(context, state).status());
            assertThrows(
                    com.sporthub.exception.ConflictException.class,
                    evidenceCoordinator::requireCompletionContext);
            assertThrows(
                    com.sporthub.exception.ConflictException.class,
                    () ->
                            evidenceCoordinator.execute(
                                    3, List.of(), false, (r, t) -> () -> "forbidden"));
            TransactionSynchronizationManager.setCurrentTransactionReadOnly(true);
            assertEquals(
                    SeasonEvidencePort.Status.UNKNOWN,
                    evidence.unboundMatches(context, state).status());
            verify(manager, never()).getTransaction(any());
            verify(em, never()).persist(any());
        } finally {
            TransactionSynchronizationManager.unbindResource(ds);
            TransactionSynchronizationManager.clearSynchronization();
        }
    }
}
