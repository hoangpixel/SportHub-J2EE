package com.sporthub.domain.ranking;

import static com.sporthub.domain.ranking.RankCreationPolicy.*;
import static org.junit.jupiter.api.Assertions.*;

import com.sporthub.exception.ConflictException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class RankCreationCoreTest {
    private static final Instant START = Instant.parse("2026-11-23T08:00:00Z");
    private static final Instant NOW = START.plusSeconds(1800);
    private static final Instant END = START.plusSeconds(3600);

    private static Season active() {
        return season(SeasonStatus.ACTIVE, START);
    }

    private static Season season(SeasonStatus status, Instant proof) {
        return new Season(5, 2, status, 2, START, END, proof);
    }

    private static Rank existing() {
        return new Rank(99, 7, 2, -351, "IRON", 31, 21, 10, 0);
    }

    private static Enrollment baseline(
            int version, int matches, int wins, int losses, EnrollmentSource source) {
        return new Enrollment(
                5,
                2,
                7,
                99,
                version,
                350,
                "GOLD",
                matches,
                wins,
                losses,
                0,
                source,
                START.plusSeconds(10),
                START.plusSeconds(10));
    }

    private static RankCreationCore core(Store store, Instant now) {
        return new RankCreationCore(store, Clock.fixed(now, ZoneOffset.UTC));
    }

    @Test
    void noRankAndNoSeasonCreatesOnlyOnePersistedZeroRank() {
        var store = new Store(List.of());
        var result = core(store, NOW).create(7, 2);
        assertTrue(result.createdByRequest());
        assertEquals(new Rank(42, 7, 2, 0, "IRON", 0, 0, 0, 0), result.rank());
        assertNull(store.enrollment);
        assertEquals(1, store.commits);
        assertEquals(
                List.of(
                        "precheck",
                        "lockSport",
                        "lockSeasons",
                        "seasons",
                        "readRank",
                        "insertRank",
                        "commit"),
                store.events);

        assertThrows(
                IllegalArgumentException.class,
                () -> newRankEnrollment(active(), initialRank(7, 2), NOW));
    }

    @Test
    void validActiveSeasonCreatesAtomicNewRankBaselineWithCurrentVersionAndUtcMicros() {
        var closed =
                new Season(
                        4,
                        2,
                        SeasonStatus.CLOSED,
                        4,
                        START.minusSeconds(7200),
                        START.minusSeconds(3600),
                        START.minusSeconds(7200));
        var store = new Store(List.of(closed, active()));
        var result = core(store, NOW.plusNanos(123)).create(7, 2);
        assertTrue(result.createdByRequest());
        assertEquals(
                new Enrollment(
                        5, 2, 7, 42, 2, 0, "IRON", 0, 0, 0, 0, EnrollmentSource.NEW_RANK, NOW, NOW),
                store.enrollment);
        assertEquals(1, store.commits);
        assertEquals(
                List.of(
                        "precheck",
                        "lockSport",
                        "lockSeasons",
                        "seasons",
                        "readRank",
                        "insertRank",
                        "insertEnrollment",
                        "commit"),
                store.events);
        requireMatchingEnrollment(active(), result.rank(), store.enrollment);
    }

    @Test
    void
            preExistingRankConflictsBeforeBarrierWithoutChangingLifetimeCountersOrRepairingEnrollment() {
        var store = new Store(List.of(season(SeasonStatus.CLOSING, START)));
        store.rank = existing();
        assertThrows(ConflictException.class, () -> core(store, NOW).create(7, 2));
        assertEquals(existing(), store.rank);
        assertNull(store.enrollment);
        assertEquals(List.of("precheck"), store.events);
        assertEquals(0, store.commits);
    }

    @Test
    void concurrentCreatorGetsFalseReceiptAndPreservesTheOtherCreatorsRankAndBaseline() {
        var store = new Store(List.of(active()));
        store.rank = existing();
        store.hidePrecheck = true;
        store.enrollment = baseline(2, 20, 10, 10, EnrollmentSource.LEGACY_CARRY_FORWARD);
        var expectedEnrollment = store.enrollment;

        var result = core(store, END).create(7, 2);
        assertFalse(result.createdByRequest());
        assertEquals(existing(), result.rank());
        assertEquals(existing(), store.rank);
        assertEquals(expectedEnrollment, store.enrollment);
        assertFalse(store.events.contains("insertRank"));
        assertFalse(store.events.contains("insertEnrollment"));
        assertEquals(1, store.commits);

        var preSeasonRace = new Store(List.of());
        preSeasonRace.rank = existing();
        preSeasonRace.hidePrecheck = true;
        assertFalse(core(preSeasonRace, NOW).create(7, 2).createdByRequest());
        assertNull(preSeasonRace.enrollment);
    }

    @Test
    void concurrentRankWithMissingOrInvalidEnrollmentIsRejectedWithoutBootstrap() {
        var invalid = new ArrayList<Enrollment>();
        invalid.add(null);
        invalid.add(baseline(1, 20, 10, 10, EnrollmentSource.LEGACY_CARRY_FORWARD));
        invalid.add(baseline(2, 20, 10, 10, EnrollmentSource.NEW_RANK));
        invalid.add(baseline(2, 20, 9, 10, EnrollmentSource.LEGACY_CARRY_FORWARD));
        invalid.add(baseline(2, 32, 22, 10, EnrollmentSource.LEGACY_CARRY_FORWARD));
        var valid = baseline(2, 20, 10, 10, EnrollmentSource.LEGACY_CARRY_FORWARD);
        invalid.add(
                new Enrollment(
                        5,
                        99,
                        7,
                        99,
                        2,
                        350,
                        "GOLD",
                        20,
                        10,
                        10,
                        0,
                        EnrollmentSource.LEGACY_CARRY_FORWARD,
                        valid.enrolledAt(),
                        valid.createdAt()));
        invalid.add(
                new Enrollment(
                        5,
                        2,
                        7,
                        99,
                        2,
                        350,
                        "IRON",
                        20,
                        10,
                        10,
                        0,
                        EnrollmentSource.LEGACY_CARRY_FORWARD,
                        valid.enrolledAt(),
                        valid.createdAt()));
        for (Enrollment enrollment : invalid) {
            var store = new Store(List.of(active()));
            store.rank = existing();
            store.hidePrecheck = true;
            store.enrollment = enrollment;
            assertThrows(ConflictException.class, () -> core(store, NOW).create(7, 2));
            assertEquals(existing(), store.rank);
            assertEquals(enrollment, store.enrollment);
            assertFalse(store.events.contains("insertEnrollment"));
            assertEquals(0, store.commits);
        }
        assertFalse(validCounters(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, 1));
    }

    @Test
    void seasonHistoryWithoutValidActiveProofFailsClosedRatherThanPretendingNoSeasons() {
        for (SeasonStatus status :
                List.of(
                        SeasonStatus.UPCOMING,
                        SeasonStatus.CLOSING,
                        SeasonStatus.CLOSED,
                        SeasonStatus.VOIDED)) {
            var store = new Store(List.of(season(status, START)));
            assertThrows(ConflictException.class, () -> core(store, NOW).create(7, 2));
            assertNull(store.rank);
            assertEquals(0, store.commits);
        }
        for (Season bad :
                List.of(
                        season(SeasonStatus.ACTIVE, null),
                        season(SeasonStatus.ACTIVE, END),
                        new Season(5, 2, SeasonStatus.ACTIVE, 0, START, END, START))) {
            var store = new Store(List.of(bad));
            assertThrows(ConflictException.class, () -> core(store, NOW).create(7, 2));
            assertNull(store.rank);
            assertNull(store.enrollment);
        }
        assertThrows(IllegalStateException.class, () -> seasonBarrier(2, null));
        assertThrows(ConflictException.class, () -> seasonBarrier(2, List.of(active(), active())));
    }

    @Test
    void newEnrollmentUsesHalfOpenWindowAndCannotPrecedeProof() {
        for (Instant outside : List.of(START.minusNanos(1000), END, END.plusSeconds(1))) {
            var store = new Store(List.of(active()));
            assertThrows(ConflictException.class, () -> core(store, outside).create(7, 2));
            assertNull(store.rank);
            assertNull(store.enrollment);
            assertEquals(0, store.commits);
        }
        for (Instant inside : List.of(START, END.minusNanos(1000))) {
            var store = new Store(List.of(active()));
            assertTrue(core(store, inside).create(7, 2).createdByRequest());
            assertEquals(inside, store.enrollment.enrolledAt());
        }
        var futureProof = new Store(List.of(season(SeasonStatus.ACTIVE, NOW.plusSeconds(1))));
        assertThrows(ConflictException.class, () -> core(futureProof, NOW).create(7, 2));
        assertNull(futureProof.rank);
        assertNull(futureProof.enrollment);
        var store = new Store(List.of());
        assertThrows(IllegalArgumentException.class, () -> core(store, NOW).create(0, 2));
        assertTrue(store.events.isEmpty());
    }

    @Test
    void enrollmentOrCommitFailureRollsBackRankAndNeverReturnsSuccessReceipt() {
        for (boolean failureAtCommit : List.of(false, true)) {
            var store = new Store(List.of(active()));
            store.failEnrollment = !failureAtCommit;
            store.failCommit = failureAtCommit;
            assertThrows(IllegalStateException.class, () -> core(store, NOW).create(7, 2));
            assertNull(store.rank);
            assertNull(store.enrollment);
            assertEquals(0, store.commits);
            assertEquals("rollback", store.events.getLast());
        }
    }

    private static final class Store implements RankCreationStore, RankCreationStore.LockedSport {
        private final List<Season> seasons;
        private final List<String> events = new ArrayList<>();
        private Rank rank;
        private Enrollment enrollment;
        private boolean hidePrecheck, failEnrollment, failCommit, transaction;
        private int commits;

        Store(List<Season> seasons) {
            this.seasons = List.copyOf(seasons);
        }

        @Override
        public Optional<Rank> findRank(long userId, long sportId) {
            events.add("precheck");
            return hidePrecheck ? Optional.empty() : Optional.ofNullable(rank);
        }

        @Override
        public synchronized <T> T inSportTransaction(long sportId, Function<LockedSport, T> work) {
            if (transaction) throw new IllegalStateException("Clean transaction required");
            Rank beforeRank = rank;
            Enrollment beforeEnrollment = enrollment;
            transaction = true;
            events.add("lockSport");
            events.add("lockSeasons");
            try {
                T result = work.apply(this);
                if (failCommit) throw new IllegalStateException("Injected commit failure");
                events.add("commit");
                commits++;
                return result;
            } catch (RuntimeException error) {
                rank = beforeRank;
                enrollment = beforeEnrollment;
                events.add("rollback");
                throw error;
            } finally {
                transaction = false;
            }
        }

        private void requireTransaction() {
            assertTrue(transaction, "Operation escaped the Sport transaction");
        }

        @Override
        public List<Season> seasons() {
            requireTransaction();
            events.add("seasons");
            return seasons;
        }

        @Override
        public Optional<Rank> findRank(long userId) {
            requireTransaction();
            events.add("readRank");
            return Optional.ofNullable(rank);
        }

        @Override
        public Optional<Enrollment> findEnrollment(long seasonId, long userId) {
            requireTransaction();
            events.add("readEnrollment");
            return Optional.ofNullable(enrollment);
        }

        @Override
        public Rank insertRank(Rank candidate) {
            requireTransaction();
            events.add("insertRank");
            if (rank != null) throw new IllegalStateException("Unique user/sport violated");
            assertEquals(initialRank(7, 2), candidate);
            rank =
                    new Rank(
                            42,
                            candidate.userId(),
                            candidate.sportId(),
                            candidate.ratingPoints(),
                            candidate.rankTier(),
                            candidate.rankedMatches(),
                            candidate.wins(),
                            candidate.losses(),
                            candidate.draws());
            return rank;
        }

        @Override
        public void insertEnrollment(Enrollment value) {
            requireTransaction();
            events.add("insertEnrollment");
            if (enrollment != null) throw new IllegalStateException("Unique season/user violated");
            assertNotNull(rank);
            assertEquals(rank.id(), value.userSportRankId());
            enrollment = value;
            if (failEnrollment) throw new IllegalStateException("Injected enrollment failure");
        }
    }
}
