package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.domain.ranking.*;
import com.sporthub.domain.ranking.RankCreationPolicy.*;
import com.sporthub.entity.*;
import com.sporthub.service.*;
import com.sporthub.repository.*;
import com.sporthub.exception.ConflictException;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;

class JpaSeasonTerminalWriterTest {
    final JpaSeasonLifecycleWriterTest base = new JpaSeasonLifecycleWriterTest();
    final List<UserSeasonRankResultEntity> snapshots = new ArrayList<>();
    final List<RankSeasonFinalizationAuditEntity> finals = new ArrayList<>();
    final List<RankSeasonVoidAuditEntity> voids = new ArrayList<>();
    List<Object[]> matchRows = List.of(),
            canonicalMatchRows = List.of(),
            canonicalParticipantRows = List.of(),
            totals = List.of(),
            chains = List.of();
    UserSportRank low, high;
    JpaSeasonLifecycleWriter writer;

    @BeforeEach
    void setup() {
        base.setup();
        base.state(SeasonStatus.CLOSING, 3, JpaSeasonLifecycleWriterTest.START);
        base.rank();
        low = base.ranks.findLockedByUserAndSport(7L, 2L).orElseThrow();
        var user = new User();
        user.setId(3L);
        high = new UserSportRank();
        high.setId(33L);
        high.setUser(user);
        high.setSport(base.sport);
        high.setRatingPoints(-1);
        when(base.ids.getResultList()).thenReturn(List.of(3L, 7L));
        when(base.users.findLockedById(3L)).thenReturn(Optional.of(user));
        when(base.ranks.findLockedByUserAndSport(3L, 2L)).thenReturn(Optional.of(high));
        when(base.em.find(UserSportRank.class, 33L)).thenReturn(high);
        when(base.em.find(UserSportRank.class, 77L)).thenReturn(low);
        var start = JpaSeasonLifecycleWriterTest.START;
        when(base.enrollments.findBySeasonIdOrderByUserIdAsc(5L))
                .thenReturn(
                        List.of(
                                UserSeasonEnrollmentEntity.from(
                                        new Enrollment(
                                                5,
                                                2,
                                                3,
                                                33,
                                                2,
                                                -1,
                                                "IRON",
                                                0,
                                                0,
                                                0,
                                                0,
                                                EnrollmentSource.FRESH_START,
                                                start,
                                                start)),
                                UserSeasonEnrollmentEntity.from(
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
                                                start,
                                                start))));
        when(base.audits.findBySeasonIdOrderByIdAsc(5L))
                .thenReturn(
                        List.of(
                                RankSeasonLifecycleAuditEntity.from(
                                        new RankSeasonLifecycleAuditEntity.Data(
                                                5, 2, null, "UPCOMING", 0, 1, "MANUAL", 9L, start)),
                                RankSeasonLifecycleAuditEntity.from(
                                        new RankSeasonLifecycleAuditEntity.Data(
                                                5,
                                                2,
                                                "UPCOMING",
                                                "ACTIVE",
                                                1,
                                                2,
                                                "MANUAL",
                                                9L,
                                                start)),
                                RankSeasonLifecycleAuditEntity.from(
                                        new RankSeasonLifecycleAuditEntity.Data(
                                                5,
                                                2,
                                                "ACTIVE",
                                                "CLOSING",
                                                2,
                                                3,
                                                "MANUAL",
                                                9L,
                                                JpaSeasonLifecycleWriterTest.END))));
        terminalRows(UserSeasonRankResultEntity.class, snapshots);
        terminalRows(RankSeasonFinalizationAuditEntity.class, finals);
        terminalRows(RankSeasonVoidAuditEntity.class, voids);
        when(base.em.createNativeQuery(anyString()))
                .thenAnswer(
                        call -> {
                            String sql = call.getArgument(0);
                            var query = mock(Query.class, RETURNS_SELF);
                            when(query.getResultList())
                                    .thenAnswer(
                                            read ->
                                                    sql.startsWith("SELECT m.id,t.sport_id")
                                                            ? (sql.contains("DATE_FORMAT")
                                                                    ? canonicalMatchRows
                                                                    : matchRows)
                                                            : sql.startsWith(
                                                                            "SELECT p.id,p.match_id")
                                                                    ? canonicalParticipantRows
                                                                    : sql.startsWith(
                                                                                    "SELECT p.user_id,COUNT")
                                                                            ? totals
                                                                            : sql.startsWith(
                                                                                            "SELECT p.user_id,p.rating_before")
                                                                                    ? chains
                                                                                    : List.of());
                            when(query.getSingleResult())
                                    .thenReturn(
                                            sql.contains("information_schema.columns")
                                                    ? 4L
                                                    : sql.contains("rank_season_lifecycle_audits")
                                                            ? 2L
                                                            : 0L);
                            return query;
                        });
        doAnswer(
                        call -> {
                            Object row = call.getArgument(0);
                            ReflectionTestUtils.setField(
                                    row,
                                    "id",
                                    100L + snapshots.size() + finals.size() + voids.size());
                            if (row instanceof UserSeasonRankResultEntity r) snapshots.add(r);
                            else if (row instanceof RankSeasonFinalizationAuditEntity r)
                                finals.add(r);
                            else if (row instanceof RankSeasonVoidAuditEntity r) voids.add(r);
                            return null;
                        })
                .when(base.em)
                .persist(any());
        var runner =
                new JpaSportTransactionRunner(
                        base.em, base.tx, base.sports, base.seasons, base.users, base.ranks);
        var coordinator =
                new JpaMatchSeasonCoordinator(
                        runner,
                        base.em,
                        Clock.fixed(JpaSeasonLifecycleWriterTest.END, ZoneOffset.UTC));
        @SuppressWarnings("unchecked")
        var schedule =
                (org.springframework.beans.factory.ObjectProvider<MatchSchedulePolicy>)
                        mock(org.springframework.beans.factory.ObjectProvider.class);
        var matchWriter =
                new MatchLifecycleService(
                        mock(MatchRepository.class),
                        base.users,
                        mock(RankService.class),
                        new EloService(),
                        mock(MatchHistoryService.class),
                        mock(TournamentRosterGateway.class),
                        base.em,
                        schedule);
        matchWriter.configureSeasonCoordinator(coordinator);
        writer =
                new JpaSeasonLifecycleWriter(
                        base.store,
                        base.em,
                        base.grants,
                        new JpaSeasonMatchEvidence(base.em, coordinator),
                        Clock.fixed(JpaSeasonLifecycleWriterTest.END, ZoneOffset.UTC));

        when(base.em.isJoinedToTransaction()).thenReturn(true);
        doAnswer(
                        call -> {
                            org.springframework.transaction.support
                                    .TransactionSynchronizationManager.setActualTransactionActive(
                                    true);
                            org.springframework.transaction.support
                                    .TransactionSynchronizationManager.bindResource(
                                    base.em.getEntityManagerFactory(),
                                    new org.springframework.orm.jpa.EntityManagerHolder(base.em));
                            return base.status;
                        })
                .when(base.tx)
                .getTransaction(any());
        doAnswer(
                        call -> {
                            org.springframework.transaction.support
                                    .TransactionSynchronizationManager.setActualTransactionActive(
                                    false);
                            org.springframework.transaction.support
                                    .TransactionSynchronizationManager.unbindResourceIfPossible(
                                    base.em.getEntityManagerFactory());
                            return null;
                        })
                .when(base.tx)
                .commit(any());
        doAnswer(
                        call -> {
                            org.springframework.transaction.support
                                    .TransactionSynchronizationManager.setActualTransactionActive(
                                    false);
                            org.springframework.transaction.support
                                    .TransactionSynchronizationManager.unbindResourceIfPossible(
                                    base.em.getEntityManagerFactory());
                            return null;
                        })
                .when(base.tx)
                .rollback(any());
    }

    <T> void terminalRows(Class<T> type, List<T> rows) {
        @SuppressWarnings("unchecked")
        var q = (TypedQuery<T>) mock(TypedQuery.class, RETURNS_SELF);
        when(q.getResultList()).thenAnswer(call -> List.copyOf(rows));
        when(base.em.createQuery(anyString(), eq(type))).thenReturn(q);
    }

    @AfterEach
    void restoreThreadFlag() {
        org.springframework.transaction.support.TransactionSynchronizationManager
                .setActualTransactionActive(false);
        org.springframework.transaction.support.TransactionSynchronizationManager
                .unbindResourceIfPossible(base.em.getEntityManagerFactory());
    }

    String fingerprint(boolean finalize) {
        var evidence = writer.terminalEvidence(2, 5, 9, finalize);
        assertEquals(SeasonEvidencePort.Status.VERIFIED, evidence.scope().status());
        assertTrue(evidence.fingerprint().matches("[0-9A-F]{64}"));
        return evidence.fingerprint();
    }

    @Test
    void finalizeSnapshotsBeforeSignedResetAndPreservesEveryLifetimeCounter() {
        ratedResult();
        String hash = fingerprint(true);
        clearInvocations(base.tx, base.em);
        var observed = new ArrayList<String>();
        doAnswer(
                        call -> {
                            observed.add(
                                    low.getRatingPoints()
                                            + ":"
                                            + high.getRatingPoints()
                                            + ":"
                                            + snapshots.size());
                            return null;
                        })
                .when(base.em)
                .flush();
        var result = writer.finalizeSeason(2, 5, 3, 9, hash, "FINALIZE_SEASON_V1");
        assertTrue(result.changed());
        assertEquals(SeasonStatus.CLOSED, result.status());
        assertEquals(4, result.version());
        assertEquals(
                List.of(3L, 7L),
                snapshots.stream().map(UserSeasonRankResultEntity::getUserId).toList());
        assertEquals(
                List.of(1, 2),
                snapshots.stream().map(UserSeasonRankResultEntity::getFinalPosition).toList());
        assertEquals(
                List.of(11, -113),
                snapshots.stream().map(UserSeasonRankResultEntity::getFinalRating).toList());
        assertEquals(
                List.of(5, -57),
                snapshots.stream()
                        .map(UserSeasonRankResultEntity::getNextSeasonInitialRating)
                        .toList());
        assertEquals("-113:11:2", observed.getFirst());
        assertEquals(-57, low.getRatingPoints());
        assertEquals(5, high.getRatingPoints());
        assertEquals(4, low.getRankedMatches());
        assertEquals(3, low.getWins());
        assertEquals(1, low.getLosses());
        assertEquals(0, low.getDraws());
        assertEquals(1, high.getRankedMatches());
        assertEquals("IRON", low.getRankTier());
        assertEquals(JpaSeasonLifecycleWriterTest.END, base.season.getClosedAt());
        assertEquals(1, finals.size());
        assertEquals(hash, finals.getFirst().getEvidenceFingerprint());
        assertEquals(
                JpaSeasonTerminalWriter.snapshotHash(snapshots),
                finals.getFirst().getSnapshotFingerprint());
        var order = inOrder(base.em, base.tx);
        order.verify(base.em, times(2)).persist(any(UserSeasonRankResultEntity.class));
        order.verify(base.em).flush();
        order.verify(base.em).persist(any(RankSeasonFinalizationAuditEntity.class));
        order.verify(base.tx).commit(base.status);
    }

    @Test
    void finalizedRetryChecksOriginalReceiptAndSnapshotsAndNeverResetsAgain() {
        ratedResult();
        String hash = fingerprint(true);
        var original = writer.finalizeSeason(2, 5, 3, 9, hash, "FINALIZE_SEASON_V1");
        clearInvocations(base.em, base.tx);
        var retry =
                writer.finalizeSeason(
                        2, 5, 3, 9, hash.toLowerCase(Locale.ROOT), "FINALIZE_SEASON_V1");
        assertFalse(retry.changed());
        assertEquals(original.auditId(), retry.auditId());
        assertEquals(-57, low.getRatingPoints());
        verify(base.em, never()).persist(any());
        assertThrows(
                ConflictException.class,
                () -> writer.finalizeSeason(2, 5, 4, 9, hash, "FINALIZE_SEASON_V1"));
        assertThrows(
                ConflictException.class,
                () -> writer.finalizeSeason(2, 5, 3, 9, "F".repeat(64), "FINALIZE_SEASON_V1"));
        ReflectionTestUtils.setField(snapshots.getFirst(), "finalRating", 5);
        assertThrows(
                ConflictException.class,
                () -> writer.finalizeSeason(2, 5, 3, 9, hash, "FINALIZE_SEASON_V1"));
    }

    @Test
    void snapshotFailureRequestsRollbackBeforeAnyResetOrSuccess() {
        ratedResult();
        String hash = fingerprint(true);
        clearInvocations(base.tx);
        doThrow(new IllegalStateException("snapshot failure"))
                .when(base.em)
                .persist(any(UserSeasonRankResultEntity.class));
        assertThrows(
                IllegalStateException.class,
                () -> writer.finalizeSeason(2, 5, 3, 9, hash, "FINALIZE_SEASON_V1"));
        assertEquals(-113, low.getRatingPoints());
        assertEquals(SeasonStatus.CLOSING, base.season.getStatus());
        verify(base.tx).rollback(base.status);
        verify(base.tx, never()).commit(any());
    }

    @Test
    void auditFailureAfterResetRequestsRollbackAndCannotReturnReceipt() {
        ratedResult();
        String hash = fingerprint(true);
        clearInvocations(base.tx);
        doAnswer(
                        call -> {
                            assertEquals(-57, low.getRatingPoints());
                            assertEquals(2, snapshots.size());
                            throw new IllegalStateException("audit failure");
                        })
                .when(base.em)
                .persist(any(RankSeasonFinalizationAuditEntity.class));
        assertThrows(
                IllegalStateException.class,
                () -> writer.finalizeSeason(2, 5, 3, 9, hash, "FINALIZE_SEASON_V1"));
        verify(base.tx).rollback(base.status);
        verify(base.tx, never()).commit(any());
    }

    @Test
    void voidUsesRealEmptyInventoryAndKeepsRanksAndLifetimeWithIdempotentReceipt() {
        String hash = fingerprint(false);
        var result = writer.voidSeason(2, 5, 3, 9, hash, "\u00a0 Empty season \u0085");
        assertEquals(SeasonStatus.VOIDED, result.status());
        assertEquals(4, result.version());
        assertEquals(-101, low.getRatingPoints());
        assertEquals(3, low.getWins());
        assertEquals(3, low.getRankedMatches());
        assertTrue(snapshots.isEmpty());
        assertTrue(finals.isEmpty());
        assertEquals(1, voids.size());
        assertEquals("A", voids.getFirst().getEmptyClassification());
        assertEquals("Empty season", voids.getFirst().getReason());
        assertEquals(base.season.getVoidedAt(), voids.getFirst().getCreatedAt());
        clearInvocations(base.em);
        assertFalse(writer.voidSeason(2, 5, 3, 9, hash, "Empty season").changed());
        verify(base.em, never()).persist(any());
        assertThrows(
                ConflictException.class,
                () -> writer.voidSeason(2, 5, 3, 9, hash, "Different reason"));
    }

    @Test
    void voidRejectsRatedSequenceAndChangedBaselinesWithoutWrites() {
        String hash = fingerprint(false);
        ReflectionTestUtils.setField(base.season, "resultSequence", 1L);
        assertThrows(ConflictException.class, () -> writer.voidSeason(2, 5, 3, 9, hash, "Empty"));
        verify(base.em, never()).persist(any());
        ReflectionTestUtils.setField(base.season, "resultSequence", 0L);
        low.setRatingPoints(-100);
        assertThrows(ConflictException.class, () -> writer.voidSeason(2, 5, 3, 9, hash, "Empty"));
        verify(base.em, never()).persist(any());
    }

    @Test
    void mismatchedEvidenceAndRevokedGrantCannotWriteAndRetryNeedsCurrentGrant() {
        ratedResult();
        String hash = fingerprint(true);
        assertThrows(
                ConflictException.class,
                () -> writer.finalizeSeason(2, 5, 3, 9, "0".repeat(64), "FINALIZE_SEASON_V1"));
        verify(base.em, never()).persist(any());
        writer.finalizeSeason(2, 5, 3, 9, hash, "FINALIZE_SEASON_V1");
        when(base.grants.hasCurrentGrant(any(), anyLong(), any())).thenReturn(false);
        assertThrows(
                SecurityException.class,
                () -> writer.finalizeSeason(2, 5, 3, 9, hash, "FINALIZE_SEASON_V1"));
    }

    void useCurrentPersistedAdminAuthorization() {
        var active = mock(Query.class, RETURNS_SELF);
        var admin = mock(Query.class, RETURNS_SELF);
        when(active.getResultList()).thenReturn(List.of(9L));
        when(admin.getResultList()).thenReturn(List.of(1L));
        when(base.em.createNativeQuery(startsWith("SELECT id FROM users"))).thenReturn(active);
        when(base.em.createNativeQuery(startsWith("SELECT r.id FROM roles"))).thenReturn(admin);
        writer =
                new JpaSeasonLifecycleWriter(
                        base.store,
                        base.em,
                        new JpaSeasonAuthorization(base.em),
                        (SeasonEvidencePort) ReflectionTestUtils.getField(writer, "evidence"),
                        Clock.fixed(JpaSeasonLifecycleWriterTest.END, ZoneOffset.UTC));
    }

    @Test
    void persistedAdminCannotBypassEmptySeasonGuard() {
        useCurrentPersistedAdminAuthorization();
        assertFinalizationRejectedWithoutMutation();
        verify(base.em, atLeastOnce()).createNativeQuery(startsWith("SELECT r.id FROM roles"));
    }

    @Test
    void persistedAdminCannotBypassEloReplayIntegrity() {
        useCurrentPersistedAdminAuthorization();
        ratedResult();
        high.setRatingPoints(12);
        canonicalParticipantRows.get(0)[6] = 13;
        canonicalParticipantRows.get(0)[7] = 12;
        totals =
                List.of(
                        new Object[] {3L, 1L, 1L, 0L, 0L, 13L},
                        new Object[] {7L, 1L, 0L, 1L, 0L, -12L});
        chains =
                List.of(
                        new Object[] {3L, -1, 13, 12, "IRON", "IRON"},
                        new Object[] {7L, -101, -12, -113, "IRON", "IRON"});
        assertFinalizationRejectedWithoutMutation(rawCanonicalFingerprint());
    }

    @Test
    void persistedAdminCannotBypassStaleVersionOrFingerprint() {
        useCurrentPersistedAdminAuthorization();
        ratedResult();
        String hash = fingerprint(true);
        var before = List.of(high.getRatingPoints(), low.getRatingPoints());
        clearInvocations(base.em, base.tx);
        assertThrows(
                ConflictException.class,
                () -> writer.finalizeSeason(2, 5, 2, 9, hash, "FINALIZE_SEASON_V1"));
        assertThrows(
                ConflictException.class,
                () -> writer.finalizeSeason(2, 5, 3, 9, "0".repeat(64), "FINALIZE_SEASON_V1"));
        assertEquals(before, List.of(high.getRatingPoints(), low.getRatingPoints()));
        assertEquals(SeasonStatus.CLOSING, base.season.getStatus());
        assertEquals(3, base.season.getVersion());
        assertTrue(snapshots.isEmpty());
        assertTrue(finals.isEmpty());
        verify(base.em, never()).persist(any());
        verify(base.tx, never()).commit(any());
    }

    void ratedResult() {
        ReflectionTestUtils.setField(base.season, "resultSequence", 1L);
        high.setRatingPoints(11);
        high.setRankedMatches(1);
        high.setWins(1);
        low.setRatingPoints(-113);
        low.setRankedMatches(4);
        low.setLosses(1);
        matchRows =
                Collections.singletonList(
                        new Object[] {
                            1L,
                            2L,
                            5L,
                            2,
                            1L,
                            JpaMatchSeasonCoordinator.POLICY,
                            "COMPLETED",
                            JpaSeasonLifecycleWriterTest.END,
                            JpaSeasonLifecycleWriterTest.END,
                            JpaSeasonLifecycleWriterTest.START,
                            11,
                            7,
                            20L,
                            2L,
                            0L,
                            1L,
                            1L
                        });

        canonicalMatchRows =
                Collections.singletonList(
                        new Object[] {
                            1L,
                            2L,
                            5L,
                            2,
                            1L,
                            JpaMatchSeasonCoordinator.POLICY,
                            "COMPLETED",
                            "2026-11-27 08:00:00.000000",
                            "2026-11-27 09:00:00.000000",
                            "2026-11-27 09:00:00.000000",
                            "2026-11-27 09:00:00.000000",
                            9L,
                            11,
                            7,
                            20L,
                            20L,
                            21L
                        });
        canonicalParticipantRows =
                List.of(
                        new Object[] {1001L, 1L, 3L, 20L, "WIN", -1, 12, 11, "IRON", "IRON"},
                        new Object[] {1002L, 1L, 7L, 21L, "LOSS", -101, -12, -113, "IRON", "IRON"});
        totals =
                List.of(
                        new Object[] {3L, 1L, 1L, 0L, 0L, 12L},
                        new Object[] {7L, 1L, 0L, 1L, 0L, -12L});
        chains =
                List.of(
                        new Object[] {3L, -1, 12, 11, "IRON", "IRON"},
                        new Object[] {7L, -101, -12, -113, "IRON", "IRON"});
    }

    @Test
    void ratedFinalizeReconcilesPersistedReceiptsAndSubtractsLifetimeBaselines() {
        ratedResult();
        String hash = fingerprint(true);
        assertEquals(
                hash, fingerprint(true), "Identical persisted evidence has stable fingerprint");
        writer.finalizeSeason(2, 5, 3, 9, hash, "FINALIZE_SEASON_V1");
        assertEquals(5, high.getRatingPoints());
        assertEquals(-57, low.getRatingPoints());
        assertEquals(
                List.of(1, 1),
                snapshots.stream().map(UserSeasonRankResultEntity::getRankedMatches).toList());
        assertEquals(
                List.of(1, 0),
                snapshots.stream().map(UserSeasonRankResultEntity::getWins).toList());
        assertEquals(
                List.of(0, 1),
                snapshots.stream().map(UserSeasonRankResultEntity::getLosses).toList());
        assertEquals(4, low.getRankedMatches());
        assertEquals(3, low.getWins());
        assertEquals(1, low.getLosses());
        assertFalse(writer.finalizeSeason(2, 5, 3, 9, hash, "FINALIZE_SEASON_V1").changed());
    }

    @Test
    void projectedStandingsArePaginatedAndUseTheVerifiedCanonicalResetWithoutWriting() {
        ratedResult();
        var first = writer.inspectFinalization(2, 5, 9, 0, 1);
        var second = writer.inspectFinalization(2, 5, 9, 1, 1);
        assertEquals(SeasonEvidencePort.Status.VERIFIED, first.evidence().scope().status());
        assertEquals(fingerprint(true), first.evidence().fingerprint());
        assertEquals(first.evidence().fingerprint(), second.evidence().fingerprint());
        assertEquals(2, first.total());
        assertEquals(2, second.total());
        assertEquals(1, first.standings().size());
        assertEquals(1, second.standings().size());
        assertEquals(11, first.standings().getFirst().lifetime().ratingPoints());
        assertEquals(5, first.standings().getFirst().nextRating());
        assertEquals(-113, second.standings().getFirst().lifetime().ratingPoints());
        assertEquals(-57, second.standings().getFirst().nextRating());
        assertEquals(11, high.getRatingPoints());
        assertEquals(-113, low.getRatingPoints());
        assertTrue(snapshots.isEmpty());
        assertTrue(finals.isEmpty());
    }

    @Test
    void v2ReceiptSealRunsInsideOriginalOwnerAndFailureRollsBack() {
        ratedResult();
        String hash = fingerprint(true);
        clearInvocations(base.tx);
        assertThrows(
                IllegalStateException.class,
                () ->
                        writer.terminalCommand(
                                2,
                                5,
                                3,
                                9,
                                hash,
                                "FINALIZE_SEASON_V1",
                                null,
                                receipt -> {
                                    verify(base.tx, never()).commit(any());
                                    throw new IllegalStateException("receipt insert failed");
                                }));

        verify(base.tx).rollback(any());
        verify(base.tx, never()).commit(any());
    }

    @Test
    void corruptReceiptChainCannotBeUsedAsTerminalEvidence() {
        ratedResult();
        chains =
                List.of(
                        new Object[] {3L, 0, 15, 15, "IRON", "IRON"},
                        new Object[] {7L, -101, -12, -113, "IRON", "IRON"});
        var result = writer.terminalEvidence(2, 5, 9, true);
        assertEquals(SeasonEvidencePort.Status.BLOCKED, result.scope().status());
        assertNull(result.fingerprint());
        assertThrows(
                ConflictException.class,
                () -> writer.finalizeSeason(2, 5, 3, 9, "A".repeat(64), "FINALIZE_SEASON_V1"));
        verify(base.em, never()).persist(any());
    }

    @Test
    void voidWithoutAnyRanksUsesClassificationBAndNoSnapshots() {
        when(base.ids.getResultList()).thenReturn(List.of());
        when(base.enrollments.findBySeasonIdOrderByUserIdAsc(5L)).thenReturn(List.of());
        var preview = writer.terminalEvidence(2, 5, 9, false);
        assertEquals(SeasonEvidencePort.EmptyClassification.B, preview.classification());
        assertTrue(
                writer.voidSeason(2, 5, 3, 9, preview.fingerprint(), "No enrollments").changed());
        assertEquals("B", voids.getFirst().getEmptyClassification());
        assertTrue(snapshots.isEmpty());
        assertFalse(
                writer.voidSeason(2, 5, 3, 9, preview.fingerprint(), "No enrollments").changed());
    }

    @Test
    void terminalRetriesDoNotOverwriteLaterSeasonRatings() {
        String hash = fingerprint(false);
        writer.voidSeason(2, 5, 3, 9, hash, "Empty");
        low.setRatingPoints(200);
        low.setRankTier("SILVER");
        assertFalse(writer.voidSeason(2, 5, 3, 9, hash, "Empty").changed());
        assertEquals(200, low.getRatingPoints());
    }

    void assertFinalizationRejectedWithoutMutation() {
        assertFinalizationRejectedWithoutMutation("A".repeat(64));
    }

    void assertFinalizationRejectedWithoutMutation(String suppliedFingerprint) {
        var before =
                List.of(
                        low.getRatingPoints(),
                        low.getRankTier(),
                        low.getRankedMatches(),
                        low.getWins(),
                        low.getLosses(),
                        low.getDraws(),
                        high.getRatingPoints(),
                        high.getRankTier(),
                        high.getRankedMatches(),
                        high.getWins(),
                        high.getLosses(),
                        high.getDraws());
        var preview = writer.terminalEvidence(2, 5, 9, true);
        assertNotEquals(SeasonEvidencePort.Status.VERIFIED, preview.scope().status());
        assertNull(preview.fingerprint());
        clearInvocations(base.em, base.tx);
        assertThrows(
                ConflictException.class,
                () -> writer.finalizeSeason(2, 5, 3, 9, suppliedFingerprint, "FINALIZE_SEASON_V1"));
        assertEquals(
                before,
                List.of(
                        low.getRatingPoints(),
                        low.getRankTier(),
                        low.getRankedMatches(),
                        low.getWins(),
                        low.getLosses(),
                        low.getDraws(),
                        high.getRatingPoints(),
                        high.getRankTier(),
                        high.getRankedMatches(),
                        high.getWins(),
                        high.getLosses(),
                        high.getDraws()));
        assertTrue(snapshots.isEmpty());
        assertTrue(finals.isEmpty());
        assertTrue(voids.isEmpty());
        assertEquals(SeasonStatus.CLOSING, base.season.getStatus());
        assertEquals(3, base.season.getVersion());
        assertNull(base.season.getClosedAt());
        assertNull(base.season.getVoidedAt());
        verify(base.em, never()).persist(any());
        verify(base.tx, never()).commit(any());
    }

    @Test
    void emptyMatchInventoryWithExistingBaselinesCannotFinalizeOrReset() {
        assertEquals(2, base.enrollments.findBySeasonIdOrderByUserIdAsc(5L).size());
        assertTrue(matchRows.isEmpty());
        assertTrue(canonicalMatchRows.isEmpty());
        assertFinalizationRejectedWithoutMutation();
    }

    @Test
    void nonemptyStandingsAreNotEvidenceOfRatedActivity() {
        var standings =
                base.store.inspectLocked(
                        2L,
                        5L,
                        c ->
                                SeasonLifecyclePolicy.previewFinalization(
                                        c,
                                        c.history().stream()
                                                .filter(s -> s.season().id() == 5)
                                                .findFirst()
                                                .orElseThrow()));
        assertEquals(2, standings.size());
        assertEquals(
                List.of(-1, -101),
                standings.stream().map(v -> v.lifetime().ratingPoints()).toList());
        assertTrue(snapshots.isEmpty(), "A pure standing preview is not a persisted result");
        assertFinalizationRejectedWithoutMutation();
    }

    @Test
    void sequenceCounterWithoutAnyPersistedMatchesCannotProveActivity() {
        ReflectionTestUtils.setField(base.season, "resultSequence", 1L);
        assertFinalizationRejectedWithoutMutation();
    }

    enum InvalidActivity {
        ZERO_SEQUENCE,
        OTHER_SEASON,
        OTHER_SPORT,
        UNBOUND,
        IN_PROGRESS,
        CANCELLED,
        UNKNOWN_POLICY,
        MISSING_SEQUENCE,
        CANONICAL_OTHER_SEASON,
        CANONICAL_CANCELLED,
        CANONICAL_MISSING
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(InvalidActivity.class)
    void unrelatedUnsupportedOrContradictoryActivityCannotUnlockFinalization(
            InvalidActivity invalid) {
        ratedResult();
        var inventory = matchRows.getFirst();
        var canonical = canonicalMatchRows.getFirst();
        switch (invalid) {
            case ZERO_SEQUENCE -> ReflectionTestUtils.setField(base.season, "resultSequence", 0L);
            case OTHER_SEASON -> inventory[2] = 6L;
            case OTHER_SPORT -> inventory[1] = 99L;
            case UNBOUND -> inventory[2] = null;
            case IN_PROGRESS -> inventory[6] = "IN_PROGRESS";
            case CANCELLED -> inventory[6] = "CANCELLED";
            case UNKNOWN_POLICY -> inventory[5] = "UNAPPROVED_POLICY";
            case MISSING_SEQUENCE -> inventory[4] = null;
            case CANONICAL_OTHER_SEASON -> canonical[2] = 6L;
            case CANONICAL_CANCELLED -> canonical[6] = "CANCELLED";
            case CANONICAL_MISSING -> canonicalMatchRows = List.of();
        }
        assertFinalizationRejectedWithoutMutation();
    }

    String rawCanonicalFingerprint() {
        var fields =
                new ArrayList<Object>(
                        List.of(
                                "JAVA_SEASON_EVIDENCE_V1",
                                "FINALIZE",
                                base.season.snapshot(),
                                base.season.getResultSequence(),
                                "null"));
        base.enrollments.findBySeasonIdOrderByUserIdAsc(5L).forEach(e -> fields.add(e.snapshot()));
        canonicalMatchRows.forEach(r -> fields.addAll(Arrays.asList(r)));
        canonicalParticipantRows.forEach(r -> fields.addAll(Arrays.asList(r)));
        return SeasonFingerprint.hash(fields);
    }

    @Test
    void coherentWrongZeroSumPolicyAndRehashedFingerprintCannotAuthorizeFinalize() {
        ratedResult();
        String valid = fingerprint(true);
        high.setRatingPoints(15);
        low.setRatingPoints(-117);
        canonicalParticipantRows.get(0)[6] = 16;
        canonicalParticipantRows.get(0)[7] = 15;
        canonicalParticipantRows.get(1)[6] = -16;
        canonicalParticipantRows.get(1)[7] = -117;
        totals =
                List.of(
                        new Object[] {3L, 1L, 1L, 0L, 0L, 16L},
                        new Object[] {7L, 1L, 0L, 1L, 0L, -16L});
        chains =
                List.of(
                        new Object[] {3L, -1, 16, 15, "IRON", "IRON"},
                        new Object[] {7L, -101, -16, -117, "IRON", "IRON"});
        assertEquals(
                0,
                (int) canonicalParticipantRows.get(0)[6]
                        + (int) canonicalParticipantRows.get(1)[6]);
        assertEquals(12, new EloService().delta(-1, -101, true));
        String forged = rawCanonicalFingerprint();
        assertNotEquals(valid, forged);
        assertTrue(forged.matches("[0-9A-F]{64}"));
        assertFinalizationRejectedWithoutMutation(forged);
    }

    @Test
    void coherentOneSidedDeltaTamperCannotAuthorizeFinalize() {
        ratedResult();
        high.setRatingPoints(12);
        canonicalParticipantRows.get(0)[6] = 13;
        canonicalParticipantRows.get(0)[7] = 12;
        totals =
                List.of(
                        new Object[] {3L, 1L, 1L, 0L, 0L, 13L},
                        new Object[] {7L, 1L, 0L, 1L, 0L, -12L});
        chains =
                List.of(
                        new Object[] {3L, -1, 13, 12, "IRON", "IRON"},
                        new Object[] {7L, -101, -12, -113, "IRON", "IRON"});
        assertFinalizationRejectedWithoutMutation(rawCanonicalFingerprint());
    }

    enum InvalidReceipt {
        WRONG_MATCH,
        WRONG_USER,
        WRONG_TEAM,
        DUPLICATE_USER,
        DUPLICATE_RECEIPT,
        MISSING_POLICY,
        UNKNOWN_POLICY,
        MISSING_BEFORE,
        MISSING_AFTER,
        MISSING_DELTA,
        MALFORMED_DELTA,
        NONFINITE_DELTA,
        FRACTIONAL_DELTA,
        OUT_OF_INT_RANGE,
        OVERFLOW,
        WRONG_BEFORE_TIER,
        WRONG_AFTER_TIER,
        WRONG_RESULT,
        UNSUPPORTED_DRAW,
        ARITHMETIC,
        MISSING_SIDE,
        CONTRADICTORY_WINNER,
        SHORT_ROW
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(InvalidReceipt.class)
    void malformedOrUnsupportedCanonicalReceiptsFailBeforeFingerprintAndWrites(
            InvalidReceipt invalid) {
        ratedResult();
        var r = canonicalParticipantRows.getFirst();
        switch (invalid) {
            case WRONG_MATCH -> r[1] = 99L;
            case WRONG_USER -> r[2] = 99L;
            case WRONG_TEAM -> r[3] = 99L;
            case DUPLICATE_USER -> canonicalParticipantRows.get(1)[2] = 3L;
            case DUPLICATE_RECEIPT -> canonicalParticipantRows.get(1)[0] = r[0];
            case MISSING_POLICY -> canonicalMatchRows.getFirst()[5] = null;
            case UNKNOWN_POLICY -> canonicalMatchRows.getFirst()[5] = "UNAPPROVED_POLICY";
            case MISSING_BEFORE -> r[5] = null;
            case MISSING_AFTER -> r[7] = null;
            case MISSING_DELTA -> r[6] = null;
            case MALFORMED_DELTA -> r[6] = "12";
            case NONFINITE_DELTA -> r[6] = Double.NaN;
            case FRACTIONAL_DELTA -> r[6] = new java.math.BigDecimal("12.5");
            case OUT_OF_INT_RANGE -> r[5] = (long) Integer.MAX_VALUE + 1;
            case OVERFLOW -> {
                r[5] = Integer.MAX_VALUE;
                r[6] = 16;
                r[7] = Integer.MIN_VALUE + 15;
            }
            case WRONG_BEFORE_TIER -> r[8] = "BRONZE";
            case WRONG_AFTER_TIER -> r[9] = "BRONZE";
            case WRONG_RESULT -> r[4] = "LOSS";
            case UNSUPPORTED_DRAW -> {
                r[4] = "DRAW";
                canonicalMatchRows.getFirst()[13] = 11;
            }
            case ARITHMETIC -> r[7] = 12;
            case MISSING_SIDE -> canonicalParticipantRows = Collections.singletonList(r);
            case CONTRADICTORY_WINNER -> canonicalMatchRows.getFirst()[14] = 21L;
            case SHORT_ROW ->
                    canonicalParticipantRows = Collections.singletonList(new Object[] {1001L, 1L});
        }
        assertFinalizationRejectedWithoutMutation();
    }

    void twoRatedMatches(boolean breakHistoricalBefore) {
        ratedResult();
        ReflectionTestUtils.setField(base.season, "resultSequence", 2L);
        high.setRatingPoints(22);
        high.setRankedMatches(2);
        high.setWins(2);
        low.setRatingPoints(-124);
        low.setRankedMatches(5);
        low.setLosses(2);
        var first = matchRows.getFirst().clone();
        first[0] = 20L;
        first[7] = JpaSeasonLifecycleWriterTest.START.plusSeconds(1800);
        first[8] = first[7];
        var second = matchRows.getFirst().clone();
        second[0] = 10L;
        second[4] = 2L;
        second[9] = JpaSeasonLifecycleWriterTest.START.plusSeconds(1860);
        matchRows = List.of(second, first);
        var firstCanonical = canonicalMatchRows.getFirst().clone();
        firstCanonical[0] = 20L;
        firstCanonical[8] = "2026-11-27 08:30:00.000000";
        firstCanonical[9] = firstCanonical[8];
        firstCanonical[10] = firstCanonical[8];
        var secondCanonical = canonicalMatchRows.getFirst().clone();
        secondCanonical[0] = 10L;
        secondCanonical[4] = 2L;
        secondCanonical[7] = "2026-11-27 08:31:00.000000";
        canonicalMatchRows = List.of(secondCanonical, firstCanonical);
        canonicalParticipantRows =
                List.of(
                        new Object[] {1003L, 10L, 3L, 20L, "WIN", 11, 11, 22, "IRON", "IRON"},
                        new Object[] {1004L, 10L, 7L, 21L, "LOSS", -113, -11, -124, "IRON", "IRON"},
                        new Object[] {1001L, 20L, 3L, 20L, "WIN", -1, 12, 11, "IRON", "IRON"},
                        new Object[] {
                            1002L, 20L, 7L, 21L, "LOSS", -101, -12, -113, "IRON", "IRON"
                        });
        totals =
                List.of(
                        new Object[] {3L, 2L, 2L, 0L, 0L, 23L},
                        new Object[] {7L, 2L, 0L, 2L, 0L, -23L});
        chains =
                List.of(
                        new Object[] {3L, -1, 12, 11, "IRON", "IRON"},
                        new Object[] {7L, -101, -12, -113, "IRON", "IRON"},
                        new Object[] {3L, 11, 11, 22, "IRON", "IRON"},
                        new Object[] {7L, -113, -11, -124, "IRON", "IRON"});
        if (breakHistoricalBefore) {
            canonicalParticipantRows.getFirst()[5] = 12;
            canonicalParticipantRows.getFirst()[6] = 10;
        }
    }

    @Test
    void multipleMatchesReplayHistoricalBeforeInSequenceOrderNotCurrentRankOrMatchId() {
        twoRatedMatches(false);
        assertEquals(11, new EloService().delta(11, -113, true));
        String hash = fingerprint(true);
        assertEquals(hash, rawCanonicalFingerprint());
        var receipt = writer.finalizeSeason(2, 5, 3, 9, hash, "FINALIZE_SEASON_V1");
        assertTrue(receipt.changed());
        assertEquals(11, high.getRatingPoints());
        assertEquals(-62, low.getRatingPoints());
        assertEquals(
                List.of(22, -124),
                snapshots.stream().map(UserSeasonRankResultEntity::getFinalRating).toList());
        assertEquals(
                List.of(2, 2),
                snapshots.stream().map(UserSeasonRankResultEntity::getRankedMatches).toList());
        assertEquals(2, high.getWins());
        assertEquals(3, low.getWins());
        assertEquals(2, low.getLosses());
    }

    @Test
    void laterMatchCoherentBeforeAfterCannotBypassEstablishedCanonicalReceiptChain() {
        twoRatedMatches(true);
        assertEquals(
                22,
                (int) canonicalParticipantRows.getFirst()[5]
                        + (int) canonicalParticipantRows.getFirst()[6]);
        assertFinalizationRejectedWithoutMutation(rawCanonicalFingerprint());
    }

    @Test
    void signedEqualRatingLossAndOddFloorResetRetainTheCanonicalRounding() {
        ratedResult();
        low.setRatingPoints(15);
        low.setWins(4);
        low.setLosses(0);
        high.setRatingPoints(-17);
        high.setWins(0);
        high.setLosses(1);
        var start = JpaSeasonLifecycleWriterTest.START;
        when(base.enrollments.findBySeasonIdOrderByUserIdAsc(5L))
                .thenReturn(
                        List.of(
                                UserSeasonEnrollmentEntity.from(
                                        new Enrollment(
                                                5,
                                                2,
                                                3,
                                                33,
                                                2,
                                                -1,
                                                "IRON",
                                                0,
                                                0,
                                                0,
                                                0,
                                                EnrollmentSource.FRESH_START,
                                                start,
                                                start)),
                                UserSeasonEnrollmentEntity.from(
                                        new Enrollment(
                                                5,
                                                2,
                                                7,
                                                77,
                                                2,
                                                -1,
                                                "IRON",
                                                3,
                                                3,
                                                0,
                                                0,
                                                EnrollmentSource.LEGACY_CARRY_FORWARD,
                                                start,
                                                start))));
        matchRows.getFirst()[10] = 7;
        matchRows.getFirst()[11] = 11;
        matchRows.getFirst()[12] = 21L;
        canonicalMatchRows.getFirst()[12] = 7;
        canonicalMatchRows.getFirst()[13] = 11;
        canonicalMatchRows.getFirst()[14] = 21L;
        canonicalParticipantRows =
                List.of(
                        new Object[] {1001L, 1L, 3L, 20L, "LOSS", -1, -16, -17, "IRON", "IRON"},
                        new Object[] {1002L, 1L, 7L, 21L, "WIN", -1, 16, 15, "IRON", "IRON"});
        totals =
                List.of(
                        new Object[] {3L, 1L, 0L, 1L, 0L, -16L},
                        new Object[] {7L, 1L, 1L, 0L, 0L, 16L});
        chains =
                List.of(
                        new Object[] {3L, -1, -16, -17, "IRON", "IRON"},
                        new Object[] {7L, -1, 16, 15, "IRON", "IRON"});
        assertEquals(-16, new EloService().delta(-1, -1, false));
        String hash = fingerprint(true);
        writer.finalizeSeason(2, 5, 3, 9, hash, "FINALIZE_SEASON_V1");
        assertEquals(-9, high.getRatingPoints());
        assertEquals(7, low.getRatingPoints());
        assertEquals(
                List.of(15, -17),
                snapshots.stream().map(UserSeasonRankResultEntity::getFinalRating).toList());
        assertEquals(4, low.getWins());
        assertEquals(1, high.getLosses());
    }

    @Test
    void unequalTeamSizesUseHistoricalMeansAndFullDeltaForEachPlayer() {
        ratedResult();
        var extraUser = new User();
        extraUser.setId(4L);
        var extra = new UserSportRank();
        extra.setId(44L);
        extra.setUser(extraUser);
        extra.setSport(base.sport);
        extra.setRatingPoints(17);
        extra.setRankTier("IRON");
        extra.setRankedMatches(1);
        extra.setWins(1);
        when(base.ids.getResultList()).thenReturn(List.of(3L, 4L, 7L));
        when(base.users.findLockedById(4L)).thenReturn(Optional.of(extraUser));
        when(base.ranks.findLockedByUserAndSport(4L, 2L)).thenReturn(Optional.of(extra));
        when(base.em.find(UserSportRank.class, 44L)).thenReturn(extra);
        high.setRatingPoints(15);
        low.setRatingPoints(-16);
        var start = JpaSeasonLifecycleWriterTest.START;
        when(base.enrollments.findBySeasonIdOrderByUserIdAsc(5L))
                .thenReturn(
                        List.of(
                                UserSeasonEnrollmentEntity.from(
                                        new Enrollment(
                                                5,
                                                2,
                                                3,
                                                33,
                                                2,
                                                -1,
                                                "IRON",
                                                0,
                                                0,
                                                0,
                                                0,
                                                EnrollmentSource.FRESH_START,
                                                start,
                                                start)),
                                UserSeasonEnrollmentEntity.from(
                                        new Enrollment(
                                                5,
                                                2,
                                                4,
                                                44,
                                                2,
                                                1,
                                                "IRON",
                                                0,
                                                0,
                                                0,
                                                0,
                                                EnrollmentSource.FRESH_START,
                                                start,
                                                start)),
                                UserSeasonEnrollmentEntity.from(
                                        new Enrollment(
                                                5,
                                                2,
                                                7,
                                                77,
                                                2,
                                                0,
                                                "IRON",
                                                3,
                                                3,
                                                0,
                                                0,
                                                EnrollmentSource.LEGACY_CARRY_FORWARD,
                                                start,
                                                start))));
        matchRows.getFirst()[13] = 3L;
        matchRows.getFirst()[15] = 2L;
        canonicalParticipantRows =
                List.of(
                        new Object[] {1001L, 1L, 3L, 20L, "WIN", -1, 16, 15, "IRON", "IRON"},
                        new Object[] {1003L, 1L, 4L, 20L, "WIN", 1, 16, 17, "IRON", "IRON"},
                        new Object[] {1002L, 1L, 7L, 21L, "LOSS", 0, -16, -16, "IRON", "IRON"});
        totals =
                List.of(
                        new Object[] {3L, 1L, 1L, 0L, 0L, 16L},
                        new Object[] {4L, 1L, 1L, 0L, 0L, 16L},
                        new Object[] {7L, 1L, 0L, 1L, 0L, -16L});
        chains =
                List.of(
                        new Object[] {3L, -1, 16, 15, "IRON", "IRON"},
                        new Object[] {4L, 1, 16, 17, "IRON", "IRON"},
                        new Object[] {7L, 0, -16, -16, "IRON", "IRON"});
        assertEquals(16, new EloService().delta(0, 0, true));
        String hash = fingerprint(true);
        assertTrue(writer.finalizeSeason(2, 5, 3, 9, hash, "FINALIZE_SEASON_V1").changed());
        assertEquals(
                List.of(4L, 3L, 7L),
                snapshots.stream().map(UserSeasonRankResultEntity::getUserId).toList());
        assertEquals(
                List.of(8, 7, -8),
                snapshots.stream()
                        .map(UserSeasonRankResultEntity::getNextSeasonInitialRating)
                        .toList());
        assertEquals(4, low.getRankedMatches());
        assertEquals(1, extra.getWins());
    }

    enum InvalidCompletion {
        MISSING_END,
        MISSING_AUTHOR,
        MISSING_START,
        MISSING_RECORDED,
        MISSING_PROCESSED,
        END_BEFORE_START,
        RECORDED_DIFFERS_FROM_END,
        PROCESSED_DIFFERS_FROM_RECORDED,
        MALFORMED_END,
        NON_MICROSECOND_END,
        INVALID_AUTHOR
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(InvalidCompletion.class)
    void incompleteCanonicalCompletionBlocksFingerprintAndFinalizeWithoutMutation(
            InvalidCompletion invalid) {
        ratedResult();
        var canonical = canonicalMatchRows.getFirst();
        switch (invalid) {
            case MISSING_END -> canonical[8] = null;
            case MISSING_AUTHOR -> canonical[11] = null;
            case MISSING_START -> canonical[7] = null;
            case MISSING_RECORDED -> canonical[9] = null;
            case MISSING_PROCESSED -> canonical[10] = null;
            case END_BEFORE_START -> {
                canonical[8] = "2026-11-27 07:59:59.999999";
                canonical[9] = canonical[8];
                canonical[10] = canonical[8];
            }
            case RECORDED_DIFFERS_FROM_END -> canonical[9] = "2026-11-27 09:00:01.000000";
            case PROCESSED_DIFFERS_FROM_RECORDED -> canonical[10] = "2026-11-27 09:00:01.000000";
            case MALFORMED_END -> canonical[8] = "not-a-date";
            case NON_MICROSECOND_END -> canonical[8] = "2026-11-27 09:00:00.000000001";
            case INVALID_AUTHOR -> canonical[11] = 0L;
        }

        assertEquals(17, matchRows.getFirst().length);
        assertEquals(17, canonical.length);
        assertNotSame(matchRows.getFirst(), canonical);
        var result = writer.terminalEvidence(2, 5, 9, true);
        assertEquals(SeasonEvidencePort.Status.BLOCKED, result.scope().status());
        assertNull(result.fingerprint());
        assertThrows(
                ConflictException.class,
                () -> writer.finalizeSeason(2, 5, 3, 9, "A".repeat(64), "FINALIZE_SEASON_V1"));
        assertTrue(snapshots.isEmpty());
        assertTrue(finals.isEmpty());
        assertTrue(voids.isEmpty());
        assertEquals(11, high.getRatingPoints());
        assertEquals(-113, low.getRatingPoints());
        assertEquals(1, high.getRankedMatches());
        assertEquals(4, low.getRankedMatches());
        assertEquals(SeasonStatus.CLOSING, base.season.getStatus());
        assertEquals(3, base.season.getVersion());
        assertNull(base.season.getClosedAt());
        assertNull(base.season.getVoidedAt());
        verify(base.em, never()).persist(any());
    }

    @Test
    void completionAfterSeasonEndIsValidAndFingerprintKeepsItsExistingEncoding() {
        ratedResult();
        var canonical = canonicalMatchRows.getFirst();
        canonical[8] = "2026-11-27 09:00:30.123456";
        canonical[9] = canonical[8];
        canonical[10] = canonical[8];
        var late = JpaSeasonLifecycleWriterTest.END.plusSeconds(30).plusNanos(123456000);
        matchRows.getFirst()[7] = late;
        matchRows.getFirst()[8] = late;
        var port = (SeasonEvidencePort) ReflectionTestUtils.getField(writer, "evidence");
        writer =
                new JpaSeasonLifecycleWriter(
                        base.store,
                        base.em,
                        base.grants,
                        port,
                        Clock.fixed(late.plusSeconds(1), ZoneOffset.UTC));
        String hash = fingerprint(true);
        assertEquals(hash, fingerprint(true));
        var fields =
                new ArrayList<Object>(
                        List.of(
                                "JAVA_SEASON_EVIDENCE_V1",
                                "FINALIZE",
                                base.season.snapshot(),
                                1L,
                                "null"));
        base.enrollments.findBySeasonIdOrderByUserIdAsc(5L).forEach(e -> fields.add(e.snapshot()));
        canonicalMatchRows.forEach(row -> fields.addAll(Arrays.asList(row)));
        canonicalParticipantRows.forEach(row -> fields.addAll(Arrays.asList(row)));
        assertEquals(
                SeasonFingerprint.hash(fields),
                hash,
                "Fingerprint field order/serialization is unchanged");
        assertTrue(writer.finalizeSeason(2, 5, 3, 9, hash, "FINALIZE_SEASON_V1").changed());
        assertEquals(SeasonStatus.CLOSED, base.season.getStatus());
        assertEquals(5, high.getRatingPoints());
        assertEquals(-57, low.getRatingPoints());
    }
}
