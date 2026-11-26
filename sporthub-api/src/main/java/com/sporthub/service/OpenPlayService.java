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
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Transactional(isolation = Isolation.READ_COMMITTED)
public class OpenPlayService {
    private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final Set<String> LEVELS = Set.of("BEGINNER", "INTERMEDIATE", "ADVANCED", "ANY");
    private static final String AVAILABLE = "b.status IN ('PENDING','CONFIRMED','PAID')";
    private static final String VIEW = """
        SELECT o.id,o.title,o.description,o.level,o.capacity,o.start_at,o.end_at,o.join_deadline,
            c.name AS court_name,v.name AS venue_name,v.address,v.id AS venue_id,s.id AS sport_id,s.name AS sport_name,
            COALESCE(NULLIF(p.full_name,''),u.username) AS host,
            1+(SELECT COUNT(*) FROM booking_participants bp WHERE bp.booking_id=b.id) AS participants,
            b.user_id=? AS host_viewer,
            EXISTS(SELECT 1 FROM booking_participants bp WHERE bp.booking_id=b.id AND bp.user_id=?) AS joined
        FROM open_play_sessions o JOIN bookings b ON b.id=o.booking_id JOIN courts c ON c.id=o.court_id
        JOIN venues v ON v.id=c.venue_id JOIN sports s ON s.id=c.sport_id JOIN users u ON u.id=b.user_id
        LEFT JOIN user_profiles p ON p.user_id=u.id
        """;
    private final JdbcTemplate jdbc;

    @Transactional(readOnly = true)
    public List<Session> list(Long viewer) {
        return views(" WHERE " + AVAILABLE + " AND o.start_at>? ORDER BY o.start_at,o.id", viewer, now());
    }

    @Transactional(readOnly = true)
    public Session get(long id, Long viewer) {
        return views(" WHERE " + AVAILABLE + " AND o.id=?", viewer, id).stream().findFirst()
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy kèo Open Play."));
    }

    public Session publish(long actor, Publish request) {
        if (!LEVELS.contains(request.level())) throw new IllegalArgumentException("Trình độ không hợp lệ.");
        var booking = jdbc.query("""
            SELECT b.id FROM bookings b WHERE b.booking_code=? AND b.user_id=? AND
            """ + " " + AVAILABLE + " FOR UPDATE", (row, index) -> row.getLong(1), request.bookingCode().strip(), actor)
            .stream().findFirst().orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy lượt đặt sân còn hiệu lực của bạn."));
        if (count("SELECT COUNT(*) FROM open_play_sessions WHERE booking_id=?", booking) > 0) {
            throw new ConflictException("Lượt đặt sân đã được mở thành kèo.");
        }
        var slots = jdbc.query("""
            SELECT bd.court_id,bd.booking_date,ts.start_time,ts.end_time
            FROM booking_details bd JOIN time_slots ts ON ts.id=bd.time_slot_id
            WHERE bd.booking_id=? ORDER BY bd.booking_date,ts.start_time
            """, (row, index) -> {
                LocalDate day = row.getObject(2, LocalDate.class);
                return new Slot(row.getLong(1), day.atTime(row.getObject(3, LocalTime.class)),
                    day.atTime(row.getObject(4, LocalTime.class)));
            }, booking);
        if (slots.isEmpty()) throw new ConflictException("Lượt đặt sân chưa có giờ thi đấu.");
        Slot first = slots.getFirst();
        LocalDateTime end = first.start();
        for (Slot slot : slots) {
            if (slot.courtId() != first.courtId() || !slot.start().equals(end) || !slot.end().isAfter(slot.start())) {
                throw new ConflictException("Kèo cần các khung giờ liên tục trên cùng một sân.");
            }
            end = slot.end();
        }
        LocalDateTime deadline = request.joinDeadline() == null ? first.start() : request.joinDeadline();
        if (deadline.isAfter(first.start()) || !deadline.isAfter(now())) {
            throw new IllegalArgumentException("Hạn tham gia phải ở tương lai và không muộn hơn giờ chơi.");
        }
        LocalDateTime endAt = end;
        var key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var insert = connection.prepareStatement("""
                INSERT INTO open_play_sessions(booking_id,court_id,title,description,level,capacity,start_at,end_at,join_deadline)
                VALUES (?,?,?,?,?,?,?,?,?)
                """, Statement.RETURN_GENERATED_KEYS);
            insert.setLong(1, booking);
            insert.setLong(2, first.courtId());
            insert.setString(3, request.title().strip());
            insert.setString(4, request.description());
            insert.setString(5, request.level());
            insert.setInt(6, request.capacity());
            insert.setObject(7, first.start());
            insert.setObject(8, endAt);
            insert.setObject(9, deadline);
            return insert;
        }, key);
        jdbc.update("UPDATE bookings SET booking_type='OPEN_PLAY' WHERE id=?", booking);
        return get(key.getKey().longValue(), actor);
    }

    public Session participate(long id, long actor, boolean join) {
        var session = jdbc.query("""
            SELECT o.booking_id,b.user_id,o.capacity,o.join_deadline,b.status
            FROM open_play_sessions o JOIN bookings b ON b.id=o.booking_id WHERE o.id=? FOR UPDATE
            """, (row, index) -> new LockedSession(row.getLong(1), row.getLong(2), row.getInt(3),
                row.getObject(4, LocalDateTime.class), row.getString(5)), id).stream().findFirst()
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy kèo Open Play."));
        if (!Set.of("PENDING", "CONFIRMED", "PAID").contains(session.status())) {
            throw new ConflictException("Lượt đặt sân của kèo đã hết hiệu lực.");
        }
        if (session.host() == actor) throw new ForbiddenException("Chủ kèo đã có chỗ trong danh sách.");
        long already = count("SELECT COUNT(*) FROM booking_participants WHERE booking_id=? AND user_id=?", session.booking(), actor);
        if (join && already == 0) {
            if (!session.deadline().isAfter(now())) throw new ConflictException("Đã hết hạn tham gia.");
            if (count("SELECT COUNT(*) FROM booking_participants WHERE booking_id=?", session.booking()) >= session.capacity() - 1) {
                throw new ConflictException("Kèo đã đủ người.");
            }
            jdbc.update("INSERT INTO booking_participants(booking_id,user_id,joined_at) VALUES (?,?,?)", session.booking(), actor, now());
        } else if (!join && already > 0) {
            jdbc.update("DELETE FROM booking_participants WHERE booking_id=? AND user_id=?", session.booking(), actor);
        }
        return get(id, actor);
    }

    private List<Session> views(String suffix, Long viewer, Object parameter) {
        return jdbc.query(VIEW + suffix, (row, index) -> new Session(row.getLong("id"), row.getString("title"),
            row.getString("description"), row.getString("level"), row.getInt("capacity"), row.getInt("participants"),
            row.getObject("start_at", LocalDateTime.class), row.getObject("end_at", LocalDateTime.class),
            row.getObject("join_deadline", LocalDateTime.class), row.getString("court_name"),
            row.getString("venue_name"), row.getString("address"), row.getLong("venue_id"),
            row.getLong("sport_id"), row.getString("sport_name"), row.getString("host"),
            row.getBoolean("host_viewer"), row.getBoolean("joined")), viewer, viewer, parameter);
    }

    private long count(String sql, Object... parameters) { return jdbc.queryForObject(sql, Long.class, parameters); }
    private LocalDateTime now() { return LocalDateTime.now(VIETNAM); }
    private record Slot(long courtId, LocalDateTime start, LocalDateTime end) {}
    private record LockedSession(long booking, long host, int capacity, LocalDateTime deadline, String status) {}
    public record Publish(String bookingCode, String title, String description, String level, int capacity, LocalDateTime joinDeadline) {}
    public record Session(long id, String title, String description, String level, int capacity, int participants,
        LocalDateTime startAt, LocalDateTime endAt, LocalDateTime joinDeadline, String courtName, String venueName,
        String address, long venueId, long sportId, String sportName, String host, boolean hostViewer, boolean joined) {}
}
