package com.sporthub.domain.ranking;

import static com.sporthub.domain.ranking.RankCreationPolicy.*;

import com.sporthub.exception.ConflictException;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Pure orchestration, not registered with Spring and not wired to any HTTP endpoint.
 * J2.3B HTTP contract: pre-existing rank -> 409; a committed Result -> 201 with
 * X-SportHub-Rank-Created set to createdByRequest (including false for a race).
 * Invalid caller IDs -> 400; Season/enrollment ConflictException -> explicit local 409 mapping
 * proposed for J2.3B (.NET's Rank controller omits that filter at 5e9a1c6c).
 * Port invariant/unexpected persistence failures -> 500, never a creation receipt.
 * Authentication/current-account checks remain the HTTP adapter's responsibility; no caller userId body.
 */
public final class RankCreationCore {
    private final RankCreationStore store;
    private final Clock clock;

    public RankCreationCore(RankCreationStore store, Clock clock) {
        this.store = Objects.requireNonNull(store);
        this.clock = Objects.requireNonNull(clock);
    }

    public record Result(Rank rank, boolean createdByRequest) {}

    public Result create(long currentUserId, long sportId) {
        requireIdentity(currentUserId, sportId);
        if (store.findRank(currentUserId, sportId).isPresent()) {
            throw new ConflictException("You already have a rank for this sport");
        }
        return store.inSportTransaction(sportId, locked -> {
            var active = seasonBarrier(sportId, locked.seasons());
            var existing = locked.findRank(currentUserId);
            if (existing.isPresent()) {
                Rank rank = existing.get();
                if (rank.id() <= 0 || rank.userId() != currentUserId || rank.sportId() != sportId) {
                    throw new IllegalStateException("Locked rank identity differs from the requested user/sport");
                }
                active.ifPresent(season -> requireMatchingEnrollment(season, rank,
                    locked.findEnrollment(season.id(), currentUserId).orElse(null)));
                // Source Matches validates enrollment time, not wall clock now, for an existing race row.
                return new Result(rank, false);
            }
            Rank rank = locked.insertRank(initialRank(currentUserId, sportId));
            if (!isPersistedInitialRank(rank, currentUserId, sportId)) {
                throw new IllegalStateException("Rank insert did not return a persisted initial rank");
            }
            active.ifPresent(season -> locked.insertEnrollment(newRankEnrollment(season, rank,
                clock.instant().truncatedTo(ChronoUnit.MICROS))));
            return new Result(rank, true);
        });
    }
}
