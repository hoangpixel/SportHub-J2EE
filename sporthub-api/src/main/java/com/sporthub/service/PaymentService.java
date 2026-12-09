package com.sporthub.service;

import com.sporthub.dto.request.CreatePaymentRequest;
import com.sporthub.dto.response.PaymentResponse;
import com.sporthub.entity.Booking;
import com.sporthub.entity.Payment;
import com.sporthub.enums.BookingStatus;
import com.sporthub.enums.PaymentStatus;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.repository.BookingRepository;
import com.sporthub.repository.PaymentRepository;
import com.sporthub.security.AuthHelper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

@Service
public class PaymentService {
    private final BookingService bookingService;
    private final BookingRepository bookingRepository;
    private final PaymentRepository paymentRepository;
    private final AuthHelper authHelper;
    private final BookingTime bookingTime;
    private final VoucherService voucherService;
    private final boolean mockEnabled;

    public PaymentService(
            BookingService bookingService,
            BookingRepository bookingRepository,
            PaymentRepository paymentRepository,
            AuthHelper authHelper,
            BookingTime bookingTime,
            VoucherService voucherService,
            @Value("${sporthub.payment.mock-enabled:false}") boolean mockEnabled) {
        this.bookingService = bookingService;
        this.bookingRepository = bookingRepository;
        this.paymentRepository = paymentRepository;
        this.authHelper = authHelper;
        this.bookingTime = bookingTime;
        this.voucherService = voucherService;
        this.mockEnabled = mockEnabled;
    }

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public PaymentResponse createPayment(CreatePaymentRequest request) {
        if (!mockEnabled) {
            throw new ConflictException(
                    "Mock payments are disabled; no real payment provider is configured");
        }
        if (request.getPaymentMethod() == null) {
            throw new IllegalArgumentException("Payment method is required");
        }
        Booking booking = bookingService.lockBooking(request.getBookingId());
        bookingService.requireBooker(booking);
        BookingService.requireSingleBooking(booking);
        bookingService.lockCourtsForPayment(booking);
        voucherService.lockForPayment(booking);
        LocalDateTime now = bookingTime.now();
        if (booking.getStatus() != BookingStatus.PENDING
                || !now.isBefore(bookingTime.expiresAt(booking))
                || paymentRepository.existsByBookingId(booking.getId())) {
            throw new ConflictException("Booking is no longer payable");
        }
        Payment payment = new Payment();
        payment.setBooking(booking);
        payment.setUser(booking.getUser());
        payment.setPaymentMethod(request.getPaymentMethod());
        payment.setAmount(booking.getTotalAmount());
        payment.setStatus(PaymentStatus.COMPLETED);
        payment.setTransactionCode("MOCK-" + UUID.randomUUID());
        payment.setPaidAt(now);
        payment.setCreatedAt(now);
        payment.setUpdatedAt(now);
        booking.setStatus(BookingStatus.CONFIRMED);
        booking.setUpdatedAt(now);
        bookingRepository.save(booking);
        return toResponse(paymentRepository.save(payment));
    }

    @Transactional(readOnly = true)
    public Page<PaymentResponse> getMyPayments(int page, int size) {
        return paymentRepository
                .findByUserId(authHelper.getCurrentUserId(), BookingService.pageRequest(page, size))
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<PaymentResponse> getOwnerPayments(int page, int size) {
        return paymentRepository
                .findByCourtOwnerId(
                        authHelper.getCurrentUserId(), BookingService.pageRequest(page, size))
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<PaymentResponse> getAdminPayments(int page, int size) {
        requireAdmin();
        return paymentRepository.findAll(BookingService.pageRequest(page, size)).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<PaymentResponse> getRefundQueue(int page, int size) {
        requireAdmin();
        var paging = BookingService.pageRequest(page, size).withSort(org.springframework.data.domain.Sort.unsorted());
        return bookingService.supportsRefundRequests()
                ? paymentRepository.findRefundQueue(paging).map(this::toResponse) : Page.empty(paging);
    }

    @Transactional(readOnly = true)
    public Page<PaymentResponse> getReconciliationQueue(int page, int size) {
        requireAdmin();
        var paging = BookingService.pageRequest(page, size).withSort(org.springframework.data.domain.Sort.unsorted());
        return bookingService.supportsRefundRequests()
                ? paymentRepository.findReconciliationCandidates(paging).map(this::toResponse) : Page.empty(paging);
    }

    private void requireAdmin() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || authentication.getAuthorities().stream()
                        .noneMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()))) {
            throw new ForbiddenException("Administrator access required");
        }
    }

    private PaymentResponse toResponse(Payment payment) {
        return new PaymentResponse(
                payment.getId(),
                payment.getBooking() == null ? null : payment.getBooking().getId(),
                payment.getPaymentMethod(),
                payment.getTransactionCode(),
                payment.getAmount(),
                payment.getStatus(),
                payment.getPaidAt(),
                payment.getTransactionCode() != null
                        && payment.getTransactionCode().startsWith("MOCK-"),
                payment.getRefundedAmount(),
                payment.getAmount().subtract(payment.getRefundedAmount()),
                payment.getRefundedAt(),
                payment.getRefundTransactionCode(),
                payment.getOrderCode(),
                payment.getReconciliationReason(),
                payment.getReceivedAmount(),
                payment.getRefundRequestedAmount(),
                payment.getBookingGroup() == null ? null : payment.getBookingGroup().getId());
    }
}
