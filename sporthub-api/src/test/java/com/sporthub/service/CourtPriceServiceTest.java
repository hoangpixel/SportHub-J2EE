package com.sporthub.service;

import com.sporthub.dto.request.CourtPriceRequest;
import com.sporthub.entity.Court;
import com.sporthub.entity.TimeSlot;
import com.sporthub.entity.User;
import com.sporthub.entity.Venue;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.repository.CourtPriceRepository;
import com.sporthub.repository.CourtRepository;
import com.sporthub.repository.TimeSlotRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CourtPriceServiceTest {
    @Mock private CourtPriceRepository priceRepository;
    @Mock private CourtRepository courtRepository;
    @Mock private TimeSlotRepository timeSlotRepository;
    @InjectMocks private CourtPriceService service;

    @BeforeEach
    void setUp() {
        User owner = new User();
        owner.setId(7L);
        Venue venue = new Venue();
        venue.setOwner(owner);
        Court court = new Court();
        court.setVenue(venue);
        when(courtRepository.findForUpdate(10L)).thenReturn(Optional.of(court));
    }

    private CourtPriceRequest price(Integer day, LocalDate start, LocalDate end) {
        CourtPriceRequest request = new CourtPriceRequest();
        request.setTimeSlotId(1L);
        request.setDayOfWeek(day);
        request.setPrice(new BigDecimal("80000"));
        request.setEffectiveFrom(start);
        request.setEffectiveTo(end);
        return request;
    }

    @Test
    void overlappingPricesAreRejectedBeforeDeletingExistingPrices() {
        assertThrows(
                ConflictException.class,
                () ->
                        service.updatePrices(
                                7L,
                                10L,
                                List.of(price(null, null, null), price(null, null, null))));
        verifyNoInteractions(priceRepository);
    }

    @Test
    void invertedEffectiveDatesAreRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        service.updatePrices(
                                7L,
                                10L,
                                List.of(
                                        price(
                                                1,
                                                LocalDate.of(2026, 12, 1),
                                                LocalDate.of(2026, 11, 1)))));
        verifyNoInteractions(priceRepository);
    }

    @Test
    void defaultAndWeekdayPricesCanCoexist() {
        TimeSlot slot = new TimeSlot();
        when(timeSlotRepository.findById(1L)).thenReturn(Optional.of(slot));
        when(priceRepository.saveAll(anyList())).thenReturn(List.of());
        service.updatePrices(7L, 10L, List.of(price(null, null, null), price(1, null, null)));
        verify(priceRepository).deleteByCourtId(10L);
        verify(priceRepository).saveAll(argThat(items -> ((List<?>) items).size() == 2));
    }

    @Test
    void inactiveTimeSlotDoesNotDestroyExistingPrices() {
        TimeSlot slot = new TimeSlot();
        slot.setStatus("INACTIVE");
        when(timeSlotRepository.findById(1L)).thenReturn(Optional.of(slot));
        assertThrows(
                IllegalArgumentException.class,
                () -> service.updatePrices(7L, 10L, List.of(price(null, null, null))));
        verifyNoInteractions(priceRepository);
    }

    @Test
    void anotherOwnerCannotChangePrices() {
        assertThrows(ForbiddenException.class, () -> service.updatePrices(8L, 10L, List.of()));
        verifyNoInteractions(priceRepository, timeSlotRepository);
    }

    @Test
    void emptyListClearsAllPrices() {
        when(priceRepository.saveAll(anyList())).thenReturn(List.of());
        service.updatePrices(7L, 10L, List.of());
        verify(priceRepository).deleteByCourtId(10L);
    }
}
