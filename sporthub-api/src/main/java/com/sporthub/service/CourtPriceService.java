package com.sporthub.service;

import com.sporthub.dto.request.CourtPriceRequest;
import com.sporthub.dto.request.GenerateCourtPricesRequest;
import com.sporthub.dto.response.CourtPriceResponse;
import com.sporthub.entity.Court;
import com.sporthub.entity.CourtPrice;
import com.sporthub.entity.TimeSlot;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.CourtPriceRepository;
import com.sporthub.repository.CourtRepository;
import com.sporthub.repository.TimeSlotRepository;
import com.sporthub.security.VenueManagementAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.time.LocalDate;
import java.util.Objects;
import java.time.Duration;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class CourtPriceService {

    private final CourtPriceRepository priceRepository;
    private final CourtRepository courtRepository;
    private final TimeSlotRepository timeSlotRepository;

    @Transactional(readOnly = true)
    public List<CourtPriceResponse> getPrices(Long courtId) {

        if (!courtRepository.existsById(courtId)) {
            throw new ResourceNotFoundException("Không tìm thấy court có id = " + courtId);
        }

        return priceRepository
                .findByCourtIdOrderByDayOfWeekAscTimeSlotStartTimeAsc(courtId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public List<CourtPriceResponse> updatePrices(
            Long ownerId, Long courtId, List<CourtPriceRequest> requests) {

        Court court =
                courtRepository
                        .findForUpdate(courtId)
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy court có id = " + courtId));

        if (!VenueManagementAccess.canManage(ownerId, court.getVenue().getOwner().getId())) {
            throw new ForbiddenException("Bạn không có quyền cập nhật giá của court này");
        }

        for (int index = 0; index < requests.size(); index++) {
            CourtPriceRequest request = requests.get(index);
            if (request == null
                    || request.getTimeSlotId() == null
                    || request.getPrice() == null
                    || request.getPrice().signum() < 0
                    || (request.getDayOfWeek() != null
                            && (request.getDayOfWeek() < 1 || request.getDayOfWeek() > 7))) {
                throw new IllegalArgumentException(
                        "Khung giờ, thứ áp dụng hoặc giá không hợp lệ. Giá phải không âm.");
            }
            if (request.getEffectiveFrom() != null
                    && request.getEffectiveTo() != null
                    && request.getEffectiveFrom().isAfter(request.getEffectiveTo())) {
                throw new IllegalArgumentException(
                        "Ngày bắt đầu hiệu lực không được sau ngày kết thúc.");
            }
            for (int otherIndex = index + 1; otherIndex < requests.size(); otherIndex++) {
                CourtPriceRequest other = requests.get(otherIndex);
                if (other == null) {
                    throw new IllegalArgumentException("Dòng giá không được để trống.");
                }
                if (Objects.equals(request.getTimeSlotId(), other.getTimeSlotId())
                        && Objects.equals(request.getDayOfWeek(), other.getDayOfWeek())
                        && overlaps(request, other)) {
                    throw new ConflictException(
                            "Các khoảng hiệu lực của cùng khung giờ và thứ áp dụng không được chồng lấn.");
                }
            }
        }

        List<CourtPrice> prices =
                requests.stream()
                        .map(
                                req -> {
                                    TimeSlot timeSlot =
                                            timeSlotRepository
                                                    .findById(req.getTimeSlotId())
                                                    .orElseThrow(
                                                            () ->
                                                                    new ResourceNotFoundException(
                                                                            "Không tìm thấy time slot có id = "
                                                                                    + req
                                                                                            .getTimeSlotId()));

                                    if (!"ACTIVE".equals(timeSlot.getStatus())) {
                                        throw new IllegalArgumentException(
                                                "Chỉ được lưu giá cho khung giờ đang hoạt động. Kiểm tra danh mục khung giờ dùng chung.");
                                    }

                                    CourtPrice price = new CourtPrice();
                                    price.setCourt(court);
                                    price.setTimeSlot(timeSlot);
                                    price.setDayOfWeek(req.getDayOfWeek());
                                    price.setPrice(req.getPrice());
                                    price.setEffectiveFrom(req.getEffectiveFrom());
                                    price.setEffectiveTo(req.getEffectiveTo());

                                    return price;
                                })
                        .toList();

        priceRepository.deleteByCourtId(courtId);
        priceRepository.flush();

        return priceRepository.saveAll(prices).stream().map(this::toResponse).toList();
    }

    @Transactional
    public List<CourtPriceResponse> generatePrices(
            Long ownerId, Long courtId, GenerateCourtPricesRequest request) {
        Court court =
                courtRepository
                        .findForUpdate(courtId)
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy sân: " + courtId));
        if (!VenueManagementAccess.canManage(ownerId, court.getVenue().getOwner().getId())) {
            throw new ForbiddenException("Chỉ chủ sở hữu cơ sở mới được sinh bảng giá sân.");
        }
        int duration =
                request.getDurationMinutes() != null
                        ? request.getDurationMinutes()
                        : court.getSport().getDefaultMatchDurationMinutes() != null
                                ? court.getSport().getDefaultMatchDurationMinutes()
                                : 60;
        if (duration < 1
                || duration > 1440
                || request.getBasePrice() == null
                || request.getBasePrice().signum() < 0
                || (request.getPeakPrice() != null && request.getPeakPrice().signum() < 0)
                || request.getPeakStartTime() == null
                || request.getPeakEndTime() == null
                || !request.getPeakStartTime().isBefore(request.getPeakEndTime())
                || (request.getDayOfWeek() != null
                        && (request.getDayOfWeek() < 1 || request.getDayOfWeek() > 7))
                || (request.getEffectiveFrom() != null
                        && request.getEffectiveTo() != null
                        && request.getEffectiveFrom().isAfter(request.getEffectiveTo()))) {
            throw new IllegalArgumentException(
                    "Kiểm tra thời lượng 1–1440 phút, giá không âm, giờ cao điểm bắt đầu trước kết thúc và ngày hiệu lực hợp lệ.");
        }
        Map<String, TimeSlot> slots = new LinkedHashMap<>();
        for (var schedule : court.getSchedules()) {
            if (!Boolean.TRUE.equals(schedule.getIsActive())
                    || (request.getDayOfWeek() != null
                            && !request.getDayOfWeek().equals(schedule.getDayOfWeek()))) continue;
            LocalTime open = schedule.getOpenTime();
            LocalTime close = schedule.getCloseTime();
            if (court.getVenue().getOpenTime() != null
                    && open.isBefore(court.getVenue().getOpenTime())) {
                open = court.getVenue().getOpenTime();
            }
            if (court.getVenue().getCloseTime() != null
                    && close.isAfter(court.getVenue().getCloseTime())) {
                close = court.getVenue().getCloseTime();
            }
            for (LocalTime start = open;
                    Duration.between(start, close).toMinutes() >= duration;
                    start = start.plusMinutes(duration)) {
                LocalTime end = start.plusMinutes(duration);
                String key = start + "-" + end;
                if (slots.containsKey(key)) continue;
                LocalTime slotStart = start;
                TimeSlot slot =
                        timeSlotRepository
                                .findByStartTimeAndEndTime(start, end)
                                .orElseGet(
                                        () -> {
                                            TimeSlot created = new TimeSlot();
                                            created.setStartTime(slotStart);
                                            created.setEndTime(end);
                                            return timeSlotRepository.save(created);
                                        });
                if (!"ACTIVE".equals(slot.getStatus())) {
                    throw new ConflictException(
                            "Không thể sinh giá: khung giờ "
                                    + slot.getStartTime()
                                    + " - "
                                    + slot.getEndTime()
                                    + " (ID "
                                    + slot.getId()
                                    + ") đang ngừng hoạt động. "
                                    + "Vào Quản lý danh mục khung giờ dùng chung, lọc Ngừng hoạt động, "
                                    + "chọn Sửa và chuyển sang Hoạt động trước khi thử lại. Bảng giá cũ được giữ nguyên.");
                }
                slots.put(key, slot);
            }
        }
        if (slots.isEmpty()) {
            throw new IllegalArgumentException(
                    "Chưa có lịch đã lưu đủ thời gian cho khung giờ được chọn. Hãy bật ngày hoạt động, kiểm tra ngày áp dụng và thời lượng, rồi lưu lịch tuần thành công trước khi sinh giá.");
        }
        List<CourtPrice> generated = new ArrayList<>();
        for (TimeSlot slot : slots.values()) {
            boolean peak =
                    !slot.getStartTime().isBefore(request.getPeakStartTime())
                            && slot.getStartTime().isBefore(request.getPeakEndTime());
            CourtPrice price = new CourtPrice();
            price.setCourt(court);
            price.setTimeSlot(slot);
            price.setDayOfWeek(request.getDayOfWeek());
            price.setPrice(
                    peak && request.getPeakPrice() != null
                            ? request.getPeakPrice()
                            : request.getBasePrice());
            price.setEffectiveFrom(request.getEffectiveFrom());
            price.setEffectiveTo(request.getEffectiveTo());
            generated.add(price);
        }
        priceRepository.deleteByCourtIdAndDayOfWeek(courtId, request.getDayOfWeek());
        court.setPeakStartTime(request.getPeakStartTime());
        court.setPeakEndTime(request.getPeakEndTime());
        priceRepository.flush();
        return priceRepository.saveAll(generated).stream().map(this::toResponse).toList();
    }

    private boolean overlaps(CourtPriceRequest first, CourtPriceRequest second) {
        LocalDate firstStart =
                first.getEffectiveFrom() == null ? LocalDate.MIN : first.getEffectiveFrom();
        LocalDate firstEnd =
                first.getEffectiveTo() == null ? LocalDate.MAX : first.getEffectiveTo();
        LocalDate secondStart =
                second.getEffectiveFrom() == null ? LocalDate.MIN : second.getEffectiveFrom();
        LocalDate secondEnd =
                second.getEffectiveTo() == null ? LocalDate.MAX : second.getEffectiveTo();
        return !firstStart.isAfter(secondEnd) && !secondStart.isAfter(firstEnd);
    }

    private CourtPriceResponse toResponse(CourtPrice p) {

        return new CourtPriceResponse(
                p.getId(),
                p.getCourt().getId(),
                p.getTimeSlot().getId(),
                p.getTimeSlot().getStartTime(),
                p.getTimeSlot().getEndTime(),
                p.getDayOfWeek(),
                p.getPrice(),
                p.getEffectiveFrom(),
                p.getEffectiveTo(),
                p.getStatus(),
                p.getCreatedAt(),
                p.getUpdatedAt());
    }
}
