package com.sporthub.domain.ranking;

import static com.sporthub.domain.ranking.RankCreationPolicy.*;

import com.sporthub.exception.ConflictException;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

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
        return store.inSportTransaction(
                sportId,
                locked -> {
                    var active = seasonBarrier(sportId, locked.seasons());
                    var existing = locked.findRank(currentUserId);
                    if (existing.isPresent()) {
                        Rank rank = existing.get();
                        if (rank.id() <= 0
                                || rank.userId() != currentUserId
                                || rank.sportId() != sportId) {
                            throw new IllegalStateException(
                                    "Locked rank identity differs from the requested user/sport");
                        }
                        active.ifPresent(
                                season ->
                                        requireMatchingEnrollment(
                                                season,
                                                rank,
                                                locked.findEnrollment(season.id(), currentUserId)
                                                        .orElse(null)));

                        return new Result(rank, false);
                    }
                    Rank rank = persistInitial(currentUserId, sportId, locked::insertRank);
                    active.ifPresent(
                            season ->
                                    locked.insertEnrollment(
                                            newRankEnrollment(
                                                    season,
                                                    rank,
                                                    clock.instant()
                                                            .truncatedTo(ChronoUnit.MICROS))));
                    return new Result(rank, true);
                });
    }

    public static List<Result> initializeAccount(
            long userId, RankInitializationParticipant participant) {
        if (userId <= 0) throw new IllegalArgumentException("Positive account ID required");
        Objects.requireNonNull(participant).requireAccountTransaction();
        List<Long> sports = List.copyOf(participant.lockedActiveSportIds());
        long previous = 0;
        for (Long sport : sports) {
            if (sport == null || sport <= previous)
                throw new IllegalStateException("Ordered unique ACTIVE Sports required");
            previous = sport;
        }
        var results = new ArrayList<Result>();
        for (long sport : sports) {
            participant.requireAccountTransaction();
            var existing = participant.findRank(userId, sport);
            if (existing.isPresent()) {
                Rank rank = existing.get();
                if (rank.id() <= 0 || rank.userId() != userId || rank.sportId() != sport)
                    throw new IllegalStateException("Existing Rank identity mismatch");
                results.add(new Result(rank, false));
            } else
                results.add(
                        new Result(
                                persistInitial(userId, sport, participant::insertInitialRank),
                                true));
        }
        participant.requireAccountTransaction();
        return List.copyOf(results);
    }

    private static Rank persistInitial(long userId, long sportId, Function<Rank, Rank> insert) {
        Rank rank = insert.apply(initialRank(userId, sportId));
        if (!isPersistedInitialRank(rank, userId, sportId))
            throw new IllegalStateException("Rank insert did not return a persisted initial rank");
        return rank;
    }
}
