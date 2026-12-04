package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.domain.ranking.*;
import com.sporthub.domain.ranking.RankCreationPolicy.*;
import com.sporthub.domain.ranking.SeasonLifecyclePolicy.Create;
import com.sporthub.entity.*;
import com.sporthub.enums.SportStatus;
import com.sporthub.repository.*;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.*;
import org.springframework.transaction.support.SimpleTransactionStatus;

class JpaSeasonLifecycleWriterTest {
    static final Instant START = Instant.parse("2026-11-27T08:00:00Z"),
            END = START.plusSeconds(3600);
    final EntityManager em = mock(EntityManager.class);
    final PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
    final TransactionStatus status = new SimpleTransactionStatus(true);
    final SportRepository sports = mock(SportRepository.class);
    final UserRepository users = mock(UserRepository.class);
    final UserSportRankRepository ranks = mock(UserSportRankRepository.class);
    final RankSeasonJpaRepository seasons = mock(RankSeasonJpaRepository.class);
    final UserSeasonEnrollmentJpaRepository enrollments =
            mock(UserSeasonEnrollmentJpaRepository.class);
    final RankSeasonLifecycleAuditJpaRepository audits =
            mock(RankSeasonLifecycleAuditJpaRepository.class);
    final SeasonAuthorizationPort grants = mock(SeasonAuthorizationPort.class);
    final SeasonEvidencePort evidence = mock(SeasonEvidencePort.class);
    final TypedQuery<Long> ids = mock(TypedQuery.class);
    final Sport sport = new Sport();
    final RankSeasonEntity season = new RankSeasonEntity();
    JpaSeasonLifecycleStore store;

    @BeforeEach
    void setup() {
        sport.setId(2L);
        sport.setStatus(SportStatus.ACTIVE);
        when(em.getEntityManagerFactory()).thenReturn(mock(EntityManagerFactory.class));
        when(tx.getTransaction(any())).thenReturn(status);
        when(sports.findLockedById(2L)).thenReturn(Optional.of(sport));
        when(em.createQuery(anyString(), eq(Long.class))).thenReturn(ids);
        when(ids.setParameter("sport", 2L)).thenReturn(ids);
        when(ids.getResultList()).thenReturn(List.of());
        when(grants.hasCurrentGrant(any(), eq(9L), any())).thenReturn(true);
        ReflectionTestUtils.setField(season, "id", 5L);
        ReflectionTestUtils.setField(season, "sportId", 2L);
        ReflectionTestUtils.setField(season, "seasonNumber", 1);
        ReflectionTestUtils.setField(season, "name", "Season");
        ReflectionTestUtils.setField(season, "startAt", START);
        ReflectionTestUtils.setField(season, "endAt", END);
        state(SeasonStatus.UPCOMING, 1, null);
        when(seasons.lockRequestedAndLive(eq(2L), eq(5L), anyCollection()))
                .thenReturn(List.of(season));
        when(seasons.findBySportIdOrderByIdAsc(2)).thenReturn(List.of(season));
        when(evidence.unboundMatches(any(), any()))
                .thenAnswer(
                        call -> {
                            var s = ((SeasonLifecyclePolicy.State) call.getArgument(1)).season();
                            return new SeasonEvidencePort.Evidence(
                                    SeasonEvidencePort.Status.VERIFIED, 2, s.id(), s.version());
                        });
        doAnswer(
                        call -> {
                            Object row = call.getArgument(0);
                            if (row instanceof RankSeasonEntity
                                    && ((RankSeasonEntity) row).getId() == null)
                                ReflectionTestUtils.setField(row, "id", 6L);
                            if (row instanceof RankSeasonLifecycleAuditEntity)
                                ReflectionTestUtils.setField(row, "id", 11L);
                            return null;
                        })
                .when(em)
                .persist(any());
        store =
                new JpaSeasonLifecycleStore(
                        new JpaSportTransactionRunner(em, tx, sports, seasons, users, ranks),
                        em,
                        enrollments,
                        audits);
    }

    void state(SeasonStatus value, int version, Instant proof) {
        ReflectionTestUtils.setField(season, "status", value);
        ReflectionTestUtils.setField(season, "version", version);
        ReflectionTestUtils.setField(season, "enrollmentActivatedAt", proof);
    }

    JpaSeasonLifecycleWriter writer(Instant now) {
        return new JpaSeasonLifecycleWriter(
                store, em, grants, evidence, Clock.fixed(now, ZoneOffset.UTC));
    }

    void rank() {
        var u = new User();
        u.setId(7L);
        var r = new UserSportRank();
        r.setId(77L);
        r.setUser(u);
        r.setSport(sport);
        r.setRatingPoints(-101);
        r.setRankTier("IRON");
        r.setRankedMatches(3);
        r.setWins(3);
        when(ids.getResultList()).thenReturn(List.of(7L));
        when(users.findLockedById(7L)).thenReturn(Optional.of(u));
        when(ranks.findLockedByUserAndSport(7L, 2L)).thenReturn(Optional.of(r));
    }

    @Test
    void createPersistsGeneratedSeasonAndMatchingAuditBeforeCommit() {
        when(seasons.findBySportIdOrderByIdAsc(2)).thenReturn(List.of());
        var result = writer(START).create(new Create(2, 1, " Season ", START, END), 9);
        assertEquals(6, result.seasonId());
        assertEquals(11, result.auditId());
        assertTrue(result.changed());
        var order = inOrder(em, tx);
        order.verify(em).persist(any(RankSeasonEntity.class));
        order.verify(em).flush();
        order.verify(em)
                .persist(
                        argThat(
                                row ->
                                        row instanceof RankSeasonLifecycleAuditEntity a
                                                && a.getSeasonId() == 6
                                                && a.getNewVersion() == 1));
        order.verify(tx).commit(status);
        verify(tx, never()).rollback(any());
    }

    @Test
    void activationFlushesLegacyBaselineBeforeProofAndAudit() {
        rank();
        var flushedStates = new ArrayList<SeasonStatus>();
        doAnswer(
                        call -> {
                            flushedStates.add(season.getStatus());
                            return null;
                        })
                .when(em)
                .flush();
        doAnswer(
                        call -> {
                            if (call.getArgument(0) instanceof UserSeasonEnrollmentEntity e) {
                                assertEquals(SeasonStatus.UPCOMING, season.getStatus());
                                assertNull(season.getEnrollmentActivatedAt());
                                assertEquals(-101, e.getInitialRating());
                                assertEquals(3, e.getBaselineWins());
                                assertEquals(
                                        EnrollmentSource.LEGACY_CARRY_FORWARD,
                                        e.getEnrollmentSource());
                                assertEquals(2, e.getActivationVersion());
                            } else if (call.getArgument(0)
                                    instanceof RankSeasonLifecycleAuditEntity a) {
                                assertEquals(SeasonStatus.ACTIVE, season.getStatus());
                                ReflectionTestUtils.setField(a, "id", 11L);
                            }
                            return null;
                        })
                .when(em)
                .persist(any());
        var result = writer(START).activate(2, 5, 1, 9);
        assertEquals(SeasonStatus.ACTIVE, result.status());
        assertEquals(START, season.getEnrollmentActivatedAt());
        assertEquals(
                List.of(
                        SeasonStatus.UPCOMING,
                        SeasonStatus.ACTIVE,
                        SeasonStatus.ACTIVE,
                        SeasonStatus.ACTIVE),
                flushedStates);
        var order = inOrder(em, tx);
        order.verify(em).persist(any(UserSeasonEnrollmentEntity.class));
        order.verify(em).persist(any(RankSeasonLifecycleAuditEntity.class));
        order.verify(tx).commit(status);
    }

    @Test
    void closePreservesRankAndPersistsClosingAudit() {
        state(SeasonStatus.ACTIVE, 2, START);
        rank();
        var baseline =
                new Enrollment(
                        5,
                        2,
                        7,
                        77,
                        2,
                        -101,
                        "IRON",
                        3,
                        3,
                        0,
                        0,
                        EnrollmentSource.LEGACY_CARRY_FORWARD,
                        START,
                        START);
        when(enrollments.findBySeasonIdOrderByUserIdAsc(5))
                .thenReturn(List.of(UserSeasonEnrollmentEntity.from(baseline)));
        var result = writer(END).close(2, 5, 2, 9);
        assertEquals(SeasonStatus.CLOSING, result.status());
        assertEquals(3, result.version());
        assertEquals(-101, ranks.findLockedByUserAndSport(7L, 2L).orElseThrow().getRatingPoints());
        verify(em).persist(any(RankSeasonLifecycleAuditEntity.class));
        verify(tx).commit(status);
    }

    @Test
    void retriesNeverInsertAndMissingEvidenceOrPermissionRollsBack() {
        state(SeasonStatus.ACTIVE, 2, START);
        assertFalse(writer(START).activate(2, 5, 1, 9).changed());
        verify(em, never()).persist(any());
        state(SeasonStatus.UPCOMING, 1, null);
        clearInvocations(tx);
        doReturn(new SeasonEvidencePort.Evidence(SeasonEvidencePort.Status.MISSING, 2, 5, 1))
                .when(evidence)
                .unboundMatches(any(), any());
        assertThrows(
                com.sporthub.exception.ConflictException.class,
                () -> writer(START).activate(2, 5, 1, 9));
        verify(tx).rollback(status);
        verify(tx, never()).commit(any());
        when(grants.hasCurrentGrant(any(), anyLong(), any())).thenReturn(false);
        assertThrows(SecurityException.class, () -> writer(START).activate(2, 5, 1, 9));
        verify(em, never()).persist(any());
    }

    @Test
    void auditFailureAndUnknownCommitCannotReturnReceipt() {
        doThrow(new IllegalStateException("audit failure"))
                .when(em)
                .persist(any(RankSeasonLifecycleAuditEntity.class));
        assertThrows(IllegalStateException.class, () -> writer(START).activate(2, 5, 1, 9));
        verify(tx).rollback(status);
        verify(tx, never()).commit(any());
        reset(em);
        when(em.getEntityManagerFactory()).thenReturn(mock(EntityManagerFactory.class));

        state(SeasonStatus.ACTIVE, 2, START);
        when(em.createQuery(anyString(), eq(Long.class))).thenReturn(ids);
        doThrow(new TransactionSystemException("unknown commit")).when(tx).commit(status);
        assertThrows(RankPersistenceException.class, () -> writer(START).activate(2, 5, 2, 9));
    }

    @Test
    void truthfulLegacyAdapterNeverReturnsVerifiedEvenIfColumnsAppear() {
        var query = mock(Query.class);
        when(em.createNativeQuery(anyString())).thenReturn(query);
        var adapter = new JpaSeasonMatchEvidence(em);
        var context =
                new SeasonLifecycleStore.Context(
                        2, true, true, List.of(), List.of(), List.of(), Set.of());
        var row = new SeasonLifecyclePolicy.State(season.snapshot(), 1, "Season", 0);
        when(query.getSingleResult()).thenReturn(0L);
        assertEquals(
                SeasonEvidencePort.Status.MISSING, adapter.unboundMatches(context, row).status());
        when(query.getSingleResult()).thenReturn(4L);
        assertEquals(
                SeasonEvidencePort.Status.UNKNOWN, adapter.unboundMatches(context, row).status());
    }

    @Test
    void persistedGrantAdapterRequiresActiveAccountAndExactGrantInsideTransaction() {
        var account = mock(Query.class);
        var permission = mock(Query.class);
        var roles = mock(Query.class, RETURNS_SELF);
        when(em.createNativeQuery(startsWith("SELECT r.id"))).thenReturn(roles);
        when(em.createNativeQuery(startsWith("SELECT id FROM users"))).thenReturn(account);
        when(em.createNativeQuery(startsWith("SELECT p.id"))).thenReturn(permission);
        when(account.setParameter("actor", 9L)).thenReturn(account);
        when(permission.setParameter("actor", 9L)).thenReturn(permission);
        when(permission.setParameter("grant", "MANAGE_RANK_SEASONS")).thenReturn(permission);
        var c =
                new SeasonLifecycleStore.Context(
                        2, true, true, List.of(), List.of(), List.of(), Set.of());
        var auth = new JpaSeasonAuthorization(em);
        assertThrows(
                IllegalStateException.class,
                () ->
                        auth.hasCurrentGrant(
                                c, 9, SeasonAuthorizationPort.Grant.MANAGE_RANK_SEASONS));
        org.springframework.transaction.support.TransactionSynchronizationManager
                .setActualTransactionActive(true);
        try {
            when(account.getResultList()).thenReturn(List.of(9L));
            when(permission.getResultList()).thenReturn(List.of());
            assertFalse(
                    auth.hasCurrentGrant(c, 9, SeasonAuthorizationPort.Grant.MANAGE_RANK_SEASONS));
            when(permission.getResultList()).thenReturn(List.of(1L));
            assertTrue(
                    auth.hasCurrentGrant(c, 9, SeasonAuthorizationPort.Grant.MANAGE_RANK_SEASONS));
            when(account.getResultList()).thenReturn(List.of());
            assertFalse(
                    auth.hasCurrentGrant(c, 9, SeasonAuthorizationPort.Grant.MANAGE_RANK_SEASONS));
        } finally {
            org.springframework.transaction.support.TransactionSynchronizationManager
                    .setActualTransactionActive(false);
        }
    }
}
