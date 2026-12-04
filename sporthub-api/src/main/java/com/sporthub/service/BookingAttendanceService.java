package com.sporthub.service;

import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BookingAttendanceService {
    private static final String SLOTS =
            """
        SELECT d.id, b.id AS booking_id, b.booking_code, b.status, c.id AS court_id, c.name AS court_name,
               COALESCE(NULLIF(p.full_name, ''), u.username) AS customer_name, d.booking_date,
               t.start_time, t.end_time, a.checked_in_at, a.checked_out_at, a.no_show_at
        FROM booking_details d
        JOIN bookings b ON b.id=d.booking_id
        JOIN courts c ON c.id=d.court_id
        JOIN time_slots t ON t.id=d.time_slot_id
        JOIN users u ON u.id=b.user_id
        LEFT JOIN user_profiles p ON p.user_id=u.id
        LEFT JOIN booking_attendance a ON a.booking_detail_id=d.id
        WHERE c.venue_id=? AND d.booking_date BETWEEN ? AND ?
          AND (b.status IN ('CONFIRMED','COMPLETED') OR EXISTS (
              SELECT 1 FROM booking_details recorded JOIN booking_attendance history ON history.booking_detail_id=recorded.id
              WHERE recorded.booking_id=b.id AND recorded.court_id=c.id AND recorded.booking_date=d.booking_date
          ))
        """;

    private final JdbcTemplate jdbc;
    private final ContractScope scope;
    private final BookingTime time;
    private final BookingCheckInCode codes;

    public enum Action {
        CHECK_IN,
        CHECK_OUT,
        NO_SHOW
    }

    public enum Status {
        UPCOMING,
        READY,
        LATE,
        IN_USE,
        CHECKED_OUT,
        NOT_CHECKED_IN,
        NO_SHOW,
        CLOSED
    }

    public record Session(
            long id,
            long bookingId,
            String bookingCode,
            String customerName,
            long courtId,
            String courtName,
            LocalDate day,
            LocalDateTime startsAt,
            LocalDateTime endsAt,
            LocalDateTime checkedInAt,
            LocalDateTime checkedOutAt,
            LocalDateTime noShowAt,
            Status status,
            Action action) {}

    private record Slot(
            long id,
            long bookingId,
            String bookingCode,
            String customerName,
            long courtId,
            String courtName,
            LocalDate day,
            LocalDateTime start,
            LocalDateTime end,
            LocalDateTime checkedIn,
            LocalDateTime checkedOut,
            LocalDateTime noShow,
            String bookingStatus) {
        boolean follows(Slot previous) {
            return previous.bookingId == bookingId
                    && previous.courtId == courtId
                    && previous.day.equals(day)
                    && previous.end.equals(start);
        }
    }

    public BookingCheckInCode.Code customerCode(long bookingId, long customerId) {
        if (jdbc.queryForList(
                        "SELECT id FROM bookings WHERE id=? AND user_id=? AND status='CONFIRMED'",
                        Long.class,
                        bookingId,
                        customerId)
                .isEmpty()) {
            throw new ResourceNotFoundException("Không tìm thấy booking đã xác nhận của bạn.");
        }
        return codes.issue(bookingId);
    }

    public List<Session> list(Authentication actor, long venueId, LocalDate day) {
        requireVenue(actor, venueId);
        var now = time.now();
        var date = day == null ? now.toLocalDate() : day;
        return sessions(venueId, date, date, null, now);
    }

    public List<Session> scan(Authentication actor, long venueId, String code) {
        requireVenue(actor, venueId);
        long bookingId = codes.read(code);
        var now = time.now();
        var date = now.toLocalDate();
        var matches =
                sessions(
                                venueId,
                                date.minusDays(1),
                                now.plusMinutes(15).toLocalDate(),
                                bookingId,
                                now)
                        .stream()
                        .filter(
                                session ->
                                        !session.startsAt().isAfter(now.plusMinutes(15))
                                                && (!session.day().isBefore(date)
                                                        || session.action() == Action.CHECK_OUT
                                                        || session.endsAt().isAfter(now)))
                        .toList();
        if (matches.isEmpty())
            throw new ResourceNotFoundException("Không có lượt đặt mở check-in tại cơ sở này.");
        return matches;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Session update(
            Authentication actor,
            long actorId,
            long venueId,
            long bookingId,
            long sessionId,
            LocalDate day,
            Action action) {
        requireVenue(actor, venueId);
        if (jdbc.queryForList(
                        """
                SELECT b.id FROM bookings b WHERE b.id=? AND EXISTS (
                    SELECT 1 FROM booking_details d JOIN courts c ON c.id=d.court_id
                    WHERE d.booking_id=b.id AND d.id=? AND c.venue_id=? AND d.booking_date=?
                ) FOR UPDATE
                """,
                        Long.class,
                        bookingId,
                        sessionId,
                        venueId,
                        day)
                .isEmpty()) {
            throw sessionMissing();
        }
        requireVenue(actor, venueId);
        var now = time.now();
        var session = findSession(venueId, bookingId, sessionId, day, now);
        if (alreadyRecorded(session, action)) return session;
        if (action != session.action())
            throw new ConflictException(
                    "Lượt đặt đã đổi trạng thái hoặc chưa đến thời gian thao tác. Hãy tải lại.");

        switch (action) {
            case CHECK_IN ->
                    jdbc.update(
                            "INSERT INTO booking_attendance (booking_detail_id, checked_in_at, checked_in_by) VALUES (?, ?, ?)",
                            sessionId,
                            now,
                            actorId);
            case CHECK_OUT ->
                    jdbc.update(
                            "UPDATE booking_attendance SET checked_out_at=?, checked_out_by=? WHERE booking_detail_id=?",
                            now,
                            actorId,
                            sessionId);
            case NO_SHOW ->
                    jdbc.update(
                            "INSERT INTO booking_attendance (booking_detail_id, no_show_at, no_show_by) VALUES (?, ?, ?)",
                            sessionId,
                            now,
                            actorId);
        }
        return findSession(venueId, bookingId, sessionId, day, now);
    }

    private Session findSession(
            long venueId, long bookingId, long sessionId, LocalDate day, LocalDateTime now) {
        return sessions(venueId, day, day, bookingId, now).stream()
                .filter(session -> session.id() == sessionId)
                .findFirst()
                .orElseThrow(this::sessionMissing);
    }

    private List<Session> sessions(
            long venueId, LocalDate from, LocalDate to, Long bookingId, LocalDateTime now) {
        var args = new ArrayList<>(List.<Object>of(venueId, from, to));
        if (bookingId != null) args.add(bookingId);
        var slots =
                jdbc.query(
                        SLOTS
                                + (bookingId == null ? "" : " AND b.id=?")
                                + " ORDER BY d.booking_date, b.id, c.id, t.start_time, d.id",
                        (r, index) -> {
                            var day = r.getObject("booking_date", LocalDate.class);
                            var start = day.atTime(r.getObject("start_time", LocalTime.class));
                            var end = day.atTime(r.getObject("end_time", LocalTime.class));
                            return new Slot(
                                    r.getLong("id"),
                                    r.getLong("booking_id"),
                                    r.getString("booking_code"),
                                    r.getString("customer_name"),
                                    r.getLong("court_id"),
                                    r.getString("court_name"),
                                    day,
                                    start,
                                    end.isAfter(start) ? end : end.plusDays(1),
                                    r.getObject("checked_in_at", LocalDateTime.class),
                                    r.getObject("checked_out_at", LocalDateTime.class),
                                    r.getObject("no_show_at", LocalDateTime.class),
                                    r.getString("status"));
                        },
                        args.toArray());
        var result = new ArrayList<Session>();
        int first = 0;
        while (first < slots.size()) {
            int last = first;
            while (last + 1 < slots.size() && slots.get(last + 1).follows(slots.get(last))) last++;
            Slot anchor = slots.get(first);
            if ("CONFIRMED".equals(anchor.bookingStatus)
                    || "COMPLETED".equals(anchor.bookingStatus)
                    || anchor.checkedIn != null
                    || anchor.noShow != null) {
                result.add(toSession(anchor, slots.get(last).end, now));
            }
            first = last + 1;
        }
        result.sort(Comparator.comparing(Session::startsAt).thenComparing(Session::courtName));
        return result;
    }

    private Session toSession(Slot first, LocalDateTime end, LocalDateTime now) {
        Status status;
        Action action = null;
        if (first.noShow != null) status = Status.NO_SHOW;
        else if (first.checkedOut != null) status = Status.CHECKED_OUT;
        else if (first.checkedIn != null) {
            status = Status.IN_USE;
            action = Action.CHECK_OUT;
        } else if (!"CONFIRMED".equals(first.bookingStatus)) status = Status.CLOSED;
        else if (!now.isBefore(end)) {
            status = Status.NOT_CHECKED_IN;
            action = Action.NO_SHOW;
        } else if (now.isBefore(first.start.minusMinutes(15))) status = Status.UPCOMING;
        else {
            status = now.isBefore(first.start.plusMinutes(15)) ? Status.READY : Status.LATE;
            action = Action.CHECK_IN;
        }
        return new Session(
                first.id,
                first.bookingId,
                first.bookingCode,
                first.customerName,
                first.courtId,
                first.courtName,
                first.day,
                first.start,
                end,
                first.checkedIn,
                first.checkedOut,
                first.noShow,
                status,
                action);
    }

    private boolean alreadyRecorded(Session session, Action action) {
        return switch (action) {
            case CHECK_IN -> session.checkedInAt() != null;
            case CHECK_OUT -> session.checkedOutAt() != null;
            case NO_SHOW -> session.noShowAt() != null;
        };
    }

    private void requireVenue(Authentication actor, long venueId) {
        if (!scope.venueAllowed(actor, venueId)
                || jdbc.queryForList(
                                "SELECT id FROM venues WHERE id=? AND status='ACTIVE'",
                                Long.class,
                                venueId)
                        .isEmpty()) {
            throw new ForbiddenException("Bạn không có quyền check-in tại cơ sở này.");
        }
    }

    private ResourceNotFoundException sessionMissing() {
        return new ResourceNotFoundException("Không tìm thấy lượt đặt sân tại cơ sở này.");
    }
}
