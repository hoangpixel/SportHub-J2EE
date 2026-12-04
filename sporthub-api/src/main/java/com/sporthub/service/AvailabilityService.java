package com.sporthub.service;

import com.sporthub.dto.response.AvailableSlotResponse;
import com.sporthub.entity.CourtPrice;
import com.sporthub.entity.CourtSchedule;
import com.sporthub.entity.TimeSlot;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.CourtPriceRepository;
import com.sporthub.repository.BookingDetailRepository;
import com.sporthub.repository.CourtRepository;
import com.sporthub.repository.CourtScheduleRepository;
import com.sporthub.repository.TimeSlotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AvailabilityService {

    private final CourtRepository courtRepository;
    private final CourtScheduleRepository scheduleRepository;
    private final CourtPriceRepository priceRepository;
    private final TimeSlotRepository timeSlotRepository;
    private final BookingDetailRepository bookingDetailRepository;
    private final BookingTime bookingTime;

    @Transactional(readOnly = true)
    public List<AvailableSlotResponse> getAvailableSlots(
            Long courtId, Integer dayOfWeek, LocalDate date) {

        if (date == null && (dayOfWeek == null || dayOfWeek < 1 || dayOfWeek > 7)) {
            throw new IllegalArgumentException(
                    "Provide date (yyyy-MM-dd) or dayOfWeek from 1 to 7");
        }
        int requestedDay = date == null ? dayOfWeek : date.getDayOfWeek().getValue();

        var court =
                courtRepository
                        .findById(courtId)
                        .orElseThrow(
                                () -> new ResourceNotFoundException("Court not found: " + courtId));
        if (!"AVAILABLE".equals(court.getStatus())
                || !"ACTIVE".equals(court.getVenue().getStatus())) {
            return List.of();
        }

        Optional<CourtSchedule> scheduleOpt =
                scheduleRepository.findByCourtIdAndDayOfWeek(courtId, requestedDay);

        if (scheduleOpt.isEmpty() || !Boolean.TRUE.equals(scheduleOpt.get().getIsActive())) {
            return List.of();
        }

        CourtSchedule schedule = scheduleOpt.get();

        List<TimeSlot> allSlots = timeSlotRepository.findAll();

        List<TimeSlot> validSlots =
                allSlots.stream()
                        .filter(
                                slot ->
                                        !slot.getStartTime().isBefore(schedule.getOpenTime())
                                                && !slot.getEndTime()
                                                        .isAfter(schedule.getCloseTime()))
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
                        .sorted(Comparator.comparing(TimeSlot::getStartTime))
                        .toList();

        List<CourtPrice> prices =
                priceRepository.findByCourtIdOrderByDayOfWeekAscTimeSlotStartTimeAsc(courtId);
        Map<Long, CourtPrice> priceBySlot =
                prices.stream()
                        .filter(p -> "ACTIVE".equals(p.getStatus()))
                        .filter(
                                p ->
                                        p.getDayOfWeek() == null
                                                || p.getDayOfWeek().equals(requestedDay))
                        .filter(
                                p ->
                                        date == null
                                                || p.getEffectiveFrom() == null
                                                || !p.getEffectiveFrom().isAfter(date))
                        .filter(
                                p ->
                                        date == null
                                                || p.getEffectiveTo() == null
                                                || !p.getEffectiveTo().isBefore(date))
                        .collect(
                                Collectors.toMap(
                                        p -> p.getTimeSlot().getId(),
                                        p -> p,
                                        (existing, replacement) ->
                                                pricePriority().compare(existing, replacement) >= 0
                                                        ? existing
                                                        : replacement));

        List<TimeSlot> occupied =
                date == null
                        ? List.of()
                        : bookingDetailRepository.findOccupiedSlots(
                                courtId, date, bookingTime.now());
        List<AvailableSlotResponse> result = new ArrayList<>();

        for (TimeSlot slot : validSlots) {

            CourtPrice courtPrice = priceBySlot.get(slot.getId());

            BigDecimal price = courtPrice != null ? courtPrice.getPrice() : null;

            boolean available =
                    courtPrice != null
                            && occupied.stream()
                                    .noneMatch(
                                            existing ->
                                                    existing.getStartTime()
                                                                    .isBefore(slot.getEndTime())
                                                            && existing.getEndTime()
                                                                    .isAfter(slot.getStartTime()));

            result.add(
                    new AvailableSlotResponse(
                            slot.getId(),
                            slot.getStartTime(),
                            slot.getEndTime(),
                            price,
                            available));
        }

        return result;
    }

    private Comparator<CourtPrice> pricePriority() {
        return Comparator.comparing((CourtPrice price) -> price.getDayOfWeek() != null)
                .thenComparing(
                        CourtPrice::getEffectiveFrom,
                        Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(CourtPrice::getId, Comparator.nullsFirst(Comparator.naturalOrder()));
    }

    @Transactional(readOnly = true)
    public List<AvailableSlotResponse> getAvailableSlots(Long courtId, Integer dayOfWeek) {
        return getAvailableSlots(courtId, dayOfWeek, null);
    }
}
