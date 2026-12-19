package com.sporthub.service;

import com.sporthub.dto.request.*;
import com.sporthub.dto.response.BookingResponse;
import com.sporthub.enums.BookingStatus;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CourtBookingServiceTest {
    @Test
    void retainsReservationLimitBeforeDelegating() {
        var bookings = mock(BookingService.class);
        var request = new ReserveCourtRequest();
        request.setRequestId(UUID.randomUUID());
        request.setExpectedTotal(BigDecimal.ONE);
        request.setTimeSlotIds(java.util.stream.LongStream.rangeClosed(1, 25).boxed().toList());
        assertThrows(
                IllegalArgumentException.class,
                () -> new CourtBookingService(bookings).reserve(3L, 8L, request));
        verifyNoInteractions(bookings);
    }

    @Test
    void preservesReservationReceiptAndQuoteFieldsOnReplay() {
        var bookings = mock(BookingService.class);
        var response = mock(BookingResponse.class);
        when(response.id()).thenReturn(9L);
        when(response.bookingCode()).thenReturn("SH-fixture");
        when(response.status()).thenReturn(BookingStatus.PENDING);
        when(response.totalAmount()).thenReturn(BigDecimal.TEN);
        when(bookings.createReservation(eq(3L), any()))
                .thenAnswer(
                        call -> {
                            CreateBookingRequest body = call.getArgument(1);
                            assertEquals(8L, body.getCourtId());
                            assertEquals("DEMO", body.getVoucherCode());
                            assertEquals("a".repeat(64), body.getRevision());
                            return new BookingService.Creation(response, false);
                        });
        var request = new ReserveCourtRequest();
        request.setDate(LocalDate.of(2030, 1, 1));
        request.setTimeSlotIds(List.of(2L));
        request.setRequestId(UUID.randomUUID());
        request.setExpectedTotal(BigDecimal.TEN);
        request.setVoucherCode("DEMO");
        request.setRevision("a".repeat(64));
        var result = new CourtBookingService(bookings).reserve(3L, 8L, request);
        assertFalse(result.created());
        assertEquals(9L, result.receipt().id());
        assertEquals("PENDING", result.receipt().status());
    }
}
