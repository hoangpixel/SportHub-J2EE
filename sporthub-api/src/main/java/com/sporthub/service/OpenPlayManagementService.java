package com.sporthub.service;

import com.sporthub.enums.UserStatus;
import com.sporthub.exception.*;
import com.sporthub.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.*;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional(isolation = Isolation.READ_COMMITTED)
public class OpenPlayManagementService {
    private final JdbcTemplate jdbc;
    private final OpenPlayService sessions;
    private final UserRepository users;
    private final ContractScope contracts;
    private static final Set<String> STATES =
            Set.of("OPEN", "FULL", "EXPIRED", "ENDED", "CLOSED", "CANCELLED", "UNAVAILABLE");

    record Scope(long actor, boolean admin, boolean owner, List<Long> venues) {
        boolean canClose() {
            return admin || owner;
        }
    }

    private Scope scope(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated())
            throw new ForbiddenException("Vui lòng đăng nhập.");
        var user =
                users.findWithRolesByUsername(authentication.getName())
                        .filter(u -> u.getStatus() == UserStatus.ACTIVE)
                        .orElseThrow(() -> new ForbiddenException("Tài khoản không hoạt động."));
        var roles =
                user.getUserRoles().stream()
                        .map(r -> r.getRole().getName())
                        .collect(java.util.stream.Collectors.toSet());
        if (roles.contains("ADMIN")) return new Scope(user.getId(), true, false, List.of());
        if (roles.contains("OWNER")) return new Scope(user.getId(), false, true, List.of());
        if (roles.contains("STAFF"))
            return new Scope(user.getId(), false, false, contracts.staffVenues(user.getId()));
        throw new ForbiddenException("Bạn không có quyền quản trị Open Play.");
    }

    private String restriction(Scope scope, List<Object> args) {
        if (scope.admin()) return "1=1";
        if (scope.owner()) {
            args.add(scope.actor());
            return "v.owner_id=?";
        }
        if (scope.venues().isEmpty()) return "1=0";
        args.addAll(scope.venues());
        return "v.id IN ("
                + String.join(",", Collections.nCopies(scope.venues().size(), "?"))
                + ")";
    }

    @Transactional(readOnly = true)
    public Page<OpenPlayService.Session> list(
            Authentication auth,
            Long courtId,
            Long sportId,
            LocalDate day,
            String status,
            String keyword,
            int page,
            int size) {
        var scope = scope(auth);
        if (page < 0 || size < 1 || size > 100)
            throw new IllegalArgumentException("Phân trang không hợp lệ.");
        if (status != null && !status.isBlank() && !STATES.contains(status))
            throw new IllegalArgumentException("Trạng thái kèo không hợp lệ.");
        if (keyword != null && keyword.length() > 150)
            throw new IllegalArgumentException("Từ khóa quá dài.");
        var args = new ArrayList<Object>();
        String where = " WHERE " + restriction(scope, args);
        if (courtId != null) {
            where += " AND o.court_id=?";
            args.add(courtId);
        }
        if (sportId != null) {
            where += " AND s.id=?";
            args.add(sportId);
        }
        if (day != null) {
            where += " AND o.start_at>=? AND o.start_at<?";
            args.add(day.atStartOfDay());
            args.add(day.plusDays(1).atStartOfDay());
        }
        if (keyword != null && !keyword.isBlank()) {
            where +=
                    " AND (LOWER(o.title) LIKE ? ESCAPE '!' OR LOWER(COALESCE(p.full_name,'')) LIKE ? ESCAPE '!' OR LOWER(u.username) LIKE ? ESCAPE '!')";
            String pattern =
                    "%"
                            + keyword.strip()
                                    .toLowerCase(Locale.ROOT)
                                    .replace("!", "!!")
                                    .replace("%", "!%")
                                    .replace("_", "!_")
                            + "%";
            args.add(pattern);
            args.add(pattern);
            args.add(pattern);
        }
        if (status != null && !status.isBlank()) {
            where += " AND (" + OpenPlayService.STATE_SQL + ")=?";
            var now = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));
            args.add(now);
            args.add(now);
            args.add(status);
        }
        long total =
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM (" + OpenPlayService.VIEW + where + ") scoped",
                        Long.class,
                        sessions.viewArgs(scope.actor(), args.toArray()));
        args.add(size);
        args.add((long) page * size);
        var rows =
                sessions.views(
                        where + " ORDER BY o.start_at DESC,o.id DESC LIMIT ? OFFSET ?",
                        scope.actor(),
                        args.toArray());
        return new PageImpl<>(rows, PageRequest.of(page, size), total);
    }

    private OpenPlayService.Session accessible(long id, Scope scope) {
        var args = new ArrayList<Object>();
        String where = " WHERE " + restriction(scope, args) + " AND o.id=?";
        args.add(id);
        return sessions.views(where, scope.actor(), args.toArray()).stream()
                .findFirst()
                .orElseThrow(
                        () ->
                                new ResourceNotFoundException(
                                        "Không tìm thấy kèo trong phạm vi quản lý."));
    }

    @Transactional(readOnly = true)
    public Detail detail(long id, Authentication auth) {
        var scope = scope(auth);
        return new Detail(accessible(id, scope), scope.canClose(), true);
    }

    @Transactional(readOnly = true)
    public List<Participant> participants(long id, Authentication auth) {
        var session = accessible(id, scope(auth));
        return jdbc.query(
                """
            SELECT bp.user_id,COALESCE(NULLIF(p.full_name,''),u.username) AS name,bp.joined_at
            FROM booking_participants bp JOIN users u ON u.id=bp.user_id LEFT JOIN user_profiles p ON p.user_id=u.id
            WHERE bp.booking_id=? ORDER BY bp.joined_at,bp.user_id
            """,
                (r, i) ->
                        new Participant(
                                r.getLong(1), r.getString(2), r.getObject(3, LocalDateTime.class)),
                session.bookingId());
    }

    @Transactional(readOnly = true)
    public List<CourtOption> courts(Authentication auth) {
        var scope = scope(auth);
        var args = new ArrayList<Object>();
        String where = restriction(scope, args);
        return jdbc.query(
                "SELECT c.id,c.name,v.name AS venue,s.id AS sport_id,s.name AS sport FROM courts c JOIN venues v ON v.id=c.venue_id JOIN sports s ON s.id=c.sport_id WHERE "
                        + where
                        + " ORDER BY v.name,c.name,c.id",
                (r, i) ->
                        new CourtOption(
                                r.getLong(1),
                                r.getString(2),
                                r.getString(3),
                                r.getLong(4),
                                r.getString(5)),
                args.toArray());
    }

    public Detail close(long id, String reason, Authentication auth) {
        if (reason == null || reason.isBlank() || reason.strip().length() > 500)
            throw new IllegalArgumentException("Vui lòng nhập lý do đóng kèo (tối đa 500 ký tự).");
        var scope = scope(auth);
        if (!scope.canClose()) throw new ForbiddenException("Nhân viên không có quyền đóng kèo.");
        accessible(id, scope);
        if (scope.owner()) contracts.requireOwner(scope.actor());

        var args = new ArrayList<Object>();
        String where = restriction(scope, args);
        args.add(id);
        var locked =
                jdbc.query(
                        "SELECT o.id FROM open_play_sessions o JOIN bookings b ON b.id=o.booking_id JOIN courts c ON c.id=o.court_id JOIN venues v ON v.id=c.venue_id WHERE "
                                + where
                                + " AND o.id=? FOR UPDATE",
                        (r, i) -> r.getLong(1),
                        args.toArray());
        if (locked.isEmpty())
            throw new ResourceNotFoundException("Không tìm thấy kèo trong phạm vi quản lý.");
        jdbc.update(
                "UPDATE open_play_sessions SET closed_at=?,closed_by=?,closed_reason=? WHERE id=? AND closed_at IS NULL",
                LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")),
                scope.actor(),
                reason.strip(),
                id);
        return new Detail(accessible(id, scope), true, true);
    }

    @Transactional(readOnly = true)
    public List<DirectGuest> guests(long id, Authentication auth) {
        accessible(id, scope(auth));
        return guestRows(id);
    }

    private List<DirectGuest> guestRows(long id) {
        return jdbc.query(
                """
            SELECT g.*,u.username AS added_by_name,remover.username AS removed_by_name
            FROM open_play_direct_guests g JOIN users u ON u.id=g.added_by LEFT JOIN users remover ON remover.id=g.removed_by
            WHERE g.session_id=? ORDER BY g.added_at,g.id
            """,
                (r, n) ->
                        new DirectGuest(
                                r.getLong("id"),
                                r.getString("command_id"),
                                r.getString("name"),
                                r.getString("phone"),
                                r.getString("notes"),
                                r.getLong("added_by"),
                                r.getString("added_by_name"),
                                r.getObject("added_at", LocalDateTime.class),
                                r.getObject("removed_by", Long.class),
                                r.getString("removed_by_name"),
                                r.getObject("removed_at", LocalDateTime.class),
                                r.getString("removal_reason")),
                id);
    }

    private Scope lockGuestSession(long id, Authentication auth) {
        var scope = scope(auth);
        accessible(id, scope);
        if (scope.owner()) contracts.requireOwner(scope.actor());
        var args = new ArrayList<Object>();
        String where = restriction(scope, args);
        args.add(id);
        var rows =
                jdbc.query(
                        "SELECT o.id FROM open_play_sessions o JOIN bookings b ON b.id=o.booking_id JOIN courts c ON c.id=o.court_id JOIN venues v ON v.id=c.venue_id WHERE "
                                + where
                                + " AND o.id=? FOR UPDATE",
                        (r, n) -> r.getLong(1),
                        args.toArray());
        if (rows.isEmpty())
            throw new ResourceNotFoundException("Không tìm thấy kèo trong phạm vi quản lý.");

        accessible(id, scope(auth));
        return scope;
    }

    public DirectGuest addGuest(long id, GuestInput input, Authentication auth) {
        if (input == null) throw new IllegalArgumentException("Thiếu thông tin khách.");
        String name = input.name() == null ? "" : input.name().strip(),
                phone = normalizePhone(input.phone()),
                notes = input.notes() == null ? null : input.notes().strip();
        if (name.isBlank() || name.length() > 100 || notes != null && notes.length() > 500)
            throw new IllegalArgumentException(
                    "Họ tên tối đa 100 ký tự; ghi chú tối đa 500 ký tự.");
        try {
            if (input.commandId() == null
                    || !UUID.fromString(input.commandId()).toString().equals(input.commandId()))
                throw new IllegalArgumentException();
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Mã yêu cầu không hợp lệ.");
        }
        var scope = lockGuestSession(id, auth);
        var original =
                jdbc.queryForList(
                        "SELECT session_id,added_by,name,phone,notes FROM open_play_direct_guests WHERE command_id=?",
                        input.commandId());
        if (!original.isEmpty()) {
            var old = original.getFirst();
            if (((Number) old.get("session_id")).longValue() != id
                    || ((Number) old.get("added_by")).longValue() != scope.actor()
                    || !name.equals(old.get("name"))
                    || !phone.equals(old.get("phone"))
                    || !Objects.equals(notes, old.get("notes")))
                throw new ConflictException("Mã yêu cầu đã được dùng với thông tin khác.");
            return guestRows(id).stream()
                    .filter(g -> g.commandId().equals(input.commandId()))
                    .findFirst()
                    .orElseThrow();
        }
        var session = accessible(id, scope);
        if (!session.canJoin())
            throw new ConflictException(
                    session.remainingSlots() == 0
                            ? "Kèo đã đủ người."
                            : "Kèo đã đóng, hết hạn hoặc lượt đặt không còn hiệu lực.");
        if (jdbc.queryForObject(
                        "SELECT COUNT(*) FROM open_play_direct_guests WHERE session_id=? AND phone=? AND removed_at IS NULL",
                        Long.class,
                        id,
                        phone)
                > 0)
            throw new ConflictException("Số điện thoại này đã có khách tham gia trong kèo.");
        jdbc.update(
                "INSERT INTO open_play_direct_guests(session_id,command_id,name,phone,notes,added_by,added_at) VALUES(?,?,?,?,?,?,?)",
                id,
                input.commandId(),
                name,
                phone,
                notes,
                scope.actor(),
                LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")));
        return guestRows(id).stream()
                .filter(g -> g.commandId().equals(input.commandId()))
                .findFirst()
                .orElseThrow();
    }

    public DirectGuest removeGuest(long id, long guestId, String reason, Authentication auth) {
        if (reason == null || reason.isBlank() || reason.strip().length() > 500)
            throw new IllegalArgumentException("Vui lòng nhập lý do gỡ khách (tối đa 500 ký tự).");
        var scope = lockGuestSession(id, auth);
        var guest =
                guestRows(id).stream()
                        .filter(g -> g.id() == guestId)
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy khách trong kèo này."));
        if (guest.removedAt() != null) return guest;
        if (!accessible(id, scope).canLeave())
            throw new ConflictException(
                    "Không thể gỡ khách khi kèo đã đóng, hết hạn hoặc lượt đặt không còn hiệu lực.");
        jdbc.update(
                "UPDATE open_play_direct_guests SET removed_by=?,removed_at=?,removal_reason=? WHERE id=? AND session_id=? AND removed_at IS NULL",
                scope.actor(),
                LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")),
                reason.strip(),
                guestId,
                id);
        return guestRows(id).stream().filter(g -> g.id() == guestId).findFirst().orElseThrow();
    }

    static String normalizePhone(String value) {
        String phone = value == null ? "" : value.strip().replaceAll("[\\s().-]", "");
        if (phone.startsWith("+84")) phone = "0" + phone.substring(3);
        else if (phone.startsWith("84")) phone = "0" + phone.substring(2);
        if (!phone.matches("0[0-9]{9,10}"))
            throw new IllegalArgumentException(
                    "Nhập số điện thoại Việt Nam hợp lệ (10–11 số, bắt đầu bằng 0 hoặc +84).");
        return phone;
    }

    public record GuestInput(String commandId, String name, String phone, String notes) {}

    public record DirectGuest(
            long id,
            String commandId,
            String name,
            String phone,
            String notes,
            long addedBy,
            String addedByName,
            LocalDateTime addedAt,
            Long removedBy,
            String removedByName,
            LocalDateTime removedAt,
            String removalReason) {}

    public record Detail(
            OpenPlayService.Session session, boolean canClose, boolean canManageGuests) {}

    public record Participant(long userId, String name, LocalDateTime joinedAt) {}

    public record CourtOption(long id, String name, String venue, long sportId, String sport) {}
}
