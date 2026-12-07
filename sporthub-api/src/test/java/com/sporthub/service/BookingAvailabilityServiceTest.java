package com.sporthub.service;

import com.sporthub.entity.*;
import com.sporthub.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static com.sporthub.service.BookingTestData.NOW;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BookingAvailabilityServiceTest {
    @Mock private CourtRepository courtRepository;
    @Mock private CourtScheduleRepository scheduleRepository;
    @Mock private CourtPriceRepository priceRepository;
    @Mock private TimeSlotRepository timeSlotRepository;
    @Mock private BookingDetailRepository detailRepository;
    @Mock private BookingMatchOccupancyRepository matchOccupancyRepository;
    @Spy private BookingTime bookingTime = new BookingTime(15);
    @InjectMocks private BookingAvailabilityService availabilityService;
    private final LocalDate date = NOW.toLocalDate().plusDays(1);
    private Court court;
    private TimeSlot slot;

    @BeforeEach
    void setUp() {
        court = BookingTestData.court();
        slot = BookingTestData.slot(1L, 18, 19);
        when(courtRepository.findById(1L)).thenReturn(Optional.of(court));
        doReturn(NOW).when(bookingTime).now();
    }

    private void openSchedule() {
        CourtSchedule schedule = new CourtSchedule();
        schedule.setOpenTime(LocalTime.of(6, 0));
        schedule.setCloseTime(LocalTime.of(23, 0));
        when(scheduleRepository.findByCourtIdAndDayOfWeek(1L, date.getDayOfWeek().getValue()))
                .thenReturn(Optional.of(schedule));
        when(timeSlotRepository.findAll()).thenReturn(List.of(slot));
    }

    private CourtPrice price(Long id, Integer dayOfWeek, String amount) {
        CourtPrice price = new CourtPrice();
        price.setId(id);
        price.setTimeSlot(slot);
        price.setDayOfWeek(dayOfWeek);
        price.setPrice(new BigDecimal(amount));
        return price;
    }

    @Test
    void daySpecificPriceOverridesDefaultAndUsesSlotPriceNotHourlyRate() {
        openSchedule();
        CourtPrice defaultPrice = price(1L, null, "100000");
        CourtPrice specific = price(2L, date.getDayOfWeek().getValue(), "150000");
        when(priceRepository.findByCourtIdOrderByDayOfWeekAscTimeSlotStartTimeAsc(1L))
                .thenReturn(List.of(specific, defaultPrice));
        var quote = availabilityService.getAvailableSlots(1L, date).getFirst();
        assertTrue(quote.isAvailable());
        assertEquals(new BigDecimal("150000"), quote.getPrice());
    }

    @Test
    void ignoresPriceOutsideEffectiveDateRange() {
        openSchedule();
        CourtPrice futurePrice = price(2L, date.getDayOfWeek().getValue(), "150000");
        futurePrice.setEffectiveFrom(date.plusDays(1));
        when(priceRepository.findByCourtIdOrderByDayOfWeekAscTimeSlotStartTimeAsc(1L))
                .thenReturn(List.of(price(1L, null, "100000"), futurePrice));
        assertEquals(
                new BigDecimal("100000"),
                availabilityService.getAvailableSlots(1L, date).getFirst().getPrice());
    }

    @Test
    void bookedSlotIsUnavailable() {
        openSchedule();
        when(priceRepository.findByCourtIdOrderByDayOfWeekAscTimeSlotStartTimeAsc(1L))
                .thenReturn(List.of(price(1L, null, "100000")));
        when(detailRepository.overlaps(
                        1L,
                        date,
                        slot.getStartTime(),
                        slot.getEndTime(),
                        NOW.minusMinutes(15),
                        NOW,
                        NOW.toLocalDate(),
                        NOW.toLocalTime(), NOW.minusMinutes(5).toLocalDate(), bookingTime.queryTime(NOW.minusMinutes(5))))
                .thenReturn(true);
        assertFalse(availabilityService.getAvailableSlots(1L, date).getFirst().isAvailable());
    }

    @Test
    void missingPriceCannotBeBooked() {
        openSchedule();
        assertFalse(availabilityService.getAvailableSlots(1L, date).getFirst().isAvailable());
    }

    @Test
    void zeroPriceCannotBeBooked() {
        openSchedule();
        when(priceRepository.findByCourtIdOrderByDayOfWeekAscTimeSlotStartTimeAsc(1L))
                .thenReturn(List.of(price(1L, null, "0")));
        assertFalse(availabilityService.getAvailableSlots(1L, date).getFirst().isAvailable());
    }

    @Test
    void courtWithoutScheduleHasNoAvailability() {
        assertTrue(availabilityService.getAvailableSlots(1L, date).isEmpty());
        verifyNoInteractions(timeSlotRepository, priceRepository, detailRepository);
    }

    @Test
    void inactiveVenueHasNoAvailability() {
        court.getVenue().setStatus("INACTIVE");
        assertTrue(availabilityService.getAvailableSlots(1L, date).isEmpty());
        verifyNoInteractions(scheduleRepository);
    }

    @Test
    void pastDateIsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> availabilityService.getAvailableSlots(1L, NOW.toLocalDate().minusDays(1)));
    }
}
