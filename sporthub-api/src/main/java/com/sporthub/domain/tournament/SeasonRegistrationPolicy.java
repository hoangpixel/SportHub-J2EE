package com.sporthub.domain.tournament;

import com.fasterxml.jackson.annotation.JsonFormat;

import com.sporthub.domain.ranking.RankCreationPolicy;
import com.sporthub.domain.ranking.RankCreationPolicy.*;
import com.sporthub.exception.ConflictException;
import java.time.*;
import java.util.*;

public final class SeasonRegistrationPolicy {
    private SeasonRegistrationPolicy() {}

    public enum Operation {
        SUBMIT,
        AMEND,
        APPROVE,
        REJECT
    }

    public record Decision(
            String previousStatus,
            String newStatus,
            long previousVersion,
            long newVersion,
            long nominationVersion,
            boolean capturesRoster,
            String reason) {}

    public record Member(
            long userId,
            long membershipId,
            long generation,
            boolean active,
            Long acceptedBy,
            Instant acceptedAt,
            boolean trustedAcceptanceAudit,
            Rank rank,
            Enrollment enrollment,
            Long enrollmentId) {}

    public record FrozenPlayer(
            @JsonFormat(shape = JsonFormat.Shape.STRING) long userId,
            @JsonFormat(shape = JsonFormat.Shape.STRING) long membershipId,
            @JsonFormat(shape = JsonFormat.Shape.STRING) long generation,
            boolean ranked,
            @JsonFormat(shape = JsonFormat.Shape.STRING) Long rankId,
            @JsonFormat(shape = JsonFormat.Shape.STRING) Long enrollmentId,
            Integer rating,
            String tier) {}

    public static Season active(long sport, List<Season> history) {
        return RankCreationPolicy.seasonBarrier(sport, history)
                .orElseThrow(() -> conflict("ACTIVE_SEASON_REQUIRED"));
    }

    public static void coverage(long sport, Season season, LocalDate start, LocalDate end) {
        require(season != null && season.sportId() == sport, "SEASON_SPORT_MISMATCH");
        if (start == null || end == null || start.isAfter(end) || end.equals(LocalDate.MAX))
            throw new IllegalArgumentException("INVALID_COMPETITION_DATES");

        require(
                !start.isBefore(season.startAt().atOffset(ZoneOffset.UTC).toLocalDate())
                        && end.atStartOfDay(ZoneOffset.UTC).toInstant().isBefore(season.endAt()),
                "TOURNAMENT_OUTSIDE_SEASON");
    }

    public static void matchWindow(
            Instant seasonStart, Instant seasonEnd, Instant start, Instant end) {
        require(
                seasonStart != null
                        && seasonEnd != null
                        && start != null
                        && end != null
                        && seasonStart.isBefore(seasonEnd)
                        && !end.isBefore(start)
                        && !start.isBefore(seasonStart)
                        && start.isBefore(seasonEnd)
                        && !end.isAfter(seasonEnd),
                "OUTSIDE_SEASON_WINDOW");
    }

    public static void registrationOpen(
            String status,
            LocalDate opening,
            LocalDate closing,
            Instant now,
            boolean manuallyClosed) {
        require(!manuallyClosed && "UPCOMING".equals(status), "REGISTRATION_CLOSED");
        require(
                opening != null
                        && closing != null
                        && !opening.isAfter(closing)
                        && !closing.equals(LocalDate.MAX),
                "INVALID_REGISTRATION_WINDOW");
        require(
                !now.isBefore(opening.atStartOfDay(ZoneOffset.UTC).toInstant()),
                "REGISTRATION_NOT_OPEN_YET");
        require(
                now.isBefore(closing.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()),
                "REGISTRATION_WINDOW_ENDED");
    }

    public static List<Long> nominees(List<Long> ids, int minimum, int maximum) {
        if (ids == null
                || ids.isEmpty()
                || ids.size() > 100
                || minimum < 1
                || maximum < minimum
                || ids.size() < minimum
                || ids.size() > maximum
                || ids.stream().anyMatch(v -> v == null || v <= 0)
                || new HashSet<>(ids).size() != ids.size())
            throw new IllegalArgumentException("INVALID_NOMINATIONS");
        return ids.stream().sorted().toList();
    }

    public static Decision transition(
            Operation operation,
            String status,
            long version,
            long nominationVersion,
            long expected,
            long approved,
            long maximum,
            String reason) {
        if (operation == null || expected < 0 || expected == Long.MAX_VALUE)
            throw new IllegalArgumentException("INVALID_COMMAND_VERSION");
        if (operation == Operation.SUBMIT) {
            require(status == null && version == 0 && expected == 0, "DUPLICATE_REGISTRATION");
            return new Decision(null, "PENDING", 0, 1, 1, false, null);
        }
        require(
                "PENDING".equals(status)
                        && expected == version
                        && nominationVersion > 0
                        && nominationVersion <= version,
                "STALE_REGISTRATION");
        long next = Math.addExact(version, 1);
        return switch (operation) {
            case AMEND -> new Decision(status, status, version, next, next, false, null);
            case APPROVE -> {
                require(maximum > 0 && approved >= 0 && approved < maximum, "TOURNAMENT_FULL");
                yield new Decision(
                        status, "APPROVED", version, next, nominationVersion, true, null);
            }
            case REJECT -> {
                if (reason == null
                        || reason.strip().isEmpty()
                        || reason.strip().length() > 500
                        || reason.codePoints().anyMatch(Character::isISOControl))
                    throw new IllegalArgumentException("REJECTION_REASON_REQUIRED");
                yield new Decision(
                        status,
                        "REJECTED",
                        version,
                        next,
                        nominationVersion,
                        false,
                        reason.strip());
            }
            default -> throw new IllegalArgumentException("INVALID_OPERATION");
        };
    }

    public static List<FrozenPlayer> capture(
            boolean ranked,
            Season season,
            long sport,
            List<Long> nominees,
            List<Member> members,
            Instant now) {
        require(
                nominees != null
                        && !nominees.isEmpty()
                        && members != null
                        && now != null
                        && now.getNano() % 1000 == 0
                        && nominees.stream().allMatch(id -> id != null && id > 0)
                        && new HashSet<>(nominees).size() == nominees.size(),
                "INVALID_CAPTURE_INVENTORY");
        var byUser = new HashMap<Long, Member>();
        for (var member : members)
            require(byUser.put(member.userId(), member) == null, "DUPLICATE_MEMBERSHIP");
        require(byUser.keySet().equals(new HashSet<>(nominees)), "INCOMPLETE_ROSTER");
        var result = new ArrayList<FrozenPlayer>();
        for (long id : nominees) {
            var member = byUser.get(id);
            require(
                    member != null
                            && member.active()
                            && member.membershipId() > 0
                            && member.generation() > 0
                            && Objects.equals(member.acceptedBy(), id)
                            && member.acceptedAt() != null
                            && !member.acceptedAt().isAfter(now)
                            && member.trustedAcceptanceAudit(),
                    "TRUSTED_ACTIVE_MEMBERSHIP_REQUIRED");
            if (ranked) {
                require(
                        season != null
                                && season.status() == SeasonStatus.ACTIVE
                                && season.sportId() == sport
                                && season.enrollmentActivatedAt() != null
                                && !now.isBefore(season.enrollmentActivatedAt())
                                && now.isBefore(season.endAt()),
                        "ACTIVE_SEASON_REQUIRED");
                require(
                        member.rank() != null
                                && member.rank().userId() == id
                                && member.rank().sportId() == sport
                                && member.enrollmentId() != null
                                && member.enrollmentId() > 0,
                        "EXISTING_RANK_ENROLLMENT_REQUIRED");
                require(
                        com.sporthub.service.EloPolicy.tier(member.rank().ratingPoints())
                                .equals(member.rank().rankTier()),
                        "INCONSISTENT_RANK_TIER");
                RankCreationPolicy.requireMatchingEnrollment(
                        season, member.rank(), member.enrollment());
                result.add(
                        new FrozenPlayer(
                                id,
                                member.membershipId(),
                                member.generation(),
                                true,
                                member.rank().id(),
                                member.enrollmentId(),
                                member.rank().ratingPoints(),
                                member.rank().rankTier()));
            } else
                result.add(
                        new FrozenPlayer(
                                id,
                                member.membershipId(),
                                member.generation(),
                                false,
                                null,
                                null,
                                null,
                                null));
        }
        return List.copyOf(result);
    }

    public static void require(boolean value, String code) {
        if (!value) throw conflict(code);
    }

    private static ConflictException conflict(String code) {
        return new ConflictException(code);
    }
}
