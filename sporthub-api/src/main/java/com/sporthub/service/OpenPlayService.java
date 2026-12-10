package com.sporthub.service;

import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.sql.Statement;
import java.time.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Transactional(isolation = Isolation.READ_COMMITTED)
public class OpenPlayService {
    private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final Set<String> LEVELS = Set.of("BEGINNER", "INTERMEDIATE", "ADVANCED", "ANY");
    private static final Set<String> VALID_BOOKINGS = Set.of("CONFIRMED", "PAID");
    static final String STATE_SQL =
            """
        CASE WHEN o.closed_at IS NOT NULL THEN 'CLOSED'
          WHEN b.status IN ('CANCELLED','CANCELED') THEN 'CANCELLED'
          WHEN b.status NOT IN ('CONFIRMED','PAID') THEN 'UNAVAILABLE'
          WHEN o.end_at<=? THEN 'ENDED' WHEN o.join_deadline<=? THEN 'EXPIRED'
          WHEN o.capacity-o.existing_group_size-(SELECT COUNT(*) FROM booking_participants members WHERE members.booking_id=b.id)-(SELECT COUNT(*) FROM open_play_direct_guests guests WHERE guests.session_id=o.id AND guests.removed_at IS NULL)<=0 THEN 'FULL' ELSE 'OPEN' END
        """;
    static final String VIEW =
            """
        SELECT o.*, b.status AS booking_status,b.booking_code,b.user_id AS host_id,COALESCE(NULLIF(cp.full_name,''),closer.username) AS closed_by_name,
            """
                    + STATE_SQL
                    + """
            AS effective_status,
            c.name AS court_name,v.name AS venue_name,v.image_url AS venue_image_url,CONCAT_WS(', ',NULLIF(TRIM(v.address),''),NULLIF(TRIM(v.ward),''),NULLIF(TRIM(v.district),''),NULLIF(TRIM(v.city),'')) AS address,v.latitude,v.longitude,v.id AS venue_id,s.id AS sport_id,s.name AS sport_name,
            COALESCE(NULLIF(p.full_name,''),u.username) AS host,
            (SELECT COUNT(*) FROM booking_participants bp WHERE bp.booking_id=b.id) AS joined_accounts,
            (SELECT COUNT(*) FROM open_play_direct_guests guests WHERE guests.session_id=o.id AND guests.removed_at IS NULL) AS direct_guests,
            b.user_id=? AS host_viewer,
            EXISTS(SELECT 1 FROM booking_participants bp WHERE bp.booking_id=b.id AND bp.user_id=?) AS joined
        FROM open_play_sessions o JOIN bookings b ON b.id=o.booking_id JOIN courts c ON c.id=o.court_id
        JOIN venues v ON v.id=c.venue_id JOIN sports s ON s.id=c.sport_id JOIN users u ON u.id=b.user_id
        LEFT JOIN user_profiles p ON p.user_id=u.id
        LEFT JOIN users closer ON closer.id=o.closed_by LEFT JOIN user_profiles cp ON cp.user_id=closer.id
        """;
    private final JdbcTemplate jdbc;

    @Transactional(readOnly = true)
    public List<Session> list(Long viewer) {

        return views(
                " WHERE o.start_at>? AND (b.status IN ('CONFIRMED','PAID') OR b.user_id=? OR EXISTS(SELECT 1 FROM booking_participants mine WHERE mine.booking_id=b.id AND mine.user_id=?)) ORDER BY o.start_at,o.id",
                viewer,
                now(),
                viewer,
                viewer);
    }

    @Transactional(readOnly = true)
    public Session get(long id, Long viewer) {
        return views(" WHERE o.id=?", viewer, id).stream()
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy kèo Open Play."));
    }

    @Transactional(readOnly = true)
    public List<BookingOption> myBookings(long actor) {
        return jdbc.query(
                "SELECT id,booking_code,status,total_amount FROM bookings WHERE user_id=? AND booking_group_id IS NULL ORDER BY id DESC",
                (r, i) ->
                        bookingOption(
                                r.getLong(1), r.getString(2), r.getString(3), r.getBigDecimal(4)),
                actor);
    }

    private BookingOption bookingOption(long id, String code, String status, BigDecimal total) {
        var slots = slots(id);
        Long sessionId =
                jdbc
                        .query(
                                "SELECT id FROM open_play_sessions WHERE booking_id=?",
                                (r, i) -> r.getLong(1),
                                id)
                        .stream()
                        .findFirst()
                        .orElse(null);
        Slot first = slots.isEmpty() ? null : slots.getFirst();
        CourtOptions court = first == null ? null : court(first.courtId(), false);
        LocalDateTime end = first == null ? null : slots.getLast().end();
        LocalDateTime deadline =
                first == null ? null : first.start().minusMinutes(court.closeBefore());
        String reason = null;
        if (!VALID_BOOKINGS.contains(status))
            reason = "Lượt đặt chưa được xác nhận/thanh toán hoặc đã hết hiệu lực.";
        else if (first == null) reason = "Lượt đặt chưa có khung giờ.";
        else if (!court.sportActive()) reason = "Môn thể thao đã ngừng hoạt động.";
        else if (!court.enabled()) reason = "Sân đã tắt mở kèo mới.";
        else if (!deadline.isAfter(now())) reason = "Đã qua hạn mở kèo.";
        else {
            try {
                continuousEnd(slots);
            } catch (ConflictException e) {
                reason = e.getMessage();
            }
        }
        return new BookingOption(
                id,
                code,
                status,
                total,
                sessionId,
                sessionId == null && reason == null,
                reason,
                first == null ? null : first.courtId(),
                court == null ? null : court.courtName(),
                court == null ? null : court.venueName(),
                court == null ? null : court.sportName(),
                first == null ? null : first.start(),
                end,
                deadline,
                court == null ? 100 : court.maxCapacity());
    }

    public Session publish(long actor, Publish request) {
        int group = request.existingGroupSize() == null ? 1 : request.existingGroupSize();
        long fee = request.feePerPersonVnd() == null ? 0 : request.feePerPersonVnd();
        if (request.title() == null
                || request.title().isBlank()
                || request.title().length() > 150
                || request.description() != null && request.description().length() > 500
                || request.level() == null
                || !LEVELS.contains(request.level())
                || request.capacity() < 2
                || request.capacity() > 100
                || group < 1
                || group > request.capacity()
                || fee < 0
                || fee > 9999999999L)
            throw new IllegalArgumentException(
                    "Thông tin kèo, số người hoặc phí VND không hợp lệ.");
        String selector = request.bookingId() != null ? "b.id=?" : "b.booking_code=?";
        Object reference =
                request.bookingId() != null
                        ? request.bookingId()
                        : request.bookingCode() == null ? "" : request.bookingCode().strip();
        var booking =
                jdbc
                        .query(
                                "SELECT b.id,b.status,b.total_amount FROM bookings b WHERE b.booking_group_id IS NULL AND "
                                        + selector
                                        + " AND b.user_id=? FOR UPDATE",
                                (r, i) ->
                                        new BookingState(
                                                r.getLong(1), r.getString(2), r.getBigDecimal(3)),
                                reference,
                                actor)
                        .stream()
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy lượt đặt sân của bạn."));
        if (!VALID_BOOKINGS.contains(booking.status()))
            throw new ConflictException(
                    "Chỉ mở kèo khi lượt đặt đã được xác nhận/thanh toán và còn hiệu lực.");
        if (booking.total() == null
                || booking.total().signum() < 0
                || BigDecimal.valueOf(fee)
                                .multiply(BigDecimal.valueOf(request.capacity()))
                                .compareTo(booking.total())
                        > 0)
            throw new IllegalArgumentException(
                    "Tổng phí dự kiến của cả nhóm không được vượt giá đặt sân. Phí mỗi người tối đa "
                            + (booking.total() == null
                                    ? "0"
                                    : booking.total()
                                            .divideToIntegralValue(
                                                    BigDecimal.valueOf(request.capacity()))
                                            .toPlainString())
                            + " VND.");
        if (count("SELECT COUNT(*) FROM open_play_sessions WHERE booking_id=?", booking.id()) > 0)
            throw new ConflictException("Lượt đặt sân đã được mở thành kèo.");
        var slots = slots(booking.id());
        LocalDateTime end = continuousEnd(slots);
        Slot first = slots.getFirst();
        CourtOptions court = court(first.courtId(), true);
        if (!court.sportActive()) throw new ConflictException("SPORT_INACTIVE");
        if (!court.enabled()) throw new ConflictException("Sân đã tắt mở kèo mới.");
        if (request.capacity() > court.maxCapacity())
            throw new IllegalArgumentException("Tổng số người vượt sức chứa Open Play của sân.");
        LocalDateTime deadline =
                request.joinDeadline() == null
                        ? first.start().minusMinutes(court.closeBefore())
                        : request.joinDeadline();
        if (!first.start().isAfter(now())
                || deadline.isAfter(first.start())
                || !deadline.isAfter(now()))
            throw new IllegalArgumentException(
                    "Hạn tham gia phải ở tương lai và không muộn hơn giờ chơi.");
        var key = new GeneratedKeyHolder();
        jdbc.update(
                connection -> {
                    var insert =
                            connection.prepareStatement(
                                    """
            INSERT INTO open_play_sessions(booking_id,court_id,title,description,level,capacity,start_at,end_at,join_deadline,existing_group_size,fee_per_person_vnd)
            VALUES (?,?,?,?,?,?,?,?,?,?,?)
            """,
                                    Statement.RETURN_GENERATED_KEYS);
                    insert.setLong(1, booking.id());
                    insert.setLong(2, first.courtId());
                    insert.setString(3, request.title().strip());
                    insert.setString(4, request.description());
                    insert.setString(5, request.level());
                    insert.setInt(6, request.capacity());
                    insert.setObject(7, first.start());
                    insert.setObject(8, end);
                    insert.setObject(9, deadline);
                    insert.setInt(10, group);
                    insert.setLong(11, fee);
                    return insert;
                },
                key);
        jdbc.update("UPDATE bookings SET booking_type='OPEN_PLAY' WHERE id=?", booking.id());
        return get(key.getKey().longValue(), actor);
    }

    public Session participate(long id, long actor, boolean join) {

        var session =
                jdbc
                        .query(
                                """
            SELECT o.booking_id,b.user_id,o.capacity,o.join_deadline,b.status,o.existing_group_size,o.closed_at
            FROM open_play_sessions o JOIN bookings b ON b.id=o.booking_id WHERE o.id=? FOR UPDATE
            """,
                                (r, i) ->
                                        new LockedSession(
                                                r.getLong(1),
                                                r.getLong(2),
                                                r.getInt(3),
                                                r.getObject(4, LocalDateTime.class),
                                                r.getString(5),
                                                r.getInt(6),
                                                r.getObject(7, LocalDateTime.class)),
                                id)
                        .stream()
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy kèo Open Play."));

        if (session.closedAt() != null)
            throw new ConflictException("Kèo đã được đóng. Lịch sử tham gia được giữ nguyên.");
        if (!get(id, actor).endAt().isAfter(now()))
            throw new ConflictException("Buổi chơi đã kết thúc.");
        boolean validBooking = VALID_BOOKINGS.contains(session.status());
        if (!validBooking && (join || !"PENDING".equals(session.status())))
            throw new ConflictException("Buổi chơi đã bị hủy hoặc lượt đặt đã hết hiệu lực.");
        if (!session.deadline().isAfter(now()))
            throw new ConflictException("Đã hết hạn tham gia/rời kèo.");
        if (session.host() == actor)
            throw new ForbiddenException("Chủ kèo đã nằm trong nhóm có sẵn.");
        long already =
                count(
                        "SELECT COUNT(*) FROM booking_participants WHERE booking_id=? AND user_id=?",
                        session.booking(),
                        actor);
        if (join && already == 0) {
            if (remaining(
                            session.capacity(),
                            session.group(),
                            count(
                                            "SELECT COUNT(*) FROM booking_participants WHERE booking_id=?",
                                            session.booking())
                                    + count(
                                            "SELECT COUNT(*) FROM open_play_direct_guests WHERE session_id=? AND removed_at IS NULL",
                                            id))
                    == 0) throw new ConflictException("Kèo đã đủ người.");
            jdbc.update(
                    "INSERT INTO booking_participants(booking_id,user_id,joined_at) VALUES (?,?,?)",
                    session.booking(),
                    actor,
                    now());
        } else if (!join && already > 0)
            jdbc.update(
                    "DELETE FROM booking_participants WHERE booking_id=? AND user_id=?",
                    session.booking(),
                    actor);
        return get(id, actor);
    }

    static int remaining(int capacity, int group, long joined) {
        return (int) Math.max(0, capacity - group - joined);
    }

    private List<Slot> slots(long booking) {
        return jdbc.query(
                """
        SELECT bd.court_id,bd.booking_date,ts.start_time,ts.end_time FROM booking_details bd
        JOIN time_slots ts ON ts.id=bd.time_slot_id WHERE bd.booking_id=? ORDER BY bd.booking_date,ts.start_time,bd.id
        """,
                (r, i) ->
                        new Slot(
                                r.getLong(1),
                                r.getObject(2, LocalDate.class)
                                        .atTime(r.getObject(3, LocalTime.class)),
                                r.getObject(2, LocalDate.class)
                                        .atTime(r.getObject(4, LocalTime.class))),
                booking);
    }

    private LocalDateTime continuousEnd(List<Slot> slots) {
        if (slots.isEmpty()) throw new ConflictException("Lượt đặt sân chưa có giờ thi đấu.");
        Slot first = slots.getFirst();
        LocalDateTime end = first.start();
        for (Slot slot : slots) {
            if (slot.courtId() != first.courtId()
                    || !slot.start().equals(end)
                    || !slot.end().isAfter(slot.start()))
                throw new ConflictException("Kèo cần các khung giờ liên tục trên cùng một sân.");
            end = slot.end();
        }
        return end;
    }

    private CourtOptions court(long id, boolean lock) {
        return jdbc.query(
                        """
        SELECT c.open_play_enabled,c.open_play_max_capacity,c.open_play_close_before_minutes,c.name,v.name,s.name,s.status
        FROM courts c JOIN venues v ON v.id=c.venue_id JOIN sports s ON s.id=c.sport_id WHERE c.id=?
        """
                                + (lock ? " FOR UPDATE" : ""),
                        (r, i) ->
                                new CourtOptions(
                                        r.getBoolean(1),
                                        r.getInt(2),
                                        r.getInt(3),
                                        r.getString(4),
                                        r.getString(5),
                                        r.getString(6),
                                        "ACTIVE".equals(r.getString(7))),
                        id)
                .getFirst();
    }

    List<Session> views(String suffix, Long viewer, Object... parameters) {
        Object[] args = viewArgs(viewer, parameters);
        LocalDateTime time = now();
        return jdbc.query(
                VIEW + suffix,
                (r, i) -> {
                    int capacity = r.getInt("capacity"),
                            group = r.getInt("existing_group_size"),
                            joined = r.getInt("joined_accounts"),
                            guests = r.getInt("direct_guests"),
                            remaining = remaining(capacity, group, joined + guests);
                    String bookingStatus = r.getString("booking_status");
                    LocalDateTime deadline = r.getObject("join_deadline", LocalDateTime.class);
                    String effective = r.getString("effective_status");
                    String status = "EXPIRED".equals(effective) ? "CLOSED" : effective;
                    return new Session(
                            r.getLong("id"),
                            r.getString("title"),
                            r.getString("description"),
                            r.getString("level"),
                            capacity,
                            group + joined + guests,
                            r.getObject("start_at", LocalDateTime.class),
                            r.getObject("end_at", LocalDateTime.class),
                            deadline,
                            r.getString("court_name"),
                            r.getString("venue_name"),
                            r.getString("address"),
                            r.getLong("venue_id"),
                            r.getLong("sport_id"),
                            r.getString("sport_name"),
                            r.getString("host"),
                            r.getBoolean("host_viewer"),
                            r.getBoolean("joined"),
                            group,
                            joined,
                            remaining,
                            r.getLong("fee_per_person_vnd"),
                            status,
                            "OPEN".equals(status),
                            (VALID_BOOKINGS.contains(bookingStatus)
                                            || "PENDING".equals(bookingStatus))
                                    && deadline.isAfter(time)
                                    && r.getObject("closed_at") == null
                                    && r.getObject("end_at", LocalDateTime.class).isAfter(time),
                            r.getString("venue_image_url"),
                            r.getBigDecimal("latitude"),
                            r.getBigDecimal("longitude"),
                            r.getLong("booking_id"),
                            r.getString("booking_code"),
                            bookingStatus,
                            r.getLong("court_id"),
                            r.getLong("host_id"),
                            effective,
                            r.getString("closed_reason"),
                            (Long) r.getObject("closed_by", Long.class),
                            r.getString("closed_by_name"),
                            r.getObject("closed_at", LocalDateTime.class),
                            guests);
                },
                args);
    }

    Object[] viewArgs(Long viewer, Object... parameters) {
        Object[] args = new Object[parameters.length + 4];
        args[0] = now();
        args[1] = args[0];
        args[2] = viewer;
        args[3] = viewer;
        System.arraycopy(parameters, 0, args, 4, parameters.length);
        return args;
    }

    private long count(String sql, Object... parameters) {
        return jdbc.queryForObject(sql, Long.class, parameters);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(VIETNAM);
    }

    private record Slot(long courtId, LocalDateTime start, LocalDateTime end) {}

    private record BookingState(long id, String status, BigDecimal total) {}

    private record CourtOptions(
            boolean enabled,
            int maxCapacity,
            int closeBefore,
            String courtName,
            String venueName,
            String sportName,
            boolean sportActive) {}

    private record LockedSession(
            long booking,
            long host,
            int capacity,
            LocalDateTime deadline,
            String status,
            int group,
            LocalDateTime closedAt) {}

    public record Publish(
            String bookingCode,
            String title,
            String description,
            String level,
            int capacity,
            LocalDateTime joinDeadline,
            Long bookingId,
            Integer existingGroupSize,
            Long feePerPersonVnd) {
        public Publish(
                String code,
                String title,
                String description,
                String level,
                int capacity,
                LocalDateTime deadline) {
            this(code, title, description, level, capacity, deadline, null, null, null);
        }
    }

    public record BookingOption(
            long id,
            String bookingCode,
            String status,
            BigDecimal totalAmount,
            Long openPlayId,
            boolean openPlayEligible,
            String openPlayReason,
            Long courtId,
            String courtName,
            String venueName,
            String sportName,
            LocalDateTime startAt,
            LocalDateTime endAt,
            LocalDateTime defaultJoinDeadline,
            int openPlayMaxCapacity) {}

    public record Session(
            long id,
            String title,
            String description,
            String level,
            int capacity,
            int participants,
            LocalDateTime startAt,
            LocalDateTime endAt,
            LocalDateTime joinDeadline,
            String courtName,
            String venueName,
            String address,
            long venueId,
            long sportId,
            String sportName,
            String host,
            boolean hostViewer,
            boolean joined,
            int existingGroupSize,
            int joinedAccounts,
            int remainingSlots,
            long feePerPersonVnd,
            String status,
            boolean canJoin,
            boolean canLeave,
            String venueImageUrl,
            BigDecimal venueLatitude,
            BigDecimal venueLongitude,
            @com.fasterxml.jackson.annotation.JsonIgnore long bookingId,
            @com.fasterxml.jackson.annotation.JsonIgnore String bookingCode,
            @com.fasterxml.jackson.annotation.JsonIgnore String bookingStatus,
            @com.fasterxml.jackson.annotation.JsonIgnore long courtId,
            @com.fasterxml.jackson.annotation.JsonIgnore long hostId,
            String effectiveStatus,
            String closedReason,
            Long closedByUserId,
            String closedBy,
            LocalDateTime closedAt,
            int directGuests) {}
}
