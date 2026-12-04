package com.sporthub.service;

import com.sporthub.exception.ForbiddenException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.math.*;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OperationsDashboardService {
    private final JdbcTemplate jdbc;
    private final ContractScope contracts;
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final String BOOKING_FROM =
            " FROM booking_details d JOIN bookings b ON b.id=d.booking_id JOIN courts c ON c.id=d.court_id JOIN venues v ON v.id=c.venue_id JOIN sports s ON s.id=c.sport_id ";

    private static final String VALUE =
            "CASE WHEN b.status IN ('CONFIRMED','PAID','COMPLETED') AND b.subtotal>0 THEN d.unit_price*b.total_amount/b.subtotal ELSE 0 END";

    public record Snapshot(
            LocalDate today,
            LocalDate from,
            LocalDate to,
            Instant generatedAt,
            String scope,
            boolean canViewBookings,
            boolean canViewTournaments,
            boolean canViewMatches,
            long venueCount,
            long activeVenues,
            long courtCount,
            Long todayBookings,
            Long periodBookings,
            BigDecimal confirmedValue,
            BigDecimal averageConfirmedBookingValue,
            List<Map<String, Object>> daily,
            List<Map<String, Object>> bySport,
            List<Map<String, Object>> byVenue,
            List<Map<String, Object>> bookings,
            List<Map<String, Object>> tournaments,
            List<Map<String, Object>> matches,
            List<Map<String, Object>> teams,
            List<HourlyOccupancy> hourlyOccupancy) {}

    public record HourlyOccupancy(
            String time, int rate, long bookedSeconds, long availableSeconds) {}

    private record Scope(
            boolean admin,
            String label,
            String venues,
            boolean bookings,
            boolean tournaments,
            boolean matches) {}

    private Scope scope(Authentication auth) {
        if (auth == null || !auth.isAuthenticated())
            throw new ForbiddenException("Vui lòng đăng nhập.");
        var ids =
                jdbc.queryForList(
                        "SELECT id FROM users WHERE username=? AND status='ACTIVE'",
                        Long.class,
                        auth.getName());
        if (ids.size() != 1) throw new ForbiddenException("Tài khoản không hoạt động.");
        long id = ids.getFirst();
        var roles =
                new HashSet<>(
                        jdbc.queryForList(
                                "SELECT r.name FROM roles r JOIN user_roles ur ON ur.role_id=r.id WHERE ur.user_id=?",
                                String.class,
                                id));
        var permissions =
                new HashSet<>(
                        jdbc.queryForList(
                                "SELECT DISTINCT p.code FROM permissions p JOIN role_permissions rp ON rp.permission_id=p.id JOIN user_roles ur ON ur.role_id=rp.role_id WHERE ur.user_id=?",
                                String.class,
                                id));
        boolean admin = roles.contains("ADMIN"),
                owner = roles.contains("OWNER"),
                staff = roles.contains("STAFF");
        if (!admin
                && (!(owner || staff)
                        || Collections.disjoint(
                                permissions,
                                Set.of(
                                        "VIEW_ADMIN_DASHBOARD",
                                        "VIEW_OWNER_DASHBOARD",
                                        "VIEW_VENUES"))))
            throw new ForbiddenException("Bạn chưa có quyền xem tổng quan quản trị.");
        String venues;
        if (admin) venues = "1=1";
        else if (owner) venues = "v.owner_id=" + id;
        else {
            var assigned = contracts.staffVenues(id);
            venues =
                    assigned.isEmpty()
                            ? "1=0"
                            : "v.id IN ("
                                    + assigned.stream()
                                            .map(String::valueOf)
                                            .collect(java.util.stream.Collectors.joining(","))
                                    + ")";
        }
        return new Scope(
                admin,
                admin ? "Toàn hệ thống" : owner ? "Cơ sở thuộc sở hữu" : "Cơ sở được phân công",
                venues,
                admin
                        || permissions.contains("VIEW_OWNER_BOOKINGS")
                        || permissions.contains("MANAGE_BOOKINGS"),
                admin || permissions.contains("MANAGE_TOURNAMENTS"),
                admin || permissions.contains("MANAGE_MATCHES"));
    }

    public Snapshot get(Authentication actor, String range) {
        var scope = scope(actor);
        LocalDate today = LocalDate.now(VN),
                from =
                        switch (range) {
                            case "7d" -> today.minusDays(6);
                            case "30d" -> today.minusDays(29);
                            case "quarter" ->
                                    LocalDate.of(
                                            today.getYear(),
                                            ((today.getMonthValue() - 1) / 3) * 3 + 1,
                                            1);
                            default ->
                                    throw new IllegalArgumentException(
                                            "Khoảng thống kê không hợp lệ.");
                        };
        String where = " WHERE " + scope.venues;
        long venues = count("SELECT COUNT(*) FROM venues v" + where),
                active = count("SELECT COUNT(*) FROM venues v" + where + " AND v.status='ACTIVE'"),
                courts =
                        count(
                                "SELECT COUNT(*) FROM courts c JOIN venues v ON v.id=c.venue_id"
                                        + where);
        Long todayCount = null, periodCount = null;
        BigDecimal total = null, average = null;
        List<Map<String, Object>> daily = List.of(),
                sports = List.of(),
                venueStats = List.of(),
                bookings = List.of(),
                tournaments = List.of(),
                matches = List.of(),
                teams = List.of();
        if (scope.bookings) {
            String period = where + " AND d.booking_date>=? AND d.booking_date<=?";
            todayCount =
                    count(
                            "SELECT COUNT(DISTINCT b.id)"
                                    + BOOKING_FROM
                                    + where
                                    + " AND d.booking_date=?",
                            today);
            periodCount = count("SELECT COUNT(DISTINCT b.id)" + BOOKING_FROM + period, from, today);
            total =
                    jdbc.queryForObject(
                                    "SELECT COALESCE(SUM(" + VALUE + "),0)" + BOOKING_FROM + period,
                                    BigDecimal.class,
                                    from,
                                    today)
                            .setScale(0, RoundingMode.HALF_UP);
            long accepted =
                    count(
                            "SELECT COUNT(DISTINCT b.id)"
                                    + BOOKING_FROM
                                    + period
                                    + " AND b.status IN ('CONFIRMED','PAID','COMPLETED')",
                            from,
                            today);
            average =
                    accepted == 0
                            ? BigDecimal.ZERO
                            : total.divide(BigDecimal.valueOf(accepted), 0, RoundingMode.HALF_UP);
            var actual =
                    jdbc.queryForList(
                            "SELECT d.booking_date AS `day`,COUNT(DISTINCT b.id) AS bookings,COALESCE(SUM("
                                    + VALUE
                                    + "),0) AS confirmedValue"
                                    + BOOKING_FROM
                                    + period
                                    + " GROUP BY d.booking_date ORDER BY d.booking_date",
                            from,
                            today);
            var series = new ArrayList<Map<String, Object>>();
            for (LocalDate d = from; !d.isAfter(today); d = d.plusDays(1)) {
                String label = d.toString();
                var found =
                        actual.stream()
                                .filter(row -> label.equals(row.get("day").toString()))
                                .findFirst();
                series.add(
                        found.orElse(
                                Map.of(
                                        "day",
                                        label,
                                        "bookings",
                                        0,
                                        "confirmedValue",
                                        BigDecimal.ZERO)));
            }
            daily = series;
            sports =
                    jdbc.queryForList(
                            "SELECT s.id,s.name,COUNT(DISTINCT b.id) AS bookings"
                                    + BOOKING_FROM
                                    + period
                                    + " GROUP BY s.id,s.name ORDER BY bookings DESC,s.id",
                            from,
                            today);
            venueStats =
                    jdbc.queryForList(
                            "SELECT v.id,v.name,COUNT(DISTINCT b.id) AS bookings,COALESCE(SUM("
                                    + VALUE
                                    + "),0) AS confirmedValue"
                                    + BOOKING_FROM
                                    + period
                                    + " GROUP BY v.id,v.name ORDER BY confirmedValue DESC,v.id",
                            from,
                            today);
            bookings =
                    jdbc.queryForList(
                            "SELECT b.id AS bookingId,b.booking_code AS bookingCode,d.booking_date AS `day`,c.id AS courtId,c.name AS courtName,v.id AS venueId,v.name AS venueName,s.name AS sportName,COALESCE(NULLIF(p.full_name,''),u.username) AS customerName,b.status,MIN(ts.start_time) AS startTime,MAX(ts.end_time) AS endTime,COUNT(*) AS slotCount"
                                    + BOOKING_FROM
                                    + " JOIN time_slots ts ON ts.id=d.time_slot_id JOIN users u ON u.id=b.user_id LEFT JOIN user_profiles p ON p.user_id=u.id"
                                    + where
                                    + " AND d.booking_date=? GROUP BY b.id,b.booking_code,d.booking_date,c.id,c.name,v.id,v.name,s.name,p.full_name,u.username,b.status ORDER BY startTime,b.id LIMIT 30",
                            today);
            if (!bookings.isEmpty()) {
                var selected = new ArrayList<Object>();
                for (var b : bookings) {
                    selected.add(((Number) b.get("bookingId")).longValue());
                }
                String ids = String.join(",", Collections.nCopies(selected.size(), "?"));
                var intervals =
                        jdbc.queryForList(
                                "SELECT d.booking_id,d.court_id,ts.start_time,ts.end_time,d.id"
                                        + BOOKING_FROM
                                        + " JOIN time_slots ts ON ts.id=d.time_slot_id"
                                        + where
                                        + " AND d.booking_date=? AND b.id IN ("
                                        + ids
                                        + ") ORDER BY ts.start_time,ts.end_time,d.id",
                                join(today, selected));
                for (var b : bookings) {
                    long booking = ((Number) b.get("bookingId")).longValue(),
                            court = ((Number) b.get("courtId")).longValue();
                    var slots =
                            intervals.stream()
                                    .filter(
                                            x ->
                                                    ((Number) x.get("booking_id")).longValue()
                                                                    == booking
                                                            && ((Number) x.get("court_id"))
                                                                            .longValue()
                                                                    == court)
                                    .map(
                                            x ->
                                                    new VenueBookingManagementService.Slot(
                                                            ((Number) x.get("id")).longValue(),
                                                            localTime(x.get("start_time")),
                                                            localTime(x.get("end_time")),
                                                            BigDecimal.ZERO))
                                    .toList();
                    b.put("ranges", VenueBookingManagementService.ranges(slots));
                }
            }
        }
        String tournamentScope = scope.admin ? "1=1" : scope.venues;
        if (scope.tournaments) {
            tournaments =
                    jdbc.queryForList(
                            "SELECT t.id,t.name,t.status,s.name AS sportName,t.start_date AS startDate,t.end_date AS endDate,v.name AS venueName,t.max_teams AS maxTeams,(SELECT COUNT(*) FROM tournament_teams e WHERE e.tournament_id=t.id AND e.registration_status='APPROVED') AS approvedTeams FROM tournaments t JOIN sports s ON s.id=t.sport_id LEFT JOIN venues v ON v.id=t.venue_id WHERE "
                                    + tournamentScope
                                    + " AND t.status IN ('ONGOING','UPCOMING') ORDER BY CASE t.status WHEN 'ONGOING' THEN 0 ELSE 1 END,t.start_date,t.id LIMIT 12");
        }
        if (scope.matches) {
            matches =
                    jdbc.queryForList(
                            "SELECT m.id,t.id AS tournamentId,t.name AS tournamentName,a.name AS homeName,b.name AS awayName,a.logo_url AS homeLogoUrl,b.logo_url AS awayLogoUrl,m.team1_score AS homeScore,m.team2_score AS awayScore,m.status,m.scheduled_start_at AS scheduledStartAt,c.name AS courtName FROM matches m JOIN tournaments t ON t.id=m.tournament_id LEFT JOIN venues v ON v.id=t.venue_id LEFT JOIN courts c ON c.id=m.court_id LEFT JOIN tournament_teams ea ON ea.id=m.tournament_team1_id LEFT JOIN teams a ON a.id=ea.team_id LEFT JOIN tournament_teams eb ON eb.id=m.tournament_team2_id LEFT JOIN teams b ON b.id=eb.team_id WHERE "
                                    + tournamentScope
                                    + " AND t.status='ONGOING' AND m.status IN ('IN_PROGRESS','SCHEDULED','CREATED') ORDER BY CASE m.status WHEN 'IN_PROGRESS' THEN 0 WHEN 'SCHEDULED' THEN 1 ELSE 2 END,m.scheduled_start_at,m.id LIMIT 12");
        }
        if (scope.tournaments) {
            teams =
                    jdbc.queryForList(
                            "SELECT a.id,a.name,s.name AS sportName,COUNT(DISTINCT t.id) AS tournaments FROM tournament_teams e JOIN teams a ON a.id=e.team_id JOIN tournaments t ON t.id=e.tournament_id JOIN sports s ON s.id=t.sport_id LEFT JOIN venues v ON v.id=t.venue_id WHERE "
                                    + tournamentScope
                                    + " AND e.registration_status='APPROVED' GROUP BY a.id,a.name,s.name ORDER BY tournaments DESC,a.id LIMIT 9");
        }
        var occupancy =
                scope.bookings ? hourlyOccupancy(scope, from, today) : List.<HourlyOccupancy>of();
        return new Snapshot(
                today,
                from,
                today,
                Instant.now(),
                scope.label,
                scope.bookings,
                scope.tournaments,
                scope.matches,
                venues,
                active,
                courts,
                todayCount,
                periodCount,
                total,
                average,
                daily,
                sports,
                venueStats,
                bookings,
                tournaments,
                matches,
                teams,
                occupancy);
    }

    private record CourtDay(long courtId, LocalDate date) {}

    private record OperatingHours(long courtId, int weekday, int start, int end) {}

    private record BookingWindow(CourtDay day, int start, int end) {}

    private List<HourlyOccupancy> hourlyOccupancy(Scope scope, LocalDate from, LocalDate to) {
        String openCourts =
                " WHERE " + scope.venues + " AND v.status='ACTIVE' AND c.status='AVAILABLE'";
        var schedules =
                jdbc.query(
                        """
      SELECT c.id, cs.day_of_week, cs.open_time, cs.close_time, v.open_time AS venue_open, v.close_time AS venue_close
      FROM court_schedules cs JOIN courts c ON c.id=cs.court_id JOIN venues v ON v.id=c.venue_id
      """
                                + openCourts
                                + " AND COALESCE(cs.is_active, cs.available)=TRUE",
                        (row, index) ->
                                new OperatingHours(
                                        row.getLong("id"),
                                        row.getInt("day_of_week"),
                                        Math.max(
                                                seconds(row.getObject("open_time"), 0),
                                                seconds(row.getObject("venue_open"), 0)),
                                        Math.min(
                                                seconds(row.getObject("close_time"), 86400),
                                                seconds(row.getObject("venue_close"), 86400))));
        if (schedules.isEmpty()) return List.of();

        var bookings =
                jdbc.query(
                        """
      SELECT d.court_id, d.booking_date, ts.start_time, ts.end_time
      FROM booking_details d JOIN bookings b ON b.id=d.booking_id JOIN time_slots ts ON ts.id=d.time_slot_id
      JOIN courts c ON c.id=d.court_id JOIN venues v ON v.id=c.venue_id
      """
                                + openCourts
                                + " AND d.booking_date BETWEEN ? AND ? AND b.status IN ('CONFIRMED','PAID','COMPLETED')"
                                + " ORDER BY d.booking_date, d.court_id, ts.start_time",
                        (row, index) ->
                                new BookingWindow(
                                        new CourtDay(
                                                row.getLong("court_id"),
                                                row.getObject("booking_date", LocalDate.class)),
                                        seconds(row.getObject("start_time"), 0),
                                        seconds(row.getObject("end_time"), 0)),
                        from,
                        to);
        var byDay = new HashMap<CourtDay, List<BookingWindow>>();
        bookings.forEach(
                window ->
                        byDay.computeIfAbsent(window.day(), key -> new ArrayList<>()).add(window));

        var available = new long[24];
        var booked = new long[24];
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            for (var schedule : schedules) {
                if (schedule.weekday() != day.getDayOfWeek().getValue()
                        || schedule.start() >= schedule.end()) continue;
                var windows = byDay.getOrDefault(new CourtDay(schedule.courtId(), day), List.of());
                for (int hour = schedule.start() / 3600;
                        hour < 24 && hour * 3600 < schedule.end();
                        hour++) {
                    int start = Math.max(schedule.start(), hour * 3600),
                            end = Math.min(schedule.end(), (hour + 1) * 3600);
                    available[hour] += end - start;
                    booked[hour] += occupiedSeconds(windows, start, end);
                }
            }
        }
        var result = new ArrayList<HourlyOccupancy>();
        for (int hour = 0; hour < 24; hour++) {
            if (available[hour] == 0) continue;
            String label = String.format(Locale.ROOT, "%02d:00–%02d:00", hour, hour + 1);
            result.add(
                    new HourlyOccupancy(
                            label,
                            (int) Math.round(100.0 * booked[hour] / available[hour]),
                            booked[hour],
                            available[hour]));
        }
        return List.copyOf(result);
    }

    private static int occupiedSeconds(List<BookingWindow> windows, int start, int end) {
        int countedUntil = start, occupied = 0;
        for (var window : windows) {
            if (window.start() >= end) break;
            int coveredStart = Math.max(countedUntil, window.start()),
                    coveredEnd = Math.min(end, window.end());
            if (coveredEnd <= coveredStart) continue;
            occupied += coveredEnd - coveredStart;
            countedUntil = coveredEnd;
        }
        return occupied;
    }

    private static int seconds(Object time, int fallback) {
        return time == null ? fallback : localTime(time).toSecondOfDay();
    }

    private static Object[] join(LocalDate day, List<Object> values) {
        var args = new ArrayList<Object>();
        args.add(day);
        args.addAll(values);
        return args.toArray();
    }

    private static LocalTime localTime(Object value) {
        return value instanceof LocalTime t ? t : ((java.sql.Time) value).toLocalTime();
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }
}
