package com.sporthub.service;

import com.sporthub.dto.request.MatchScheduleRequest;
import com.sporthub.entity.Match;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.CourtRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

@Service
@RequiredArgsConstructor
public class CourtMatchSchedulePolicy implements MatchSchedulePolicy {
    private final CourtRepository courts;
    private final JdbcTemplate jdbc;

    @Override
    public void validateAndLock(Match match, MatchScheduleRequest request) {
        var start = request.startAt();
        var end = request.endAt();
        if (!start.toLocalDate().equals(end.toLocalDate())) {
            throw new IllegalArgumentException(
                    "Lịch thi đấu phải bắt đầu và kết thúc trong cùng một ngày.");
        }

        var court =
                courts.findForUpdate(request.courtId())
                        .orElseThrow(
                                () -> new ResourceNotFoundException("Không tìm thấy sân thi đấu."));
        if (!"AVAILABLE".equals(court.getStatus())) {
            throw new ConflictException("Sân thi đấu không ở trạng thái sẵn sàng.");
        }

        Integer configuredDuration = match.getTournament().getMatchDurationMinutes();
        int minutes = configuredDuration == null ? 90 : configuredDuration;
        if (minutes <= 0) {
            throw new ConflictException("Giải đấu chưa có thời lượng trận hợp lệ.");
        }
        if (!Duration.between(start, end).equals(Duration.ofMinutes(minutes))) {
            throw new IllegalArgumentException(
                    "Thời lượng trận đấu phải đúng " + minutes + " phút theo cấu hình giải.");
        }

        var openingHours =
                jdbc.query(
                        """
            SELECT open_time, close_time FROM court_schedules
            WHERE court_id = ? AND day_of_week = ? AND is_active = true
            """,
                        (row, index) ->
                                new OpeningHours(
                                        row.getTime("open_time").toLocalTime(),
                                        row.getTime("close_time").toLocalTime()),
                        court.getId(),
                        start.getDayOfWeek().getValue());
        if (openingHours.isEmpty()) {
            throw new ConflictException(
                    "Sân không có lịch mở cửa đang hoạt động vào ngày thi đấu.");
        }
        var hours = openingHours.getFirst();
        if (start.toLocalTime().isBefore(hours.open())
                || end.toLocalTime().isAfter(hours.close())) {
            throw new ConflictException("Khung giờ thi đấu nằm ngoài giờ mở cửa của sân.");
        }

        Long bookings =
                jdbc.queryForObject(
                        """
            SELECT COUNT(*) FROM booking_details bd
            JOIN bookings b ON b.id = bd.booking_id
            JOIN time_slots ts ON ts.id = bd.time_slot_id
            WHERE bd.court_id = ? AND bd.booking_date = ?
              AND b.status NOT IN ('CANCELLED', 'CANCELED', 'EXPIRED', 'REJECTED')
              AND ts.start_time < ? AND ts.end_time > ?
            """,
                        Long.class,
                        court.getId(),
                        start.toLocalDate(),
                        end.toLocalTime(),
                        start.toLocalTime());
        if (bookings > 0) {
            throw new ConflictException(
                    "Sân đã có khách đặt lịch trong khung giờ này. Vui lòng chọn sân hoặc khung giờ khác.");
        }

        Long matches =
                jdbc.queryForObject(
                        """
            SELECT COUNT(*) FROM matches
            WHERE court_id = ? AND id <> ? AND status IN ('SCHEDULED', 'IN_PROGRESS')
              AND scheduled_start_at < ? AND scheduled_end_at > ?
            """,
                        Long.class,
                        court.getId(),
                        match.getId(),
                        end,
                        start);
        if (matches > 0) {
            throw new ConflictException(
                    "Sân đã có trận đấu khác được xếp lịch trong khung giờ này.");
        }
    }

    private record OpeningHours(java.time.LocalTime open, java.time.LocalTime close) {}
}
