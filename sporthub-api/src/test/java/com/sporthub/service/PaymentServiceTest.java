package com.sporthub.service;

import com.sporthub.dto.request.CreatePaymentRequest;
import com.sporthub.dto.response.PaymentResponse;
import com.sporthub.entity.Booking;
import com.sporthub.enums.BookingStatus;
import com.sporthub.enums.PaymentMethod;
import com.sporthub.enums.PaymentStatus;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.repository.BookingRepository;
import com.sporthub.repository.PaymentRepository;
import com.sporthub.security.AuthHelper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import static com.sporthub.service.BookingTestData.NOW;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {
    @Mock private BookingService bookingService;
    @Mock private BookingRepository bookingRepository;
    @Mock private PaymentRepository paymentRepository;
    @Mock private AuthHelper authHelper;
    @Mock private VoucherService voucherService;
    @Spy private BookingTime bookingTime = new BookingTime(15);
    private PaymentService paymentService;

    @BeforeEach
    void setUp() {
        paymentService =
                new PaymentService(
                        bookingService,
                        bookingRepository,
                        paymentRepository,
                        authHelper,
                        bookingTime,
                        voucherService,
                        true);
        lenient().doReturn(NOW).when(bookingTime).now();
    }

    private CreatePaymentRequest request() {
        CreatePaymentRequest request = new CreatePaymentRequest();
        request.setBookingId(1L);
        request.setPaymentMethod(PaymentMethod.BANK_TRANSFER);
        return request;
    }

    @Test
    void ownerHistoryUsesAuthenticatedOwnerAndDoesNotReadAllPayments() {
        when(authHelper.getCurrentUserId()).thenReturn(12L);
        when(paymentRepository.findByCourtOwnerId(eq(12L), any()))
                .thenReturn(org.springframework.data.domain.Page.empty());
        assertTrue(paymentService.getOwnerPayments(0, 10).isEmpty());
        verify(paymentRepository).findByCourtOwnerId(12L, BookingService.pageRequest(0, 10));
        verify(paymentRepository, never())
                .findAll(any(org.springframework.data.domain.Pageable.class));
    }

    @Test
    void ownerHistoryRejectsOversizedPage() {
        assertThrows(IllegalArgumentException.class, () -> paymentService.getOwnerPayments(0, 101));
        verifyNoInteractions(paymentRepository);
    }

    @Test
    void adminHistoryFailsClosedWithoutAdminAuthentication() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
        assertThrows(ForbiddenException.class, () -> paymentService.getAdminPayments(0, 10));
        verifyNoInteractions(paymentRepository);
    }

    @Test
    void adminHistoryReturnsRefundAndNetAmounts() {
        var context =
                org.springframework.security.core.context.SecurityContextHolder
                        .createEmptyContext();
        context.setAuthentication(
                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                        "admin",
                        "unused",
                        java.util.List.of(
                                new org.springframework.security.core.authority
                                        .SimpleGrantedAuthority("ROLE_ADMIN"))));
        org.springframework.security.core.context.SecurityContextHolder.setContext(context);
        try {
            var payment = new com.sporthub.entity.Payment();
            payment.setBooking(BookingTestData.booking());
            payment.setAmount(new java.math.BigDecimal("90000.00"));
            payment.setRefundedAmount(new java.math.BigDecimal("72000.00"));
            payment.setStatus(PaymentStatus.PARTIALLY_REFUNDED);
            payment.setTransactionCode("MOCK-test");
            when(paymentRepository.findAll(any(org.springframework.data.domain.Pageable.class)))
                    .thenReturn(
                            new org.springframework.data.domain.PageImpl<>(
                                    java.util.List.of(payment)));
            var result = paymentService.getAdminPayments(0, 10).getContent().getFirst();
            assertEquals(new java.math.BigDecimal("18000.00"), result.netAmount());
            assertEquals(new java.math.BigDecimal("72000.00"), result.refundedAmount());
            assertTrue(result.mock());
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    @Test
    void successfulMockPaymentConfirmsButDoesNotCompleteBooking() {
        Booking booking = BookingTestData.booking();
        when(bookingService.lockBooking(1L)).thenReturn(booking);
        when(paymentRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        PaymentResponse response = paymentService.createPayment(request());
        assertEquals(BookingStatus.CONFIRMED, booking.getStatus());
        assertEquals(PaymentStatus.COMPLETED, response.status());
        assertEquals(booking.getTotalAmount(), response.amount());
        assertTrue(response.mock());
        assertTrue(response.transactionCode().startsWith("MOCK-"));
        verify(bookingService).requireBooker(booking);
        verify(bookingRepository).save(booking);
    }

    @Test
    void disabledMockDoesNotRecordMoney() {
        PaymentService disabled =
                new PaymentService(
                        bookingService,
                        bookingRepository,
                        paymentRepository,
                        authHelper,
                        bookingTime,
                        voucherService,
                        false);
        assertThrows(ConflictException.class, () -> disabled.createPayment(request()));
        verifyNoInteractions(paymentRepository, bookingRepository, bookingService);
    }

    @Test
    void rejectsExpiredHoldAtExactDeadline() {
        Booking booking = BookingTestData.booking();
        booking.setCreatedAt(NOW.minusMinutes(15));
        when(bookingService.lockBooking(1L)).thenReturn(booking);
        assertThrows(ConflictException.class, () -> paymentService.createPayment(request()));
        verify(paymentRepository, never()).save(any());
    }

    @Test
    void rejectsRepeatedPayment() {
        Booking booking = BookingTestData.booking();
        when(bookingService.lockBooking(1L)).thenReturn(booking);
        when(paymentRepository.existsByBookingId(1L)).thenReturn(true);
        assertThrows(ConflictException.class, () -> paymentService.createPayment(request()));
        verify(paymentRepository, never()).save(any());
    }

    @Test
    void rejectsCancelledBooking() {
        Booking booking = BookingTestData.booking();
        booking.setStatus(BookingStatus.CANCELLED);
        when(bookingService.lockBooking(1L)).thenReturn(booking);
        assertThrows(ConflictException.class, () -> paymentService.createPayment(request()));
    }

    @Test
    void rejectsPaymentByAnotherUser() {
        Booking booking = BookingTestData.booking();
        when(bookingService.lockBooking(1L)).thenReturn(booking);
        doThrow(new ForbiddenException("Not your booking"))
                .when(bookingService)
                .requireBooker(booking);
        assertThrows(ForbiddenException.class, () -> paymentService.createPayment(request()));
        verifyNoInteractions(paymentRepository);
    }

    @Test
    void bookingUpdateFailurePreventsPaymentInsert() {
        Booking booking = BookingTestData.booking();
        when(bookingService.lockBooking(1L)).thenReturn(booking);
        when(bookingRepository.save(booking)).thenThrow(new IllegalStateException("Write failed"));
        assertThrows(IllegalStateException.class, () -> paymentService.createPayment(request()));
        verify(paymentRepository, never()).save(any());
    }
}
