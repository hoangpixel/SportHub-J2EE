package com.sporthubrank.persistence;

import static com.sporthub.domain.ranking.RankCreationPolicy.*;
import static com.sporthubrank.persistence.RankPersistenceException.Kind.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.sporthub.domain.ranking.RankCreationCore;
import com.sporthub.entity.Sport;
import com.sporthub.entity.User;
import com.sporthub.entity.UserSportRank;
import com.sporthub.exception.ConflictException;
import com.sporthub.repository.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.LockModeType;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.sql.Timestamp;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.hibernate.Session;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.*;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class JpaRankCreationStoreTest {
    private static final Instant START = Instant.parse("2026-11-23T08:00:00Z");
    private static final Instant NOW = START.plusSeconds(1800);
    private final EntityManager em = mock(EntityManager.class);
    private final EntityManagerFactory factory = mock(EntityManagerFactory.class);
    private final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    private final TransactionStatus status = new SimpleTransactionStatus(true);
    private final SportRepository sports = mock(SportRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final UserSportRankRepository ranks = mock(UserSportRankRepository.class);
    private final RankSeasonJpaRepository seasons = mock(RankSeasonJpaRepository.class);
    private final UserSeasonEnrollmentJpaRepository enrollments =
            mock(UserSeasonEnrollmentJpaRepository.class);
    private final Sport sport = new Sport();
    private final User user = new User();
    private RankSeasonEntity active;
    private JpaRankCreationStore store;
    private RankCreationCore core;

    @BeforeEach
    void setup() {
        sport.setId(2L);
        user.setId(7L);
        when(em.getEntityManagerFactory()).thenReturn(factory);
        when(manager.getTransaction(any(TransactionDefinition.class))).thenReturn(status);
        when(sports.findLockedById(2L)).thenReturn(Optional.of(sport));
        when(users.findLockedById(7L)).thenReturn(Optional.of(user));
        when(ranks.findByUser_IdAndSport_Id(7L, 2L)).thenReturn(Optional.empty());
        when(ranks.findLockedByUserAndSport(7L, 2L)).thenReturn(Optional.empty());
        active = new RankSeasonEntity();
        ReflectionTestUtils.setField(active, "id", 5L);
        ReflectionTestUtils.setField(active, "sportId", 2L);
        ReflectionTestUtils.setField(active, "status", SeasonStatus.ACTIVE);
        ReflectionTestUtils.setField(active, "version", 2);
        ReflectionTestUtils.setField(active, "startAt", START);
        ReflectionTestUtils.setField(active, "endAt", START.plusSeconds(3600));
        ReflectionTestUtils.setField(active, "enrollmentActivatedAt", START);
        when(seasons.lockLive(eq(2L), anyCollection())).thenReturn(List.of(active));
        when(seasons.findBySportIdOrderByIdAsc(2L)).thenReturn(List.of(active));
        when(ranks.saveAndFlush(any(UserSportRank.class)))
                .thenAnswer(
                        call -> {
                            UserSportRank rank = call.getArgument(0);
                            rank.setId(42L);
                            return rank;
                        });
        when(enrollments.saveAndFlush(any(UserSeasonEnrollmentEntity.class)))
                .thenAnswer(
                        call -> {
                            UserSeasonEnrollmentEntity enrollment = call.getArgument(0);
                            ReflectionTestUtils.setField(enrollment, "id", 81L);
                            return enrollment;
                        });
        store = new JpaRankCreationStore(em, manager, sports, users, ranks, seasons, enrollments);
        core = new RankCreationCore(store, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void activeCreationLocksInOrderAndCommitsBothInsertsBeforeReturningReceipt() throws Exception {

        assertFalse(RankSeasonEntity.class.getPackageName().startsWith("com.sporthub."));
        assertFalse(UserSeasonEnrollmentEntity.class.getPackageName().startsWith("com.sporthub."));
        assertEquals(
                java.sql.Types.VARCHAR,
                RankSeasonEntity.class
                        .getDeclaredField("status")
                        .getAnnotation(org.hibernate.annotations.JdbcTypeCode.class)
                        .value());
        assertEquals(
                java.sql.Types.VARCHAR,
                UserSeasonEnrollmentEntity.class
                        .getDeclaredField("enrollmentSource")
                        .getAnnotation(org.hibernate.annotations.JdbcTypeCode.class)
                        .value());
        assertNotNull(
                UserSeasonEnrollmentEntity.class.getAnnotation(
                        org.hibernate.annotations.Immutable.class));
        var result = core.create(7, 2);
        assertTrue(result.createdByRequest());
        assertEquals(initialRank(7, 2).ratingPoints(), result.rank().ratingPoints());
        var order = inOrder(manager, em, sports, seasons, users, ranks, enrollments);
        order.verify(ranks).findByUser_IdAndSport_Id(7L, 2L);
        var definition = ArgumentCaptor.forClass(TransactionDefinition.class);
        order.verify(manager).getTransaction(definition.capture());
        assertEquals(
                TransactionDefinition.ISOLATION_READ_COMMITTED,
                definition.getValue().getIsolationLevel());
        assertEquals(
                TransactionDefinition.PROPAGATION_REQUIRED,
                definition.getValue().getPropagationBehavior());
        order.verify(em).clear();
        order.verify(sports).findLockedById(2L);
        order.verify(em).refresh(sport, LockModeType.PESSIMISTIC_WRITE);
        order.verify(seasons).lockLive(2L, List.of(SeasonStatus.ACTIVE, SeasonStatus.CLOSING));
        order.verify(em).refresh(active, LockModeType.PESSIMISTIC_WRITE);
        order.verify(seasons).findBySportIdOrderByIdAsc(2L);
        order.verify(users).findLockedById(7L);
        order.verify(em).refresh(user, LockModeType.PESSIMISTIC_WRITE);
        order.verify(ranks).findLockedByUserAndSport(7L, 2L);
        var rank = ArgumentCaptor.forClass(UserSportRank.class);
        order.verify(ranks).saveAndFlush(rank.capture());
        assertEquals(0, rank.getValue().getRankedMatches());
        assertEquals("IRON", rank.getValue().getRankTier());
        var enrollment = ArgumentCaptor.forClass(UserSeasonEnrollmentEntity.class);
        order.verify(enrollments).saveAndFlush(enrollment.capture());
        assertEquals(
                new Enrollment(
                        5, 2, 7, 42, 2, 0, "IRON", 0, 0, 0, 0, EnrollmentSource.NEW_RANK, NOW, NOW),
                enrollment.getValue().snapshot());
        order.verify(em).flush();
        order.verify(em).clear();
        order.verify(manager).commit(status);
        verify(manager, never()).rollback(any());
        var converter = new UtcInstantConverter();
        assertEquals(Timestamp.from(NOW), converter.convertToDatabaseColumn(NOW));
        assertEquals(
                NOW, converter.convertToEntityAttribute(converter.convertToDatabaseColumn(NOW)));
        assertThrows(
                IllegalArgumentException.class,
                () -> converter.convertToDatabaseColumn(NOW.plusNanos(1)));
    }

    @Test
    void emptySeasonRowsPermitCreationButMissingTableNeverBecomesAnEmptySeasonList() {
        when(seasons.lockLive(eq(2L), anyCollection())).thenReturn(List.of());
        when(seasons.findBySportIdOrderByIdAsc(2L)).thenReturn(List.of());
        assertTrue(core.create(7, 2).createdByRequest());
        verify(enrollments, never()).saveAndFlush(any());
        clearInvocations(manager, ranks);
        var missing = new DataAccessResourceFailureException("missing table", sql(1146));
        when(seasons.findBySportIdOrderByIdAsc(2L)).thenThrow(missing);
        var failure = assertThrows(RankPersistenceException.class, () -> core.create(7, 2));
        assertEquals(MISSING_SCHEMA, failure.kind());
        assertSame(missing, failure.getCause());
        verify(ranks, never()).saveAndFlush(any());
        verify(manager).rollback(status);
        verify(manager, never()).commit(any());
    }

    private UserSportRank existing() {
        var rank = new UserSportRank();
        rank.setId(99L);
        rank.setUser(user);
        rank.setSport(sport);
        rank.setRatingPoints(-16);
        rank.setRankTier("IRON");
        rank.setRankedMatches(3);
        rank.setWins(1);
        rank.setLosses(2);
        return rank;
    }

    @Test
    void preExistingConflictsButRaceReturnsFalseWithoutResettingTheRank() {
        var existing = existing();
        when(ranks.findByUser_IdAndSport_Id(7L, 2L)).thenReturn(Optional.of(existing));
        assertThrows(ConflictException.class, () -> core.create(7, 2));
        verifyNoInteractions(manager, seasons, enrollments);
        when(ranks.findByUser_IdAndSport_Id(7L, 2L)).thenReturn(Optional.empty());
        when(ranks.findLockedByUserAndSport(7L, 2L)).thenReturn(Optional.of(existing));
        var enrollment =
                new Enrollment(
                        5,
                        2,
                        7,
                        99,
                        2,
                        0,
                        "IRON",
                        0,
                        0,
                        0,
                        0,
                        EnrollmentSource.NEW_RANK,
                        START,
                        START);
        when(enrollments.findBySeasonIdAndUserId(5, 7))
                .thenReturn(Optional.of(UserSeasonEnrollmentEntity.from(enrollment)));
        var result = core.create(7, 2);
        assertFalse(result.createdByRequest());
        assertEquals(-16, result.rank().ratingPoints());
        assertEquals(3, existing.getRankedMatches());
        assertEquals(1, existing.getWins());
        assertEquals(2, existing.getLosses());
        verify(ranks, never()).saveAndFlush(any());
        verify(enrollments, never()).saveAndFlush(any());
        verify(em).refresh(existing, LockModeType.PESSIMISTIC_WRITE);
        verify(manager).commit(status);
    }

    @Test
    void missingEnrollmentRollsBackAndDoesNotBootstrapAnExistingRaceRank() {
        when(ranks.findLockedByUserAndSport(7L, 2L)).thenReturn(Optional.of(existing()));
        when(enrollments.findBySeasonIdAndUserId(5, 7)).thenReturn(Optional.empty());
        assertThrows(ConflictException.class, () -> core.create(7, 2));
        verify(ranks, never()).saveAndFlush(any());
        verify(enrollments, never()).saveAndFlush(any());
        verify(manager).rollback(status);
        verify(manager, never()).commit(any());
    }

    @Test
    void enrollmentConstraintFailureRequestsRollbackAndIsNotAnAutomatic409() {
        var foreignKey = new DataIntegrityViolationException("foreign key", sql(1452));
        doThrow(foreignKey).when(enrollments).saveAndFlush(any(UserSeasonEnrollmentEntity.class));
        var failure = assertThrows(RankPersistenceException.class, () -> core.create(7, 2));
        assertEquals(CONSTRAINT, failure.kind());
        assertSame(foreignKey, failure.getCause());
        var order = inOrder(ranks, enrollments, manager);
        order.verify(ranks).saveAndFlush(any());
        order.verify(enrollments).saveAndFlush(any());
        order.verify(manager).rollback(status);
        verify(manager, never()).commit(any());
    }

    @Test
    void duplicateDeadlockTimeoutAndUnknownErrorsStayDistinctWithoutAutomaticRetries() {
        int[] codes = {1062, 1213, 1205, 9999};
        var kinds = List.of(DUPLICATE_KEY, DEADLOCK, LOCK_TIMEOUT, OTHER);
        for (int i = 0; i < codes.length; i++) {
            clearInvocations(manager, ranks);
            var original = new DataIntegrityViolationException("injected SQL", sql(codes[i]));
            doThrow(original).when(ranks).saveAndFlush(any(UserSportRank.class));
            var failure = assertThrows(RankPersistenceException.class, () -> core.create(7, 2));
            assertEquals(kinds.get(i), failure.kind());
            assertSame(original, failure.getCause());
            verify(ranks, times(1)).saveAndFlush(any());
            verify(manager).rollback(status);
            verify(manager, never()).commit(any());
        }
        assertEquals(CONSTRAINT, RankPersistenceException.classify(sql(3819)));
        assertEquals(CONSTRAINT, RankPersistenceException.classify(sql(1644)));
        assertEquals(
                OTHER,
                RankPersistenceException.classify(new SQLException("not a duplicate", "23000", 0)));
        var chained = new SQLException("wrapper", "HY000", 0);
        chained.setNextException(sql(1062));
        assertEquals(DUPLICATE_KEY, RankPersistenceException.classify(chained));
    }

    @Test
    void ambientOrDirtyContextsAreRejectedBeforeAnyTransactionOrContextClear() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            assertThrows(
                    IllegalStateException.class, () -> store.inSportTransaction(2, scope -> true));
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
        var bound = mock(EntityManager.class);
        var session = mock(Session.class);
        when(bound.unwrap(Session.class)).thenReturn(session);
        when(session.isDirty()).thenReturn(true);
        TransactionSynchronizationManager.bindResource(factory, new EntityManagerHolder(bound));
        try {
            assertThrows(
                    IllegalStateException.class, () -> store.inSportTransaction(2, scope -> true));
        } finally {
            TransactionSynchronizationManager.unbindResource(factory);
        }
        verifyNoInteractions(manager, sports, seasons);
        verify(em, never()).clear();
    }

    @Test
    void failedCommitCannotReturnACreationReceiptOrTriggerAnAutomaticRetry() {
        var commitFailure = new TransactionSystemException("commit acknowledgement failed");
        doThrow(commitFailure).when(manager).commit(status);
        var failure = assertThrows(RankPersistenceException.class, () -> core.create(7, 2));
        assertEquals(OTHER, failure.kind());
        assertSame(commitFailure, failure.getCause());
        verify(ranks, times(1)).saveAndFlush(any());
        verify(enrollments, times(1)).saveAndFlush(any());
        verify(manager, times(1)).commit(status);

        verify(manager, never()).rollback(any());
    }

    private static SQLException sql(int code) {
        return new SQLException("synthetic failure", "HY000", code);
    }

    private JpaSportTransactionRunner runner() {
        return new JpaSportTransactionRunner(em, manager, sports, seasons, users, ranks);
    }

    @Test
    void sharedRunnerLocksRequestedUpcomingAndLiveBeforeRanksAndExpiresScope() {
        var upcoming = new RankSeasonEntity();
        ReflectionTestUtils.setField(upcoming, "id", 6L);
        ReflectionTestUtils.setField(upcoming, "sportId", 2L);
        ReflectionTestUtils.setField(upcoming, "status", SeasonStatus.UPCOMING);
        when(seasons.lockRequestedAndLive(eq(2L), eq(6L), anyCollection()))
                .thenReturn(List.of(active, upcoming));
        when(seasons.findBySportIdOrderByIdAsc(2L)).thenReturn(List.of(active, upcoming));
        var captured =
                new java.util.concurrent.atomic.AtomicReference<JpaSportTransactionRunner.Scope>();
        String result =
                runner().execute(
                                2,
                                6L,
                                scope -> {
                                    captured.set(scope);
                                    assertSame(sport, scope.sport());
                                    assertEquals(List.of(active, upcoming), scope.seasons());
                                    assertTrue(scope.lockRank(7).isEmpty());
                                    assertSame(user, scope.lockedUser(7));
                                    verify(manager, never()).commit(any());
                                    return "prepared";
                                });
        assertEquals("prepared", result);
        var order = inOrder(manager, em, sports, seasons, users, ranks);
        order.verify(manager).getTransaction(any());
        order.verify(em).clear();
        order.verify(sports).findLockedById(2L);
        order.verify(em).refresh(sport, LockModeType.PESSIMISTIC_WRITE);
        order.verify(seasons)
                .lockRequestedAndLive(2L, 6L, List.of(SeasonStatus.ACTIVE, SeasonStatus.CLOSING));
        order.verify(em).refresh(active, LockModeType.PESSIMISTIC_WRITE);
        order.verify(em).refresh(upcoming, LockModeType.PESSIMISTIC_WRITE);
        order.verify(seasons).findBySportIdOrderByIdAsc(2L);
        order.verify(users).findLockedById(7L);
        order.verify(em).refresh(user, LockModeType.PESSIMISTIC_WRITE);
        order.verify(ranks).findLockedByUserAndSport(7L, 2L);
        order.verify(em).flush();
        order.verify(em).clear();
        order.verify(manager).commit(status);
        assertThrows(IllegalStateException.class, () -> captured.get().sport());
        assertThrows(IllegalStateException.class, () -> captured.get().lockRank(7));
        verify(seasons, never()).lockLive(anyLong(), anyCollection());
        verifyNoInteractions(enrollments);
        verify(ranks, never()).saveAndFlush(any());
    }

    @Test
    void sharedRunnerMissingRequestedSeasonNeverExecutesWorkAndRollsBack() {
        when(seasons.lockRequestedAndLive(eq(2L), eq(6L), anyCollection()))
                .thenReturn(List.of(active));
        assertThrows(
                com.sporthub.exception.ResourceNotFoundException.class,
                () ->
                        runner().execute(
                                        2,
                                        6L,
                                        scope -> {
                                            throw new AssertionError("must not execute");
                                        }));
        verify(manager).rollback(status);
        verify(manager, never()).commit(any());
        verifyNoInteractions(users);
        verify(seasons, never()).findBySportIdOrderByIdAsc(anyLong());
    }

    @Test
    void sharedRunnerRejectsDescendingUserLocksAndPreservesFailureWhenClearFails() {
        var original = new IllegalArgumentException("callback failure");
        var cleanup = new IllegalStateException("clear failure");
        doNothing().doThrow(cleanup).when(em).clear();
        var failure =
                assertThrows(
                        IllegalArgumentException.class,
                        () ->
                                runner().execute(
                                                2,
                                                null,
                                                scope -> {
                                                    scope.lockRank(7);
                                                    assertThrows(
                                                            IllegalStateException.class,
                                                            () -> scope.lockRank(3));
                                                    verify(users, never()).findLockedById(3L);
                                                    throw original;
                                                }));
        assertSame(original, failure);
        assertArrayEquals(new Throwable[] {cleanup}, failure.getSuppressed());
        verify(manager).rollback(status);
        verify(manager, never()).commit(any());
    }

    @Test
    void sharedRunnerRejectsJoinedTransactionAndWrongSportSeasonBeforeCallback() {
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus(false));
        assertThrows(IllegalStateException.class, () -> runner().execute(2, null, scope -> true));
        verifyNoInteractions(sports, seasons);
        verify(em, never()).clear();
        when(manager.getTransaction(any())).thenReturn(status);
        ReflectionTestUtils.setField(active, "sportId", 3L);
        assertThrows(IllegalStateException.class, () -> runner().execute(2, null, scope -> true));
        verify(manager, never()).commit(any());
    }
}
