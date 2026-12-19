package com.sporthub.service;

import com.sporthub.entity.Court;
import com.sporthub.entity.CourtPrice;
import com.sporthub.entity.CourtSchedule;
import com.sporthub.entity.TimeSlot;
import com.sporthub.entity.Venue;
import com.sporthub.repository.CourtPriceRepository;
import com.sporthub.repository.BookingDetailRepository;
import com.sporthub.repository.CourtRepository;
import com.sporthub.repository.CourtScheduleRepository;
import com.sporthub.repository.TimeSlotRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AvailabilityServiceTest {
    @Mock private CourtRepository courtRepository;
    @Mock private CourtScheduleRepository scheduleRepository;
    @Mock private CourtPriceRepository priceRepository;
    @Mock private TimeSlotRepository timeSlotRepository;
    @Mock private BookingDetailRepository bookingDetailRepository;
    @org.mockito.Spy private BookingTime bookingTime = new BookingTime(15);

    @InjectMocks private AvailabilityService service;

    private Court court;
    private TimeSlot slot;
    private final LocalDate date = LocalDate.of(2026, 11, 16);

    @BeforeEach
    void setUp() {
        court = new Court();
        court.setVenue(new Venue());
        slot = new TimeSlot();
        slot.setId(1L);
        slot.setStartTime(LocalTime.of(8, 0));
        slot.setEndTime(LocalTime.of(9, 0));
    }

    private void openCourt() {
        when(courtRepository.findById(10L)).thenReturn(Optional.of(court));
        CourtSchedule schedule = new CourtSchedule();
        schedule.setOpenTime(LocalTime.of(6, 0));
        schedule.setCloseTime(LocalTime.of(22, 0));
        when(scheduleRepository.findByCourtIdAndDayOfWeek(10L, 1))
                .thenReturn(Optional.of(schedule));
        when(timeSlotRepository.findAll()).thenReturn(List.of(slot));
    }

    private CourtPrice price(long id, Integer day, String amount) {
        CourtPrice price = new CourtPrice();
        price.setId(id);
        price.setDayOfWeek(day);
        price.setTimeSlot(slot);
        price.setPrice(new BigDecimal(amount));
        return price;
    }

    @Test
    void dateDeterminesWeekdayAndSpecificPriceWinsRegardlessOfInputOrder() {
        openCourt();
        CourtPrice generic = price(1L, null, "80000");
        CourtPrice specific = price(2L, 1, "100000");
        when(priceRepository.findByCourtIdOrderByDayOfWeekAscTimeSlotStartTimeAsc(10L))
                .thenReturn(List.of(specific, generic));
        var result = service.getAvailableSlots(10L, 7, date);
        assertEquals(new BigDecimal("100000"), result.get(0).getPrice());
        assertTrue(result.get(0).isAvailable());
        verify(scheduleRepository).findByCourtIdAndDayOfWeek(10L, 1);
    }

    @Test
    void ignoresInactiveExpiredAndFuturePricesAndIncludesDateBoundaries() {
        openCourt();
        CourtPrice generic = price(1L, null, "80000");
        generic.setEffectiveFrom(date);
        generic.setEffectiveTo(date);
        CourtPrice expired = price(2L, 1, "120000");
        expired.setEffectiveTo(date.minusDays(1));
        CourtPrice future = price(3L, 1, "130000");
        future.setEffectiveFrom(date.plusDays(1));
        CourtPrice inactive = price(4L, 1, "140000");
        inactive.setStatus("INACTIVE");
        when(priceRepository.findByCourtIdOrderByDayOfWeekAscTimeSlotStartTimeAsc(10L))
                .thenReturn(List.of(expired, future, inactive, generic));
        assertEquals(
                new BigDecimal("80000"),
                service.getAvailableSlots(10L, null, date).get(0).getPrice());
    }

    @Test
    void maintenanceOrInactiveVenueHasNoSlots() {
        when(courtRepository.findById(10L)).thenReturn(Optional.of(court));
        court.setStatus("MAINTENANCE");
        assertTrue(service.getAvailableSlots(10L, null, date).isEmpty());
        court.setStatus("AVAILABLE");
        court.getVenue().setStatus("INACTIVE");
        assertTrue(service.getAvailableSlots(10L, null, date).isEmpty());
        verifyNoInteractions(scheduleRepository, priceRepository, timeSlotRepository);
    }

    @Test
    void missingScheduleHasNoSlots() {
        when(courtRepository.findById(10L)).thenReturn(Optional.of(court));
        assertTrue(service.getAvailableSlots(10L, null, date).isEmpty());
    }

    @Test
    void overlappingBookingBlocksDifferentlySizedSlot() {
        openCourt();
        TimeSlot occupied = new TimeSlot();
        occupied.setId(2L);
        occupied.setStartTime(LocalTime.of(8, 30));
        occupied.setEndTime(LocalTime.of(9, 30));
        when(priceRepository.findByCourtIdOrderByDayOfWeekAscTimeSlotStartTimeAsc(10L))
                .thenReturn(List.of(price(1L, null, "80000")));
        when(bookingDetailRepository.findOccupiedSlots(
                        org.mockito.ArgumentMatchers.eq(10L),
                        org.mockito.ArgumentMatchers.eq(date),
                        org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(occupied));
        var result = service.getAvailableSlots(10L, null, date).getFirst();
        assertFalse(result.isAvailable());
        assertEquals(new BigDecimal("80000"), result.getPrice());
    }

    @Test
    void unpricedSlotIsNotAvailable() {
        openCourt();
        var result = service.getAvailableSlots(10L, null, date);
        assertFalse(result.get(0).isAvailable());
        assertNull(result.get(0).getPrice());
    }

    @Test
    void invalidOrMissingDayIsRejected() {
        assertThrows(
                IllegalArgumentException.class, () -> service.getAvailableSlots(10L, null, null));
        assertThrows(IllegalArgumentException.class, () -> service.getAvailableSlots(10L, 0, null));
        assertThrows(IllegalArgumentException.class, () -> service.getAvailableSlots(10L, 8, null));
    }

    @Test
    void legacyWeekdayRequestStillWorks() {
        openCourt();
        assertEquals(1, service.getAvailableSlots(10L, 1).size());
    }
}
