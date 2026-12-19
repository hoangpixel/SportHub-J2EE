package com.sporthub.service;

import com.sporthub.dto.response.AvailableSlotResponse;
import com.sporthub.entity.Court;
import com.sporthub.entity.Booking;
import com.sporthub.entity.CourtPrice;
import com.sporthub.entity.CourtSchedule;
import com.sporthub.entity.TimeSlot;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.exception.ConflictException;
import com.sporthub.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

@Service
@RequiredArgsConstructor
public class BookingAvailabilityService {
    private final CourtRepository courtRepository;
    private final CourtScheduleRepository scheduleRepository;
    private final CourtPriceRepository priceRepository;
    private final TimeSlotRepository timeSlotRepository;
    private final BookingDetailRepository detailRepository;
    private final BookingMatchOccupancyRepository matchOccupancyRepository;
    private final BookingTime bookingTime;

    @Transactional(readOnly = true)
    public List<AvailableSlotResponse> getAvailableSlots(Long courtId, LocalDate date) {
        Court court =
                courtRepository
                        .findById(courtId)
                        .orElseThrow(() -> new ResourceNotFoundException("Court not found"));
        return availableSlots(court, date, null);
    }

    List<AvailableSlotResponse> availableSlots(
            Court court, LocalDate date, Collection<Long> selectedIds) {
        Long courtId = court.getId();
        LocalDateTime now = bookingTime.now();
        if (date == null || date.isBefore(now.toLocalDate())) {
            throw new IllegalArgumentException("Booking date must be today or later");
        }
        if (!"AVAILABLE".equals(court.getStatus())
                || !"ACTIVE".equals(court.getVenue().getStatus())) {
            return List.of();
        }
        int dayOfWeek = date.getDayOfWeek().getValue();
        CourtSchedule schedule =
                scheduleRepository
                        .findByCourtIdAndDayOfWeek(courtId, dayOfWeek)
                        .filter(value -> Boolean.TRUE.equals(value.getIsActive()))
                        .orElse(null);
        if (schedule == null || !schedule.getOpenTime().isBefore(schedule.getCloseTime())) {
            return List.of();
        }
        List<CourtPrice> prices =
                priceRepository.findByCourtIdOrderByDayOfWeekAscTimeSlotStartTimeAsc(courtId);
        List<TimeSlot> slots =
                selectedIds == null
                        ? timeSlotRepository.findAll()
                        : timeSlotRepository.findAllById(selectedIds);
        return slots.stream()
                .filter(slot -> "ACTIVE".equals(slot.getStatus()))
                .filter(
                        slot ->
                                court.getVenue().getOpenTime() == null
                                        || !slot.getStartTime()
                                                .isBefore(court.getVenue().getOpenTime()))
                .filter(
                        slot ->
                                court.getVenue().getCloseTime() == null
                                        || !slot.getEndTime()
                                                .isAfter(court.getVenue().getCloseTime()))
                .filter(slot -> slot.getStartTime().isBefore(slot.getEndTime()))
                .filter(
                        slot ->
                                !slot.getStartTime().isBefore(schedule.getOpenTime())
                                        && !slot.getEndTime().isAfter(schedule.getCloseTime()))
                .sorted(Comparator.comparing(TimeSlot::getStartTime).thenComparing(TimeSlot::getId))
                .map(slot -> quote(courtId, date, slot, prices, now))
                .toList();
    }

    private AvailableSlotResponse quote(
            Long courtId,
            LocalDate date,
            TimeSlot slot,
            List<CourtPrice> prices,
            LocalDateTime now) {
        CourtPrice selected =
                prices.stream()
                        .filter(price -> "ACTIVE".equals(price.getStatus()))
                        .filter(price -> price.getTimeSlot().getId().equals(slot.getId()))
                        .filter(
                                price ->
                                        price.getDayOfWeek() == null
                                                || price.getDayOfWeek()
                                                        .equals(date.getDayOfWeek().getValue()))
                        .filter(
                                price ->
                                        price.getEffectiveFrom() == null
                                                || !date.isBefore(price.getEffectiveFrom()))
                        .filter(
                                price ->
                                        price.getEffectiveTo() == null
                                                || !date.isAfter(price.getEffectiveTo()))
                        .max(
                                Comparator.comparing(
                                                (CourtPrice price) -> price.getDayOfWeek() != null)
                                        .thenComparing(
                                                CourtPrice::getEffectiveFrom,
                                                Comparator.nullsFirst(Comparator.naturalOrder()))
                                        .thenComparing(
                                                CourtPrice::getId,
                                                Comparator.nullsFirst(Comparator.naturalOrder())))
                        .orElse(null);
        BigDecimal price = selected == null ? null : selected.getPrice();
        boolean available =
                selected != null
                        && "ACTIVE".equals(selected.getStatus())
                        && price != null
                        && price.signum() > 0
                        && date.atTime(slot.getStartTime()).isAfter(now)
                        && !matchOccupancyRepository.overlaps(
                                courtId,
                                date.atTime(slot.getStartTime()),
                                date.atTime(slot.getEndTime()))
                        && !detailRepository.overlaps(
                                courtId,
                                date,
                                slot.getStartTime(),
                                slot.getEndTime(),
                                bookingTime.holdCutoff(now),
                                now,
                                now.toLocalDate(),
                                bookingTime.queryTime(now),
                                now.minusMinutes(BookingTime.PRIVATE_PAYMENT_GRACE_MINUTES).toLocalDate(),
                                bookingTime.queryTime(now.minusMinutes(BookingTime.PRIVATE_PAYMENT_GRACE_MINUTES)));
        return new AvailableSlotResponse(
                slot.getId(), slot.getStartTime(), slot.getEndTime(), price, available);
    }

    public void requireNoMatchConflict(Booking booking) {
        for (var detail : booking.getDetails()) {
            if (matchOccupancyRepository.overlaps(
                    detail.getCourt().getId(),
                    detail.getBookingDate().atTime(detail.getTimeSlot().getStartTime()),
                    detail.getBookingDate().atTime(detail.getTimeSlot().getEndTime()))) {
                throw new ConflictException("A scheduled match now occupies this booking slot");
            }
        }
    }
}
