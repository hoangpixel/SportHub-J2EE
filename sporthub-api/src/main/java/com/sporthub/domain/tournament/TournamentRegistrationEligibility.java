package com.sporthub.domain.tournament;

import com.sporthub.constant.Permissions;
import com.sporthub.domain.team.TeamMembershipPolicy.Status;
import com.sporthub.exception.ConflictException;
import com.sporthub.service.EloPolicy;
import java.time.*;
import java.util.*;

public final class TournamentRegistrationEligibility {
    private TournamentRegistrationEligibility() {}

    public record Actor(long userId, boolean active, Set<String> persistedGrants) {
        public Actor {
            persistedGrants = Set.copyOf(persistedGrants);
        }
    }

    public record Tournament(
            long id,
            long sportId,
            long creatorId,
            boolean ranked,
            LocalDate registrationStart,
            LocalDate registrationEnd,
            String ratingRule,
            Integer minRating,
            Integer maxRating) {}

    public record Team(long id, long sportId, long ownerId, boolean active) {}

    public record Membership(
            long id,
            long teamId,
            long userId,
            Status status,
            long generation,
            long version,
            long acceptedBy,
            Instant invitedAt,
            Instant acceptedAt) {}

    public record Rank(long id, long userId, long sportId, int rating, String tier) {}

    public record Player(long userId, Membership membership, Rank rank) {}

    public record Snapshot(
            long userId, long membershipId, long membershipGeneration, int rating, String tier) {}

    public record SubmissionEligibility(Instant capturedAt, List<Snapshot> snapshots) {
        public SubmissionEligibility {
            snapshots = List.copyOf(snapshots);
        }
    }

    public record Entry(long id, long tournamentId, long teamId, String status, Long version) {}

    public record FrozenCapture(
            long entryId,
            long tournamentId,
            long teamId,
            long sportId,
            long submittedBy,
            Instant submittedAt,
            Instant frozenAt,
            String state,
            int expectedCount,
            List<Snapshot> snapshots) {
        public FrozenCapture {
            snapshots = List.copyOf(snapshots);
        }
    }

    public record ApprovalEligibility(long entryId, long previousVersion, long nextVersion) {}

    public static SubmissionEligibility submission(
            Actor actor,
            Tournament tournament,
            Team team,
            List<Player> players,
            Set<Long> reservedTournamentUsers,
            boolean entryAlreadyExists,
            Instant capturedAt) {
        scope(tournament, team);
        authorize(actor, Permissions.REGISTER_TOURNAMENT, team.ownerId());
        require(team.active(), "TEAM_INACTIVE");
        require(!entryAlreadyExists, "REGISTRATION_ALREADY_EXISTS");
        utcMicros(capturedAt);
        require(tournament.ranked(), "RANKED_TOURNAMENT_REQUIRED");
        require("ALL_MEMBERS".equals(tournament.ratingRule()), "UNSUPPORTED_RATING_ELIGIBILITY");
        require(
                tournament.minRating() == null
                        || tournament.maxRating() == null
                        || tournament.minRating() <= tournament.maxRating(),
                "INVALID_RATING_BOUNDS");
        require(
                tournament.registrationStart() != null
                        && tournament.registrationEnd() != null
                        && !tournament.registrationStart().isAfter(tournament.registrationEnd()),
                "INVALID_REGISTRATION_DATES");
        final Instant start, end;
        try {
            start = tournament.registrationStart().atStartOfDay(ZoneOffset.UTC).toInstant();
            end = tournament.registrationEnd().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        } catch (DateTimeException invalid) {
            throw new ConflictException("INVALID_REGISTRATION_DATES");
        }
        require(
                !capturedAt.isBefore(start) && capturedAt.isBefore(end),
                "REGISTRATION_WINDOW_CLOSED");
        require(
                players != null && !players.isEmpty() && reservedTournamentUsers != null,
                "COMPLETE_ROSTER_INVENTORY_REQUIRED");
        var users = new HashSet<Long>();
        var memberships = new HashSet<Long>();
        var ranks = new HashSet<Long>();
        var snapshots = new ArrayList<Snapshot>();
        for (Player player : players) {
            require(
                    player != null && player.userId() > 0 && users.add(player.userId()),
                    "DUPLICATE_OR_INVALID_PLAYER");
            Membership m = player.membership();
            Rank r = player.rank();
            require(
                    m != null
                            && m.id() > 0
                            && memberships.add(m.id())
                            && m.teamId() == team.id()
                            && m.userId() == player.userId()
                            && m.status() == Status.ACTIVE
                            && m.generation() > 0
                            && m.version() >= m.generation()
                            && m.acceptedBy() == player.userId(),
                    "ACTIVE_ACCEPTED_MEMBERSHIP_REQUIRED");
            require(
                    micros(m.invitedAt())
                            && micros(m.acceptedAt())
                            && !m.acceptedAt().isBefore(m.invitedAt())
                            && !m.acceptedAt().isAfter(capturedAt),
                    "INVALID_MEMBERSHIP_CONSENT_TIME");
            require(
                    r != null
                            && r.id() > 0
                            && ranks.add(r.id())
                            && r.userId() == player.userId()
                            && r.sportId() == tournament.sportId(),
                    "EXISTING_SAME_SPORT_RANK_REQUIRED");
            require(EloPolicy.tier(r.rating()).equals(r.tier()), "INCONSISTENT_RANK_TIER");
            requireRatingWithin(tournament.minRating(), tournament.maxRating(), r.rating());
            require(
                    !reservedTournamentUsers.contains(player.userId()),
                    "PLAYER_ALREADY_RESERVED_IN_TOURNAMENT");
            snapshots.add(
                    new Snapshot(player.userId(), m.id(), m.generation(), r.rating(), r.tier()));
        }
        snapshots.sort(Comparator.comparingLong(Snapshot::userId));
        return new SubmissionEligibility(capturedAt, snapshots);
    }

    public static ApprovalEligibility approval(
            Actor actor,
            Tournament tournament,
            Team team,
            Entry entry,
            FrozenCapture capture,
            long expectedVersion) {
        scope(tournament, team);
        authorize(actor, Permissions.MANAGE_TOURNAMENTS, tournament.creatorId());
        require(tournament.ranked(), "RANKED_TOURNAMENT_REQUIRED");
        require(
                entry != null
                        && entry.id() > 0
                        && entry.tournamentId() == tournament.id()
                        && entry.teamId() == team.id(),
                "REGISTRATION_SCOPE_MISMATCH");
        require("PENDING".equals(entry.status()), "PENDING_REGISTRATION_REQUIRED");
        require(
                entry.version() != null
                        && entry.version() > 0
                        && expectedVersion == entry.version(),
                "REGISTRATION_VERSION_CHANGED_OR_LEGACY");
        require(expectedVersion < Long.MAX_VALUE, "REGISTRATION_VERSION_EXHAUSTED");
        require(
                capture != null
                        && capture.entryId() == entry.id()
                        && capture.tournamentId() == tournament.id()
                        && capture.teamId() == team.id()
                        && capture.sportId() == tournament.sportId()
                        && capture.submittedBy() > 0
                        && "FROZEN".equals(capture.state())
                        && capture.expectedCount() > 0
                        && capture.expectedCount() == capture.snapshots().size()
                        && micros(capture.submittedAt())
                        && capture.submittedAt().equals(capture.frozenAt()),
                "TRUSTED_COMPLETE_FROZEN_CAPTURE_REQUIRED");
        var users = new HashSet<Long>();
        var memberships = new HashSet<Long>();
        for (Snapshot row : capture.snapshots()) {
            require(
                    row != null
                            && row.userId() > 0
                            && row.membershipId() > 0
                            && row.membershipGeneration() > 0
                            && users.add(row.userId())
                            && memberships.add(row.membershipId())
                            && EloPolicy.tier(row.rating()).equals(row.tier()),
                    "CORRUPT_FROZEN_CAPTURE");
        }
        return new ApprovalEligibility(entry.id(), expectedVersion, expectedVersion + 1);
    }

    private static void scope(Tournament tournament, Team team) {
        require(
                tournament != null
                        && team != null
                        && tournament.id() > 0
                        && team.id() > 0
                        && tournament.sportId() > 0
                        && tournament.sportId() == team.sportId()
                        && tournament.creatorId() > 0
                        && team.ownerId() > 0,
                "TOURNAMENT_TEAM_SCOPE_MISMATCH");
    }

    private static void authorize(Actor actor, String grant, long ownerOrCreator) {
        if (actor == null
                || !actor.active()
                || actor.userId() <= 0
                || actor.userId() != ownerOrCreator
                || !actor.persistedGrants().contains(grant))
            throw new SecurityException("PERSISTED_TOURNAMENT_AUTHORITY_REQUIRED");
    }

    private static boolean micros(Instant value) {
        return value != null && value.getNano() % 1000 == 0;
    }

    private static void utcMicros(Instant value) {
        if (!micros(value)) throw new IllegalArgumentException("UTC_MICROSECOND_TIME_REQUIRED");
    }

    private static void require(boolean condition, String code) {
        if (!condition) throw new ConflictException(code);
    }

    public static void requireRatingWithin(Integer minimum, Integer maximum, int rating) {
        require(
                (minimum == null || rating >= minimum) && (maximum == null || rating <= maximum),
                "PLAYER_OUTSIDE_RATING_BOUNDS");
    }
}
