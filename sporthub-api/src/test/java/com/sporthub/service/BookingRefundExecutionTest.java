package com.sporthub.service;

import com.sporthub.entity.Booking;
import com.sporthub.entity.Payment;
import com.sporthub.enums.BookingStatus;
import com.sporthub.enums.CancellationSource;
import com.sporthub.enums.PaymentStatus;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.repository.BookingRepository;
import com.sporthub.repository.PaymentRepository;
import com.sporthub.security.AuthHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BookingRefundExecutionTest {
    @Mock private BookingRepository bookingRepository;
    @Mock private PaymentRepository paymentRepository;
    @Mock private AuthHelper authHelper;
    @Spy private BookingTime bookingTime = new BookingTime(15);
    @Spy private BookingRefundPolicy policy = new BookingRefundPolicy();
    @InjectMocks private BookingCancellationService service;
    private Booking booking;
    private Payment payment;

    @BeforeEach
    void setUp() {
        booking = BookingTestData.booking();
        booking.setStatus(BookingStatus.CONFIRMED);
        payment = new Payment();
        payment.setAmount(new BigDecimal("300000.00"));
        payment.setStatus(PaymentStatus.COMPLETED);
        payment.setTransactionCode("MOCK-test");
        payment.setPaidAt(bookingTime.startsAt(booking).minusDays(2));
        lenient().when(bookingRepository.lockById(1L)).thenReturn(Optional.of(booking));
        lenient().when(bookingRepository.save(booking)).thenReturn(booking);
        lenient()
                .when(paymentRepository.findByBookingIdAndStatus(1L, PaymentStatus.COMPLETED))
                .thenReturn(Optional.of(payment));
        lenient().when(authHelper.getCurrentUserId()).thenReturn(1L);
        lenient().doReturn(bookingTime.startsAt(booking).minusHours(6)).when(bookingTime).now();
        ReflectionTestUtils.setField(service, "mockEnabled", true);
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest
    @CsvSource({
        "12,300000.00,REFUNDED",
        "8,270000.00,PARTIALLY_REFUNDED",
        "4,240000.00,PARTIALLY_REFUNDED",
        "2,210000.00,PARTIALLY_REFUNDED",
        "1,150000.00,PARTIALLY_REFUNDED"
    })
    void persistsApprovedRefundAndAuditWithoutOverwritingOriginalAmount(
            int hours, String refund, PaymentStatus status) {
        doReturn(bookingTime.startsAt(booking).minusHours(hours)).when(bookingTime).now();
        assertEquals(booking, service.cancelByBooker(1L, new BigDecimal(refund)));
        assertEquals(new BigDecimal(refund), payment.getRefundedAmount());
        assertEquals(new BigDecimal("300000.00"), payment.getAmount());
        assertEquals(status, payment.getStatus());
        assertTrue(payment.getRefundTransactionCode().startsWith("MOCK-REFUND-"));
        assertEquals(bookingTime.now(), payment.getRefundedAt());
        assertEquals(BookingStatus.CANCELLED, booking.getStatus());
        assertEquals(CancellationSource.CUSTOMER, booking.getCancellationSource());
        assertEquals(1L, booking.getCancelledBy());
        assertEquals(bookingTime.now(), booking.getCancelledAt());
    }

    @Test
    void repeatedCustomerCancellationDoesNotIssueSecondRefundEvenAfterStart() {
        service.cancelByBooker(1L, new BigDecimal("240000.00"));
        String reference = payment.getRefundTransactionCode();
        lenient().doReturn(bookingTime.startsAt(booking).plusHours(1)).when(bookingTime).now();
        service.cancelByBooker(1L);
        assertEquals(reference, payment.getRefundTransactionCode());
        verify(paymentRepository, times(1)).save(payment);
    }

    @Test
    void staleOrMissingQuoteCannotSilentlyChangeRefundOrWriteAnything() {
        assertThrows(ConflictException.class, () -> service.cancelByBooker(1L));
        assertThrows(
                ConflictException.class,
                () -> service.cancelByBooker(1L, new BigDecimal("300000.00")));
        assertEquals(BookingStatus.CONFIRMED, booking.getStatus());
        assertEquals(PaymentStatus.COMPLETED, payment.getStatus());
        verify(paymentRepository, never()).save(any());
        verify(bookingRepository, never()).save(any());
        service.cancelByBooker(1L, new BigDecimal("240000.00"));
        assertEquals(new BigDecimal("240000.00"), payment.getRefundedAmount());
    }

    @Test
    void strangerCannotCancelOrRetry() {
        when(authHelper.getCurrentUserId()).thenReturn(99L);
        assertThrows(ForbiddenException.class, () -> service.cancelByBooker(1L));
        verify(paymentRepository, never()).save(any());
    }

    @Test
    void mockDisabledOrRealPaymentCannotBeRefunded() {
        ReflectionTestUtils.setField(service, "mockEnabled", false);
        assertThrows(ConflictException.class, () -> service.cancelByBooker(1L));
        ReflectionTestUtils.setField(service, "mockEnabled", true);
        payment.setTransactionCode("BANK-real-reference");
        assertThrows(ConflictException.class, () -> service.cancelByBooker(1L));
        assertEquals(BookingStatus.CONFIRMED, booking.getStatus());
        verify(paymentRepository, never()).save(any());
    }

    @Test
    void customerCannotCancelAtFirstStart() {
        doReturn(bookingTime.startsAt(booking)).when(bookingTime).now();
        assertThrows(ConflictException.class, () -> service.cancelByBooker(1L));
        verify(paymentRepository, never()).save(any());
    }

    @Test
    void ownerCancellationRefundsEverythingWithSpecificReasonAndRetryIsSafe() {
        when(authHelper.getCurrentUserId()).thenReturn(2L);
        service.cancelByCourt(1L, " Court maintenance ");
        service.cancelByCourt(1L, "Court maintenance");
        assertEquals(new BigDecimal("300000.00"), payment.getRefundedAmount());
        assertEquals(PaymentStatus.REFUNDED, payment.getStatus());
        assertEquals(CancellationSource.COURT, booking.getCancellationSource());
        assertEquals("Court maintenance", booking.getCancellationReason());
        verify(paymentRepository, times(1)).save(payment);
    }

    @Test
    void adminCanCancelForCourtButUnrelatedOwnerCannot() {
        when(authHelper.getCurrentUserId()).thenReturn(99L);
        assertThrows(ForbiddenException.class, () -> service.cancelByCourt(1L, "Maintenance"));
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new UsernamePasswordAuthenticationToken(
                                "admin",
                                "unused",
                                List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        service.cancelByCourt(1L, "Emergency closure");
        assertEquals(PaymentStatus.REFUNDED, payment.getStatus());
    }

    @Test
    void courtCancellationRejectsMissingReasonAndStartedPlay() {
        assertThrows(IllegalArgumentException.class, () -> service.cancelByCourt(1L, " "));
        assertThrows(
                IllegalArgumentException.class, () -> service.cancelByCourt(1L, "a".repeat(501)));
        when(authHelper.getCurrentUserId()).thenReturn(2L);
        doReturn(bookingTime.startsAt(booking)).when(bookingTime).now();
        assertThrows(ConflictException.class, () -> service.cancelByCourt(1L, "Maintenance"));
    }

    @Test
    void completedOrPreviouslyRefundedPaymentCannotBeCancelledAgainThroughAnotherSource() {
        booking.setStatus(BookingStatus.COMPLETED);
        assertThrows(ConflictException.class, () -> service.cancelByBooker(1L));
        booking.setStatus(BookingStatus.CONFIRMED);
        payment.setRefundedAmount(BigDecimal.ONE);
        assertThrows(ConflictException.class, () -> service.cancelByBooker(1L));
    }

    @Test
    void unpaidCancellationNeedsNoMockProviderAndIsIdempotent() {
        booking.setStatus(BookingStatus.PENDING);
        booking.setCreatedAt(bookingTime.now().minusMinutes(1));
        ReflectionTestUtils.setField(service, "mockEnabled", false);
        service.cancelByBooker(1L);
        service.cancelByBooker(1L);
        assertEquals(BookingStatus.CANCELLED, booking.getStatus());
        verify(paymentRepository, never()).save(any());
    }

    @Test
    void expiredUnpaidHoldCannotBeCancelled() {
        booking.setStatus(BookingStatus.PENDING);
        booking.setCreatedAt(bookingTime.now().minusMinutes(15));
        assertThrows(ConflictException.class, () -> service.cancelByBooker(1L));
        verify(paymentRepository, never()).save(any());
    }
}
