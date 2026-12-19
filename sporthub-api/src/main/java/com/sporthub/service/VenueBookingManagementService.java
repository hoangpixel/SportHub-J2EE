package com.sporthub.service;

import com.sporthub.exception.ForbiddenException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.data.domain.*;
import org.springframework.security.core.Authentication;
import java.time.*;
import java.math.BigDecimal;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class VenueBookingManagementService {
    private final JdbcTemplate jdbc;
    private final ContractScope scope;
    private static final String FROM =
            " FROM booking_details d JOIN bookings b ON b.id=d.booking_id JOIN courts c ON c.id=d.court_id JOIN venues v ON v.id=c.venue_id JOIN time_slots ts ON ts.id=d.time_slot_id JOIN users u ON u.id=b.user_id LEFT JOIN user_profiles p ON p.user_id=u.id ";

    private record Key(long booking, long court, LocalDate day) {}

    public record Slot(long id, LocalTime start, LocalTime end, BigDecimal price) {}

    public record Range(LocalTime start, LocalTime end) {}

    public record Row(
            long bookingId,
            String bookingCode,
            long courtId,
            String courtName,
            String venueName,
            LocalDate day,
            String customerName,
            String status,
            long durationMinutes,
            List<Range> ranges,
            List<Slot> slots,
            BigDecimal courtSubtotal,
            BigDecimal bookingSubtotal,
            BigDecimal discountAmount,
            BigDecimal totalAmount,
            String note,
            Long bookingGroupId) {}

    public record CourtOption(long id, String name) {}

    private void authorize(long venue, Authentication actor) {
        if (venue <= 0) throw new IllegalArgumentException("Cơ sở không hợp lệ.");
        if (actor == null || !scope.venueReadable(actor, venue))
            throw new ForbiddenException("Cơ sở ngoài phạm vi được phép.");
    }

    public List<CourtOption> courts(long venue, Authentication actor) {
        authorize(venue, actor);
        return jdbc.query(
                "SELECT id,name FROM courts WHERE venue_id=? ORDER BY name,id",
                (r, n) -> new CourtOption(r.getLong(1), r.getString(2)),
                venue);
    }

    public Page<Row> list(
            long venue,
            Authentication actor,
            Long bookingId,
            Long courtId,
            LocalDate day,
            String status,
            String keyword,
            int page,
            int size) {
        authorize(venue, actor);
        return listInVenues(List.of(venue), bookingId, courtId, day, status, keyword, page, size);
    }

    public Page<Row> listAll(
            Authentication actor,
            Long bookingId,
            LocalDate day,
            String status,
            String keyword,
            int page,
            int size) {
        return listInVenues(
                scope.readableVenueIds(actor), bookingId, null, day, status, keyword, page, size);
    }

    private Page<Row> listInVenues(
            List<Long> venues,
            Long bookingId,
            Long courtId,
            LocalDate day,
            String status,
            String keyword,
            int page,
            int size) {
        if (page < 0
                || size < 1
                || size > 50
                || bookingId != null && bookingId <= 0
                || courtId != null && courtId <= 0
                || keyword != null && keyword.length() > 150
                || status != null && status.length() > 30)
            throw new IllegalArgumentException("Bộ lọc hoặc phân trang không hợp lệ.");
        var pageable = PageRequest.of(page, size);
        if (venues.isEmpty()) return Page.empty(pageable);
        String venueFilter =
                " WHERE c.venue_id IN ("
                        + String.join(",", Collections.nCopies(venues.size(), "?"))
                        + ")";
        var args = new ArrayList<Object>(venues);
        String where = venueFilter;
        if (bookingId != null) {
            where += " AND b.id=?";
            args.add(bookingId);
        }
        if (courtId != null) {
            where += " AND c.id=?";
            args.add(courtId);
        }
        if (day != null) {
            where += " AND d.booking_date=?";
            args.add(day);
        }
        if (status != null && !status.isBlank()) {
            where += " AND b.status=?";
            args.add(status);
        }
        if (keyword != null && !keyword.isBlank()) {
            where +=
                    " AND (LOWER(b.booking_code) LIKE ? ESCAPE '!' OR LOWER(COALESCE(NULLIF(p.full_name,''),u.username)) LIKE ? ESCAPE '!')";
            String q =
                    "%"
                            + keyword.strip()
                                    .toLowerCase(Locale.ROOT)
                                    .replace("!", "!!")
                                    .replace("%", "!%")
                                    .replace("_", "!_")
                            + "%";
            args.add(q);
            args.add(q);
        }
        String grouped =
                "SELECT d.booking_id,d.court_id,d.booking_date"
                        + FROM
                        + where
                        + " GROUP BY d.booking_id,d.court_id,d.booking_date";
        long count =
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM (" + grouped + ") grouped_bookings",
                        Long.class,
                        args.toArray());
        var paging = new ArrayList<>(args);
        paging.add(size);
        paging.add((long) page * size);
        var keys =
                jdbc.query(
                        grouped
                                + " ORDER BY d.booking_date DESC,d.booking_id DESC,d.court_id ASC LIMIT ? OFFSET ?",
                        (r, n) ->
                                new Key(
                                        r.getLong(1),
                                        r.getLong(2),
                                        r.getObject(3, LocalDate.class)),
                        paging.toArray());
        if (keys.isEmpty()) return new PageImpl<>(List.of(), pageable, count);
        var detailArgs = new ArrayList<Object>(venues);
        var predicates = new ArrayList<String>();
        for (var k : keys) {
            predicates.add("(d.booking_id=? AND d.court_id=? AND d.booking_date=?)");
            detailArgs.add(k.booking());
            detailArgs.add(k.court());
            detailArgs.add(k.day());
        }
        var details =
                jdbc.queryForList(
                        "SELECT d.id,d.booking_id,d.court_id,d.booking_date,c.name AS court_name,v.name AS venue_name,b.booking_code,b.status,b.subtotal,b.discount_amount,b.total_amount,b.note,b.booking_group_id,COALESCE(NULLIF(p.full_name,''),u.username) AS customer_name,ts.start_time,ts.end_time,d.unit_price"
                                + FROM
                                + venueFilter
                                + " AND ("
                                + String.join(" OR ", predicates)
                                + ") ORDER BY ts.start_time,ts.end_time,d.id",
                        detailArgs.toArray());
        var rows = new ArrayList<Row>();
        for (var key : keys) {
            var selected =
                    details.stream()
                            .filter(
                                    d ->
                                            number(d.get("booking_id")) == key.booking()
                                                    && number(d.get("court_id")) == key.court()
                                                    && date(d.get("booking_date"))
                                                            .equals(key.day()))
                            .toList();
            if (selected.isEmpty()) continue;
            var first = selected.getFirst();
            var slots =
                    selected.stream()
                            .map(
                                    d ->
                                            new Slot(
                                                    number(d.get("id")),
                                                    time(d.get("start_time")),
                                                    time(d.get("end_time")),
                                                    (BigDecimal) d.get("unit_price")))
                            .toList();
            rows.add(
                    new Row(
                            key.booking(),
                            (String) first.get("booking_code"),
                            key.court(),
                            (String) first.get("court_name"),
                            (String) first.get("venue_name"),
                            key.day(),
                            (String) first.get("customer_name"),
                            (String) first.get("status"),
                            slots.stream()
                                    .mapToLong(
                                            s -> Duration.between(s.start(), s.end()).toMinutes())
                                    .sum(),
                            ranges(slots),
                            slots,
                            slots.stream()
                                    .map(Slot::price)
                                    .reduce(BigDecimal.ZERO, BigDecimal::add),
                            (BigDecimal) first.get("subtotal"),
                            (BigDecimal) first.get("discount_amount"),
                            (BigDecimal) first.get("total_amount"),
                            (String) first.get("note"),
                            (Long) first.get("booking_group_id")));
        }
        return new PageImpl<>(rows, pageable, count);
    }

    static List<Range> ranges(List<Slot> slots) {
        var result = new ArrayList<Range>();
        for (var s : slots) {
            if (!result.isEmpty() && result.getLast().end().equals(s.start())) {
                var old = result.removeLast();
                result.add(new Range(old.start(), s.end()));
            } else result.add(new Range(s.start(), s.end()));
        }
        return List.copyOf(result);
    }

    private static long number(Object v) {
        return ((Number) v).longValue();
    }

    private static LocalDate date(Object v) {
        return v instanceof LocalDate d ? d : ((java.sql.Date) v).toLocalDate();
    }

    private static LocalTime time(Object v) {
        return v instanceof LocalTime t ? t : ((java.sql.Time) v).toLocalTime();
    }
}
