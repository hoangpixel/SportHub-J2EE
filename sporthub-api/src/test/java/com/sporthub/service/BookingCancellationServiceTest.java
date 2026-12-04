package com.sporthub.service;

import com.sporthub.dto.response.BookingCancellationQuoteResponse;
import com.sporthub.entity.Booking;
import com.sporthub.entity.Payment;
import com.sporthub.enums.BookingStatus;
import com.sporthub.enums.PaymentStatus;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.BookingRepository;
import com.sporthub.repository.PaymentRepository;
import com.sporthub.security.AuthHelper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BookingCancellationServiceTest {
    @Mock private BookingRepository bookingRepository;
    @Mock private PaymentRepository paymentRepository;
    @Mock private AuthHelper authHelper;
    @Spy private BookingTime bookingTime = new BookingTime(15);
    @Spy private BookingRefundPolicy refundPolicy = new BookingRefundPolicy();
    @InjectMocks private BookingCancellationService service;
    private Booking booking;

    @BeforeEach
    void setUp() {
        booking = BookingTestData.booking();
        lenient().when(bookingRepository.findById(1L)).thenReturn(Optional.of(booking));
        lenient().when(authHelper.getCurrentUserId()).thenReturn(1L);
        lenient().doReturn(bookingTime.startsAt(booking).minusHours(6)).when(bookingTime).now();
    }

    @Test
    void freshlyPaidBookingUsesPaidAtFreeWindowEvenNearPlay() {
        booking.setStatus(BookingStatus.CONFIRMED);
        var start = bookingTime.startsAt(booking);
        doReturn(start.minusMinutes(8)).when(bookingTime).now();
        Payment payment = new Payment();
        payment.setAmount(new BigDecimal("300000.00"));
        payment.setPaidAt(start.minusMinutes(15));
        when(paymentRepository.findByBookingIdAndStatus(1L, PaymentStatus.COMPLETED))
                .thenReturn(Optional.of(payment));
        assertEquals(100, service.quote(1L).refundPercentage());
        payment.setPaidAt(start.minusMinutes(14));
        assertEquals(90, service.quote(1L).refundPercentage());
    }

    @Test
    void quotesActualPaymentInsteadOfOriginalPriceWithoutChangingState() {
        booking.setStatus(BookingStatus.CONFIRMED);
        booking.setSubtotal(new BigDecimal("400000.00"));
        booking.setDiscountAmount(new BigDecimal("100000.00"));
        booking.setTotalAmount(new BigDecimal("300000.00"));
        Payment payment = new Payment();
        payment.setAmount(new BigDecimal("300000.00"));
        payment.setStatus(PaymentStatus.COMPLETED);
        payment.setPaidAt(bookingTime.startsAt(booking).minusDays(2));
        when(paymentRepository.findByBookingIdAndStatus(1L, PaymentStatus.COMPLETED))
                .thenReturn(Optional.of(payment));

        BookingCancellationQuoteResponse quote = service.quote(1L);

        assertEquals(80, quote.refundPercentage());
        assertEquals(new BigDecimal("300000.00"), quote.paidAmount());
        assertEquals(new BigDecimal("240000.00"), quote.refundAmount());
        assertEquals(new BigDecimal("60000.00"), quote.retainedAmount());
        assertFalse(quote.cancellationEnabled());
        assertEquals(BookingStatus.CONFIRMED, booking.getStatus());
        assertEquals(PaymentStatus.COMPLETED, payment.getStatus());
        verify(bookingRepository, never()).save(any());
        verify(paymentRepository, never()).save(any());
    }

    @Test
    void unpaidLiveHoldHasNoRefundAndCanUseExistingCancelRoute() {
        booking.setCreatedAt(bookingTime.now().minusMinutes(1));
        BookingCancellationQuoteResponse quote = service.quote(1L);
        assertEquals(new BigDecimal("0.00"), quote.paidAmount());
        assertEquals(new BigDecimal("0.00"), quote.refundAmount());
        assertEquals(0, quote.refundPercentage());
        assertTrue(quote.cancellationEnabled());
    }

    @Test
    void expiredPendingHoldIsRejectedAtExpiry() {
        booking.setCreatedAt(bookingTime.now().minusMinutes(15));
        assertThrows(ConflictException.class, () -> service.quote(1L));
        verifyNoInteractions(paymentRepository);
    }

    @Test
    void pendingBookingWithPaymentIsNotQuotedAsUnpaid() {
        booking.setCreatedAt(bookingTime.now().minusMinutes(1));
        when(paymentRepository.existsByBookingId(1L)).thenReturn(true);
        assertThrows(ConflictException.class, () -> service.quote(1L));
    }

    @Test
    void confirmedBookingRequiresCompletedPayment() {
        booking.setStatus(BookingStatus.CONFIRMED);
        assertThrows(ConflictException.class, () -> service.quote(1L));
    }

    @Test
    void otherUserIncludingCourtOwnerCannotQuoteBookersCancellation() {
        when(authHelper.getCurrentUserId()).thenReturn(2L);
        assertThrows(ForbiddenException.class, () -> service.quote(1L));
        verifyNoInteractions(paymentRepository);
    }

    @Test
    void missingBookingReturnsNotFound() {
        when(bookingRepository.findById(1L)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> service.quote(1L));
    }

    @ParameterizedTest
    @EnumSource(
            value = BookingStatus.class,
            names = {"CANCELLED", "COMPLETED", "EXPIRED"})
    void terminalBookingsCannotBeQuoted(BookingStatus status) {
        booking.setStatus(status);
        assertThrows(ConflictException.class, () -> service.quote(1L));
        verifyNoInteractions(paymentRepository);
    }

    @Test
    void exactStartTimeIsRejected() {
        booking.setStatus(BookingStatus.CONFIRMED);
        doReturn(bookingTime.startsAt(booking)).when(bookingTime).now();
        assertThrows(ConflictException.class, () -> service.quote(1L));
        verifyNoInteractions(paymentRepository);
    }

    @Test
    void usesFirstSlotEvenWhenDetailsAreNotChronological() {
        booking.setCreatedAt(bookingTime.now().minusMinutes(1));
        var earlierDetail = new com.sporthub.entity.BookingDetail();
        earlierDetail.setBookingDate(booking.getBookingDate());
        earlierDetail.setTimeSlot(BookingTestData.slot(2L, 11, 12));
        booking.getDetails().add(earlierDetail);
        assertThrows(ConflictException.class, () -> service.quote(1L));
        verifyNoInteractions(paymentRepository);
    }
}
