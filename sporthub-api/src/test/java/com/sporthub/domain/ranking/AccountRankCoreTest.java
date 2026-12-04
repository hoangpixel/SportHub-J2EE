package com.sporthub.domain.ranking;

import static org.junit.jupiter.api.Assertions.*;
import com.sporthub.domain.ranking.RankCreationPolicy.Rank;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;

class AccountRankCoreTest {
    static class Port implements RankInitializationParticipant {
        List<Long> sports = List.of(2L, 4L);
        Map<Long, Rank> rows = new HashMap<>();
        long id;

        public void requireAccountTransaction() {}

        public List<Long> lockedActiveSportIds() {
            return sports;
        }

        public Optional<Rank> findRank(long user, long sport) {
            return Optional.ofNullable(rows.get(sport));
        }

        public Rank insertInitialRank(Rank r) {
            var saved =
                    new Rank(
                            ++id,
                            r.userId(),
                            r.sportId(),
                            r.ratingPoints(),
                            r.rankTier(),
                            r.rankedMatches(),
                            r.wins(),
                            r.losses(),
                            r.draws());
            rows.put(r.sportId(), saved);
            return saved;
        }
    }

    @Test
    void ensureMissingIsIdempotentAndUsesSharedDefaults() {
        var p = new Port();
        var first = RankCreationCore.initializeAccount(7, p);
        assertEquals(2, first.size());
        assertTrue(first.stream().allMatch(RankCreationCore.Result::createdByRequest));
        var second = RankCreationCore.initializeAccount(7, p);
        assertTrue(second.stream().noneMatch(RankCreationCore.Result::createdByRequest));
        assertEquals(2, p.id);
        assertEquals(0, first.getFirst().rank().ratingPoints());
        assertEquals("IRON", first.getFirst().rank().rankTier());
    }

    @Test
    void wrongOrDuplicateSportOrderFailsBeforeAnyInsert() {
        for (var ids : List.of(List.of(4L, 2L), List.of(2L, 2L), List.of(0L))) {
            var p = new Port();
            p.sports = ids;
            assertThrows(
                    IllegalStateException.class, () -> RankCreationCore.initializeAccount(7, p));
            assertTrue(p.rows.isEmpty());
        }
    }

    @Test
    void existingNonzeroSnapshotIsPreserved() {
        var p = new Port();
        var existing = new Rank(9, 7, 2, 450, "PLATINUM", 20, 9, 10, 1);
        p.rows.put(2L, existing);
        var result = RankCreationCore.initializeAccount(7, p);
        assertSame(existing, result.getFirst().rank());
        assertFalse(result.getFirst().createdByRequest());
        assertEquals(1, p.id);
    }

    @Test
    void serializedConcurrentEnsureHasOneInsertionPerPair() throws Exception {
        var p = new Port();
        var begin = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var a =
                    pool.submit(
                            () -> {
                                begin.await();
                                synchronized (p) {
                                    return RankCreationCore.initializeAccount(7, p);
                                }
                            });
            var b =
                    pool.submit(
                            () -> {
                                begin.await();
                                synchronized (p) {
                                    return RankCreationCore.initializeAccount(7, p);
                                }
                            });
            begin.countDown();
            var results = new ArrayList<>(a.get(5, TimeUnit.SECONDS));
            results.addAll(b.get(5, TimeUnit.SECONDS));
            assertEquals(2, p.rows.size());
            assertEquals(
                    2, results.stream().filter(RankCreationCore.Result::createdByRequest).count());
        } finally {
            pool.shutdownNow();
        }
    }
}
