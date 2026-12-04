package com.sporthub.service;

import com.sporthub.dto.request.MatchScheduleRequest;
import com.sporthub.entity.Match;
import com.sporthub.exception.ConflictException;
import com.sporthubrank.persistence.MatchCompletionParticipant;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.util.*;
import org.springframework.orm.jpa.JpaTransactionManager;

public final class JpaMatchCourtBookingPolicy implements MatchSchedulePolicy {
    private final EntityManager em;
    private final JpaTransactionManager manager;

    public JpaMatchCourtBookingPolicy(EntityManager em, JpaTransactionManager manager) {
        this.em = Objects.requireNonNull(em);
        this.manager = Objects.requireNonNull(manager);
    }

    private RankDemoCourtGate demoGate;

    public JpaMatchCourtBookingPolicy(
            EntityManager em, JpaTransactionManager manager, RankDemoCourtGate gate) {
        this(em, manager);
        this.demoGate = Objects.requireNonNull(gate);
    }

    @Override
    public void validateAndLock(Match match, MatchScheduleRequest request) {
        new MatchCompletionParticipant(em, manager)
                .run(
                        () -> {
                            if (demoGate == null) {
                                inspect(match, request);
                                throw new ConflictException(
                                        "COURT_BOOKING_ARBITRATION_NOT_VERIFIED");
                            }
                            demoGate.match(match, request.courtId());
                            inspect(match, request);
                            return null;
                        });
    }

    public void inspectPersisted(Match match, MatchScheduleRequest request) {
        new MatchCompletionParticipant(em, manager)
                .run(
                        () -> {
                            inspect(match, request);
                            return null;
                        });
    }

    private void inspect(Match match, MatchScheduleRequest r) {
        need(
                match != null && match.getId() != null && em.contains(match),
                "MANAGED_MATCH_REQUIRED");
        need(
                r != null
                        && r.courtId() != null
                        && r.courtId() > 0
                        && r.startAt() != null
                        && r.endAt() != null
                        && r.endAt().isAfter(r.startAt())
                        && r.startAt().getNano() % 1000 == 0
                        && r.endAt().getNano() % 1000 == 0,
                "EXACT_UTC_RANGE_REQUIRED");

        Object[] p =
                one(
                        "SELECT m.tournament_id,t.sport_id,t.venue_id,t.match_duration_minutes,t.break_duration_minutes,t.start_date,t.end_date,t.status,t.is_ranked,c.sport_id,c.venue_id,c.status,v.status,DATE_FORMAT(v.open_time,'%H:%i:%s.%f'),DATE_FORMAT(v.close_time,'%H:%i:%s.%f'),s.status FROM matches m JOIN tournaments t ON t.id=m.tournament_id JOIN sports s ON s.id=t.sport_id JOIN courts c ON c.id=:court JOIN venues v ON v.id=c.venue_id WHERE m.id=:match",
                        "court", r.courtId(), "match", match.getId());
        need(
                match.getTournament() != null
                        && Objects.equals(match.getTournament().getId(), number(p[0])),
                "MATCH_TOURNAMENT_MISMATCH");
        need(
                number(p[1]).equals(number(p[9]))
                        && (p[2] != null ? number(p[2]).equals(number(p[10])) : demoGate != null),
                "COURT_SPORT_VENUE_MISMATCH");
        need(
                "AVAILABLE".equals(p[11]) && "ACTIVE".equals(p[12]) && "ACTIVE".equals(p[15]),
                "COURT_VENUE_SPORT_UNAVAILABLE");
        need(
                Set.of("UPCOMING", "ONGOING").contains(String.valueOf(p[7])),
                "TOURNAMENT_UNAVAILABLE");
        long duration = positive(p[3], "TOURNAMENT_DURATION_REQUIRED"),
                rest = nonnegative(p[4], "BREAK_CONFIGURATION_REQUIRED");
        need(
                duration <= 1440
                        && rest <= 1440
                        && Duration.between(r.startAt(), r.endAt())
                                .equals(Duration.ofMinutes(duration)),
                "MATCH_DURATION_MISMATCH");
        LocalDate from = date(p[5]), to = date(p[6]);
        need(
                !r.startAt().toLocalDate().isBefore(from)
                        && !r.endAt().minusNanos(1).toLocalDate().isAfter(to),
                "OUTSIDE_TOURNAMENT_DATES");
        LocalDateTime occupiedEnd = r.endAt().plusMinutes(rest);
        LocalDateTime localStart =
                demoGate == null
                        ? r.startAt()
                        : r.startAt()
                                .toInstant(ZoneOffset.UTC)
                                .atZone(RankDemoCourtGate.ZONE)
                                .toLocalDateTime();
        LocalDateTime localEnd =
                demoGate == null
                        ? occupiedEnd
                        : occupiedEnd
                                .toInstant(ZoneOffset.UTC)
                                .atZone(RankDemoCourtGate.ZONE)
                                .toLocalDateTime();

        need(
                localStart.toLocalDate().equals(localEnd.toLocalDate()),
                "OVERNIGHT_HOURS_NOT_DEFINED");
        hours(localStart, localEnd, time(p[13]), time(p[14]), "VENUE_HOURS_CONFLICT");
        List<Object[]> schedules =
                rows(
                        "SELECT day_of_week,DATE_FORMAT(open_time,'%H:%i:%s.%f'),DATE_FORMAT(close_time,'%H:%i:%s.%f'),is_active,available FROM court_schedules WHERE court_id=:court",
                        "court", r.courtId());
        List<Object[]> day =
                schedules.stream()
                        .filter(s -> number(s[0]) == localStart.getDayOfWeek().getValue())
                        .toList();
        need(
                day.size() == 1 && flag(day.getFirst()[3]) && flag(day.getFirst()[4]),
                "COURT_DAY_UNAVAILABLE");
        hours(
                localStart,
                localEnd,
                time(day.getFirst()[1]),
                time(day.getFirst()[2]),
                "COURT_HOURS_CONFLICT");
        if (flag(p[8]) || demoGate != null) {
            Object[] season =
                    one(
                            "SELECT b.sport_id,s.status,DATE_FORMAT(s.start_at,'%Y-%m-%d %H:%i:%s.%f'),DATE_FORMAT(s.end_at,'%Y-%m-%d %H:%i:%s.%f') FROM tournament_season_bindings b JOIN rank_seasons s ON s.id=b.season_id AND s.sport_id=b.sport_id WHERE b.tournament_id=:t",
                            "t", number(p[0]));
            need(
                    number(season[0]).equals(number(p[1]))
                            && "ACTIVE".equals(season[1])
                            && !r.startAt().isBefore(datetime(season[2]))
                            && !r.endAt().isAfter(datetime(season[3])),
                    "SEASON_SCHEDULE_CONFLICT");
        }

        List<Object[]> bookings =
                rows(
                        "SELECT d.booking_date,DATE_FORMAT(s.start_time,'%H:%i:%s.%f'),DATE_FORMAT(s.end_time,'%H:%i:%s.%f'),b.status,b.booking_date FROM booking_details d JOIN bookings b ON b.id=d.booking_id JOIN time_slots s ON s.id=d.time_slot_id WHERE d.court_id=:court AND (b.booking_group_id IS NULL OR b.status NOT IN ('CANCELLED','EXPIRED')) AND d.booking_date BETWEEN :first AND :last",
                        "court",
                        r.courtId(),
                        "first",
                        localStart.toLocalDate().minusDays(1),
                        "last",
                        localEnd.toLocalDate().plusDays(1));
        for (Object[] b : bookings) {
            need(date(b[0]).equals(date(b[4])), "BOOKING_DATE_AUTHORITY_MISMATCH");
            LocalDate d = date(b[0]);
            LocalTime start = time(b[1]), end = time(b[2]);
            need(start != null && end != null && end.isAfter(start), "UNVERIFIED_BOOKING_INTERVAL");
            need(
                    !overlap(localStart, localEnd, d.atTime(start), d.atTime(end)),
                    "COURT_BOOKING_CONFLICT");
        }

        List<Object[]> others =
                rows(
                        "SELECT m.id,DATE_FORMAT(m.scheduled_start_at,'%Y-%m-%d %H:%i:%s.%f'),DATE_FORMAT(m.scheduled_end_at,'%Y-%m-%d %H:%i:%s.%f'),t.break_duration_minutes,m.status FROM matches m JOIN tournaments t ON t.id=m.tournament_id WHERE m.court_id=:court AND m.id<>:match AND NOT (t.status='CANCELLED' AND m.status IN ('CREATED','SCHEDULED')) AND (m.scheduled_start_at IS NULL OR m.scheduled_end_at IS NULL OR (m.scheduled_start_at<:last AND m.scheduled_end_at>:first))",
                        "court",
                        r.courtId(),
                        "match",
                        match.getId(),
                        "first",
                        r.startAt().minusDays(1),
                        "last",
                        occupiedEnd.plusDays(1));
        for (Object[] other : others) {
            LocalDateTime start = datetime(other[1]), end = datetime(other[2]);
            long gap = nonnegative(other[3], "OTHER_MATCH_BREAK_UNKNOWN");
            need(
                    start != null && end != null && end.isAfter(start) && gap <= 1440,
                    "OTHER_MATCH_SCHEDULE_UNKNOWN");
            need(
                    !overlap(r.startAt(), occupiedEnd, start, end.plusMinutes(gap)),
                    "COURT_MATCH_OR_BREAK_CONFLICT");
        }
    }

    private static void hours(
            LocalDateTime start,
            LocalDateTime end,
            LocalTime open,
            LocalTime close,
            String reason) {
        need(
                open != null
                        && close != null
                        && close.isAfter(open)
                        && !start.toLocalTime().isBefore(open)
                        && !end.toLocalTime().isAfter(close),
                reason);
    }

    static boolean overlap(LocalDateTime a, LocalDateTime b, LocalDateTime c, LocalDateTime d) {
        return a.isBefore(d) && c.isBefore(b);
    }

    @SuppressWarnings("unchecked")
    private List<Object[]> rows(String sql, Object... args) {
        var q = em.createNativeQuery(sql);
        for (int i = 0; i < args.length; i += 2) q.setParameter((String) args[i], args[i + 1]);
        return q.getResultList();
    }

    private Object[] one(String sql, Object... args) {
        var rows = rows(sql, args);
        need(rows.size() == 1, "PERSISTED_COURT_SCOPE_REQUIRED");
        return rows.getFirst();
    }

    private static Long number(Object v) {
        need(v instanceof Number, "INVALID_PERSISTED_NUMBER");
        return ((Number) v).longValue();
    }

    private static long positive(Object v, String reason) {
        long n = number(v);
        need(n > 0, reason);
        return n;
    }

    private static long nonnegative(Object v, String reason) {
        long n = number(v);
        need(n >= 0, reason);
        return n;
    }

    private static boolean flag(Object v) {
        return Boolean.TRUE.equals(v)
                || v instanceof Number n && n.intValue() == 1
                || v instanceof byte[] bytes && bytes.length == 1 && bytes[0] == 1;
    }

    private static LocalDate date(Object v) {
        need(v != null, "PERSISTED_DATE_REQUIRED");
        return LocalDate.parse(v.toString());
    }

    private static LocalTime time(Object v) {
        return v == null ? null : LocalTime.parse(v.toString());
    }

    private static LocalDateTime datetime(Object v) {
        return v == null ? null : LocalDateTime.parse(v.toString().replace(' ', 'T'));
    }

    private static void need(boolean okay, String reason) {
        if (!okay) throw new ConflictException(reason);
    }
}
