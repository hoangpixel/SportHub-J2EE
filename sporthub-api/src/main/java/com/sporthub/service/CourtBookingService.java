package com.sporthub.service;

import com.sporthub.dto.request.ReserveCourtRequest;
import com.sporthub.dto.response.AvailableSlotResponse;
import com.sporthub.dto.response.BookingReceiptResponse;
import com.sporthub.entity.Booking;
import com.sporthub.entity.BookingDetail;
import com.sporthub.entity.Court;
import com.sporthub.entity.TimeSlot;
import com.sporthub.entity.User;
import com.sporthub.enums.UserStatus;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.BookingDetailRepository;
import com.sporthub.repository.BookingRepository;
import com.sporthub.repository.CourtRepository;
import com.sporthub.repository.TimeSlotRepository;
import com.sporthub.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CourtBookingService {
    public record ReservationResult(BookingReceiptResponse receipt, boolean created) {}
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private final CourtRepository courtRepository;
    private final UserRepository userRepository;
    private final TimeSlotRepository timeSlotRepository;
    private final BookingRepository bookingRepository;
    private final BookingDetailRepository detailRepository;
    private final BookingAvailabilityService availabilityService;
    private final BookingTime bookingTime;
    private final JdbcTemplate jdbcTemplate;

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public ReservationResult reserve(Long userId, Long courtId, ReserveCourtRequest request) {
        Court court = courtRepository.findForUpdate(courtId)
                .orElseThrow(() -> new ResourceNotFoundException("Court not found: " + courtId));
        User user = userRepository.findById(userId)
                .filter(item -> item.getStatus() == UserStatus.ACTIVE)
                .orElseThrow(() -> new IllegalArgumentException("Tài khoản không hoạt động."));
        if (request.getDate().isBefore(bookingTime.now().toLocalDate())
                || request.getDate().equals(LocalDate.of(9999, 12, 31))
                || request.getRequestId().equals(new UUID(0, 0))) {
            throw new IllegalArgumentException("Ngày, khung giờ hoặc mã yêu cầu không hợp lệ.");
        }
        if (request.getTimeSlotIds().stream().distinct().count() != request.getTimeSlotIds().size()) {
            throw new IllegalArgumentException("Không được chọn trùng khung giờ.");
        }

        String code = "SH" + request.getRequestId().toString().replace("-", "");
        var prior = bookingRepository.findByBookingCode(code);
        if (prior.isPresent()) {
            Booking booking = prior.get();
            List<Long> savedSlotIds = detailRepository.findByBookingId(booking.getId()).stream()
                    .map(detail -> detail.getTimeSlot().getId()).sorted().toList();
            List<Long> requestedIds = request.getTimeSlotIds().stream().sorted().toList();
            if (detailRepository.findByBookingId(booking.getId()).stream().anyMatch(d -> !d.getCourt().getId().equals(courtId))
                    || !booking.getUser().getId().equals(userId) || !booking.getBookingDate().equals(request.getDate())
                    || !java.util.Objects.equals(booking.getNote(), request.getNote())
                    || booking.getTotalAmount().compareTo(request.getExpectedTotal()) != 0
                    || !savedSlotIds.equals(requestedIds)) {
                throw new ConflictException("Mã yêu cầu đã được dùng cho nội dung khác.");
            }
            return new ReservationResult(receipt(booking), false);
        }

        List<TimeSlot> selected = timeSlotRepository.findAllById(request.getTimeSlotIds()).stream()
                .sorted(Comparator.comparing(TimeSlot::getStartTime)).toList();
        if (selected.size() != request.getTimeSlotIds().size() || selected.stream().anyMatch(slot ->
                !"ACTIVE".equals(slot.getStatus()) || !slot.getStartTime().isBefore(slot.getEndTime()))) {
            throw new ConflictException("Khung giờ không hoạt động hoặc có khoảng thời gian không hợp lệ.");
        }
        for (int i = 1; i < selected.size(); i++) {
            if (selected.get(i).getStartTime().isBefore(selected.get(i - 1).getEndTime())) {
                throw new ConflictException("Các khung giờ được chọn không được chồng lấn.");
            }
        }

        List<AvailableSlotResponse> choices = availabilityService.getAvailableSlots(courtId, request.getDate());
        List<AvailableSlotResponse> selectedChoices = new ArrayList<>();
        for (Long slotId : request.getTimeSlotIds()) {
            AvailableSlotResponse choice = choices.stream().filter(slot -> slot.getTimeSlotId().equals(slotId)).findFirst()
                    .orElseThrow(() -> new ConflictException("Khung giờ không khả dụng trong lịch của sân."));
            LocalDateTime slotStart = request.getDate().atTime(choice.getStartTime());
            if (!choice.isAvailable() || !slotStart.isAfter(bookingTime.now())) {
                throw new ConflictException("Khung giờ không còn hợp lệ hoặc đã qua.");
            }
            LocalDateTime slotEnd = request.getDate().atTime(choice.getEndTime());
            Integer matchCount = jdbcTemplate.queryForObject("select count(*) from matches where court_id = ? and scheduled_start_at < ? and scheduled_end_at > ? and upper(status) not in ('CANCELLED', 'CANCELED')", Integer.class, courtId, slotEnd, slotStart);
            if (matchCount != null && matchCount > 0) throw new ConflictException("Sân đã có Booking/Match trong khung giờ này.");
            selectedChoices.add(choice);
        }
        BigDecimal total = selectedChoices.stream().map(AvailableSlotResponse::getPrice).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (total.compareTo(request.getExpectedTotal()) != 0) {
            throw new ConflictException("Giá đã thay đổi. Hãy tải lại và xác nhận giá mới.");
        }

        Booking booking = new Booking();
        booking.setUser(user);
        booking.setBookingCode(code);
        booking.setBookingDate(request.getDate());
        booking.setSubtotal(total);
        booking.setDiscountAmount(BigDecimal.ZERO);
        booking.setTotalAmount(total);
        booking.setBookingType(com.sporthub.enums.BookingType.PRIVATE);
        booking.setStatus(com.sporthub.enums.BookingStatus.PENDING);
        booking.setCreatedAt(bookingTime.now());
        booking.setUpdatedAt(bookingTime.now());
        booking.setNote(request.getNote());
        bookingRepository.saveAndFlush(booking);
        List<BookingDetail> details = selectedChoices.stream().map(choice -> {
            BookingDetail detail = new BookingDetail();
            detail.setBooking(booking);
            detail.setCourt(court);
            detail.setTimeSlot(selected.stream().filter(slot -> slot.getId().equals(choice.getTimeSlotId())).findFirst().orElseThrow());
            detail.setBookingDate(request.getDate());
            detail.setUnitPrice(choice.getPrice());
            detail.setCreatedAt(booking.getCreatedAt());
            return detail;
        }).toList();
        detailRepository.saveAll(details);
        return new ReservationResult(receipt(booking), true);
    }

    private BookingReceiptResponse receipt(Booking booking) {
        return new BookingReceiptResponse(booking.getId(), booking.getBookingCode(), booking.getStatus().name(), booking.getTotalAmount());
    }
}
