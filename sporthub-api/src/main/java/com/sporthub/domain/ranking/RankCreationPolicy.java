package com.sporthub.domain.ranking;

import com.sporthub.exception.ConflictException;
import com.sporthub.service.EloPolicy;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public final class RankCreationPolicy {
    private RankCreationPolicy() {}

    public enum SeasonStatus {
        UPCOMING,
        ACTIVE,
        CLOSING,
        CLOSED,
        VOIDED
    }

    public enum EnrollmentSource {
        FRESH_START,
        NEW_RANK,
        LEGACY_CARRY_FORWARD
    }

    public record Rank(
            long id,
            long userId,
            long sportId,
            int ratingPoints,
            String rankTier,
            int rankedMatches,
            int wins,
            int losses,
            int draws) {}

    public record Season(
            long id,
            long sportId,
            SeasonStatus status,
            int version,
            Instant startAt,
            Instant endAt,
            Instant enrollmentActivatedAt) {}

    public record Enrollment(
            long seasonId,
            long sportId,
            long userId,
            long userSportRankId,
            int activationVersion,
            int initialRating,
            String initialRankTier,
            int baselineRankedMatches,
            int baselineWins,
            int baselineLosses,
            int baselineDraws,
            EnrollmentSource enrollmentSource,
            Instant enrolledAt,
            Instant createdAt) {}

    public static Rank initialRank(long userId, long sportId) {
        requireIdentity(userId, sportId);
        return new Rank(0, userId, sportId, 0, "IRON", 0, 0, 0, 0);
    }

    public static void requireIdentity(long userId, long sportId) {
        if (userId <= 0 || sportId <= 0)
            throw new IllegalArgumentException("Positive user and sport IDs required");
    }

    public static Optional<Season> seasonBarrier(long sportId, List<Season> seasons) {
        if (seasons == null)
            throw new IllegalStateException("Authoritative Season rows are required");
        if (seasons.isEmpty()) return Optional.empty();
        for (Season season : seasons) {
            if (season == null
                    || season.id() <= 0
                    || season.sportId() != sportId
                    || season.status() == null) {
                throw new ConflictException("Invalid Season identity/state");
            }
        }
        var occupying =
                seasons.stream()
                        .filter(
                                s ->
                                        s.status() == SeasonStatus.ACTIVE
                                                || s.status() == SeasonStatus.CLOSING)
                        .toList();
        if (occupying.size() != 1 || occupying.getFirst().status() != SeasonStatus.ACTIVE) {
            throw new ConflictException(
                    "Rank creation requires an ACTIVE Season when Season history exists");
        }
        Season active = occupying.getFirst();
        if (active.version() <= 0
                || !microsecond(active.startAt())
                || !microsecond(active.endAt())
                || !active.startAt().isBefore(active.endAt())
                || !microsecond(active.enrollmentActivatedAt())
                || active.enrollmentActivatedAt().isBefore(active.startAt())
                || !active.enrollmentActivatedAt().isBefore(active.endAt())) {
            throw new ConflictException("ACTIVE Season lacks valid enrollment activation proof");
        }
        return Optional.of(active);
    }

    public static boolean admitsAccountRank(long sportId, List<Season> seasons, Instant occurred) {
        if (seasons == null || !microsecond(occurred))
            throw new IllegalStateException("Authoritative account Season inventory/time required");
        if (seasons.isEmpty()) return true;
        var ids = new java.util.HashSet<Long>();
        for (var s : seasons) {
            if (s == null
                    || s.id() <= 0
                    || s.sportId() != sportId
                    || s.status() == null
                    || !ids.add(s.id())
                    || s.version() <= 0
                    || !microsecond(s.startAt())
                    || !microsecond(s.endAt())
                    || !s.startAt().isBefore(s.endAt()))
                throw new ConflictException("Invalid Season identity/state");
            if (s.status() == SeasonStatus.ACTIVE
                    || s.status() == SeasonStatus.CLOSING
                    || s.status() == SeasonStatus.CLOSED
                    || s.enrollmentActivatedAt() != null)
                seasonBarrier(
                        sportId,
                        List.of(
                                new Season(
                                        s.id(),
                                        sportId,
                                        SeasonStatus.ACTIVE,
                                        s.version(),
                                        s.startAt(),
                                        s.endAt(),
                                        s.enrollmentActivatedAt())));
        }
        var live =
                seasons.stream()
                        .filter(
                                s ->
                                        s.status() == SeasonStatus.ACTIVE
                                                || s.status() == SeasonStatus.CLOSING)
                        .toList();
        if (live.size() > 1) throw new ConflictException("Overlapping live Seasons");
        if (live.isEmpty() || live.getFirst().status() == SeasonStatus.CLOSING) return false;
        var active = seasonBarrier(sportId, seasons).orElseThrow();
        return !occurred.isBefore(active.startAt())
                && occurred.isBefore(active.endAt())
                && !occurred.isBefore(active.enrollmentActivatedAt());
    }

    public static boolean isPersistedInitialRank(Rank rank, long userId, long sportId) {
        return rank != null
                && rank.id() > 0
                && rank.userId() > 0
                && rank.sportId() > 0
                && rank.userId() == userId
                && rank.sportId() == sportId
                && rank.ratingPoints() == 0
                && "IRON".equals(rank.rankTier())
                && rank.rankedMatches() == 0
                && rank.wins() == 0
                && rank.losses() == 0
                && rank.draws() == 0;
    }

    public static Enrollment newRankEnrollment(Season season, Rank persistedRank, Instant now) {
        seasonBarrier(season.sportId(), List.of(season));
        if (!isPersistedInitialRank(persistedRank, persistedRank.userId(), season.sportId())) {
            throw new IllegalArgumentException(
                    "NEW_RANK requires a persisted 0/IRON rank with zero counters");
        }
        if (!microsecond(now)
                || now.isBefore(season.startAt())
                || !now.isBefore(season.endAt())
                || now.isBefore(season.enrollmentActivatedAt())) {
            String reason =
                    !microsecond(now)
                            ? "INVALID_TIME_PRECISION"
                            : now.isBefore(season.startAt())
                                    ? "BEFORE_SEASON_START"
                                    : !now.isBefore(season.endAt())
                                            ? "SEASON_ENDED"
                                            : "BEFORE_ACTIVATION";
            throw new ConflictException(
                    "NEW_RANK enrollment requires the ACTIVE interval and completed proof"
                            + " [reason="
                            + reason
                            + ", sport="
                            + season.sportId()
                            + ", season="
                            + season.id()
                            + ", now="
                            + now
                            + ", start="
                            + season.startAt()
                            + ", end="
                            + season.endAt()
                            + ", activated="
                            + season.enrollmentActivatedAt()
                            + "]");
        }
        return new Enrollment(
                season.id(),
                season.sportId(),
                persistedRank.userId(),
                persistedRank.id(),
                season.version(),
                persistedRank.ratingPoints(),
                persistedRank.rankTier(),
                persistedRank.rankedMatches(),
                persistedRank.wins(),
                persistedRank.losses(),
                persistedRank.draws(),
                EnrollmentSource.NEW_RANK,
                now,
                now);
    }

    public static void requireMatchingEnrollment(Season season, Rank rank, Enrollment e) {
        if (e == null
                || rank == null
                || rank.id() <= 0
                || e.seasonId() != season.id()
                || e.sportId() != season.sportId()
                || e.sportId() != rank.sportId()
                || e.userId() != rank.userId()
                || e.userSportRankId() != rank.id()
                || e.activationVersion() <= 0
                || (season.status() == SeasonStatus.ACTIVE
                        ? e.activationVersion() != season.version()
                        : e.activationVersion() >= season.version())
                || !microsecond(season.enrollmentActivatedAt())
                || !microsecond(e.enrolledAt())
                || !e.enrolledAt().equals(e.createdAt())
                || e.enrolledAt().isBefore(season.enrollmentActivatedAt())
                || !microsecond(season.startAt())
                || !microsecond(season.endAt())
                || e.enrolledAt().isBefore(season.startAt())
                || !e.enrolledAt().isBefore(season.endAt())
                || !EloPolicy.tier(e.initialRating()).equals(e.initialRankTier())
                || e.enrollmentSource() == null
                || !validCounters(
                        e.baselineRankedMatches(),
                        e.baselineWins(),
                        e.baselineLosses(),
                        e.baselineDraws())
                || (e.enrollmentSource() == EnrollmentSource.LEGACY_CARRY_FORWARD
                        ? e.baselineRankedMatches() == 0
                        : e.baselineRankedMatches() != 0)
                || !EloPolicy.tier(rank.ratingPoints()).equals(rank.rankTier())
                || !validCounters(rank.rankedMatches(), rank.wins(), rank.losses(), rank.draws())
                || rank.rankedMatches() < e.baselineRankedMatches()
                || rank.wins() < e.baselineWins()
                || rank.losses() < e.baselineLosses()
                || rank.draws() < e.baselineDraws()) {
            throw new ConflictException(
                    "Existing rank has no valid Season enrollment; no automatic bootstrap");
        }
    }

    public static boolean validCounters(int matches, int wins, int losses, int draws) {
        return matches >= 0
                && wins >= 0
                && losses >= 0
                && draws >= 0
                && (long) wins + losses + draws == matches;
    }

    private static boolean microsecond(Instant value) {
        return value != null && value.getNano() % 1000 == 0;
    }
}
