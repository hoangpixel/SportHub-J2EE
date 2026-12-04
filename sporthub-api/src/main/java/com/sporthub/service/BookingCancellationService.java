package com.sporthub.service;

import com.sporthub.dto.response.BookingCancellationQuoteResponse;
import com.sporthub.entity.Booking;
import com.sporthub.entity.Payment;
import com.sporthub.enums.BookingStatus;
import com.sporthub.enums.PaymentStatus;
import com.sporthub.enums.CancellationSource;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.BookingRepository;
import com.sporthub.repository.PaymentRepository;
import com.sporthub.security.AuthHelper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class BookingCancellationService {
    private final BookingRepository bookingRepository;
    private final PaymentRepository paymentRepository;
    private final AuthHelper authHelper;
    private final BookingTime bookingTime;
    private final BookingRefundPolicy refundPolicy;

    @Value("${sporthub.payment.mock-enabled:false}")
    private boolean mockEnabled;

    @Transactional(readOnly = true)
    public BookingCancellationQuoteResponse quote(Long bookingId) {
        Booking booking =
                bookingRepository
                        .findById(bookingId)
                        .orElseThrow(() -> new ResourceNotFoundException("Booking not found"));
        if (!booking.getUser().getId().equals(authHelper.getCurrentUserId())) {
            throw new ForbiddenException(
                    "Only the person who booked can request a cancellation quote");
        }
        BookingService.requireSingleBooking(booking);
        LocalDateTime now = bookingTime.now();
        LocalDateTime startsAt = bookingTime.startsAt(booking);
        if (booking.getStatus() != BookingStatus.PENDING
                && booking.getStatus() != BookingStatus.CONFIRMED) {
            throw new ConflictException("Booking is not eligible for cancellation");
        }
        if (!now.isBefore(startsAt)) {
            throw new ConflictException("Bookings cannot be cancelled once play has started");
        }
        if (booking.getStatus() == BookingStatus.PENDING) {
            if (!now.isBefore(bookingTime.expiresAt(booking)) || hasReceivedMoney(bookingId)) {
                throw new ConflictException("Booking is no longer an unpaid active hold");
            }
            return new BookingCancellationQuoteResponse(
                    bookingId,
                    now,
                    startsAt,
                    new BigDecimal("0.00"),
                    0,
                    new BigDecimal("0.00"),
                    new BigDecimal("0.00"),
                    true,
                    null,
                    null,
                    BookingRefundPolicy.VERSION,
                    "Asia/Ho_Chi_Minh");
        }
        Payment payment =
                paymentRepository
                        .findByBookingIdAndStatus(bookingId, PaymentStatus.COMPLETED)
                        .orElseThrow(
                                () -> new ConflictException("Booking has no completed payment"));
        BigDecimal paidAmount = payment.getAmount();
        int percentage = refundPolicy.refundPercentage(now, startsAt, payment.getPaidAt());
        BigDecimal refundAmount = refundPolicy.refundAmount(paidAmount, percentage);
        return new BookingCancellationQuoteResponse(
                bookingId,
                now,
                startsAt,
                paidAmount,
                percentage,
                refundAmount,
                paidAmount.subtract(refundAmount),
                isMockRefundEnabled(payment) || payment.getOrderCode() != null,
                payment.getPaidAt(),
                payment.getPaidAt()
                        .plusMinutes(refundPolicy.freeWindowMinutes(payment.getPaidAt(), startsAt)),
                BookingRefundPolicy.VERSION,
                "Asia/Ho_Chi_Minh");
    }

    @Transactional
    public Booking cancelByBooker(Long bookingId) {
        return cancelByBooker(bookingId, null);
    }

    @Transactional
    public Booking cancelByBooker(Long bookingId, BigDecimal expectedRefundAmount) {
        Booking booking = lockedBooking(bookingId);
        Long actorId = authHelper.getCurrentUserId();
        if (!booking.getUser().getId().equals(actorId)) {
            throw new ForbiddenException("Only the person who booked can cancel this booking");
        }
        if (booking.getStatus() == BookingStatus.CANCELLED
                && booking.getCancellationSource() == CancellationSource.CUSTOMER) {
            return booking;
        }
        BookingService.requireSingleBooking(booking);
        LocalDateTime now = bookingTime.now();
        if (!now.isBefore(bookingTime.startsAt(booking))) {
            throw new ConflictException("Bookings cannot be cancelled once play has started");
        }
        cancel(
                booking,
                actorId,
                CancellationSource.CUSTOMER,
                "Cancelled by booker",
                0,
                now,
                expectedRefundAmount);
        return bookingRepository.save(booking);
    }

    @Transactional
    public Booking cancelByCourt(Long bookingId, String reason) {
        if (reason == null || reason.isBlank() || reason.length() > 500) {
            throw new IllegalArgumentException(
                    "A specific cancellation reason of up to 500 characters is required");
        }
        Booking booking = lockedBooking(bookingId);
        Long actorId = authHelper.getCurrentUserId();
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        boolean admin =
                authentication != null
                        && authentication.getAuthorities().stream()
                                .anyMatch(
                                        authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
        boolean owner =
                !booking.getDetails().isEmpty()
                        && booking.getDetails().stream()
                                .allMatch(
                                        detail ->
                                                detail.getCourt()
                                                        .getVenue()
                                                        .getOwner()
                                                        .getId()
                                                        .equals(actorId));
        if (!admin && !owner) {
            throw new ForbiddenException(
                    "Only the court owner or an administrator can cancel on behalf of the court");
        }
        if (booking.getStatus() == BookingStatus.CANCELLED
                && booking.getCancellationSource() == CancellationSource.COURT) {
            return booking;
        }
        BookingService.requireSingleBooking(booking);
        LocalDateTime now = bookingTime.now();
        if (!now.isBefore(bookingTime.startsAt(booking))) {
            throw new ConflictException("Court cancellation is only supported before play");
        }
        cancel(booking, actorId, CancellationSource.COURT, reason.trim(), 100, now, null);
        return bookingRepository.save(booking);
    }

    private Booking lockedBooking(Long bookingId) {
        return bookingRepository
                .lockById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found"));
    }

    private void cancel(
            Booking booking,
            Long actorId,
            CancellationSource source,
            String reason,
            int percentage,
            LocalDateTime now,
            BigDecimal expectedRefundAmount) {
        if (booking.getStatus() == BookingStatus.PENDING) {
            if (!now.isBefore(bookingTime.expiresAt(booking))
                    || hasReceivedMoney(booking.getId())) {
                throw new ConflictException("Booking is no longer an unpaid active hold");
            }
        } else if (booking.getStatus() == BookingStatus.CONFIRMED) {
            Payment payment =
                    paymentRepository
                            .findByBookingIdAndStatus(booking.getId(), PaymentStatus.COMPLETED)
                            .orElseThrow(
                                    () ->
                                            new ConflictException(
                                                    "Booking has no completed payment"));
            if (!isMockRefundEnabled(payment) && payment.getOrderCode() == null) {
                throw new ConflictException(
                        "Only mock payments can be refunded while mock payments are enabled");
            }
            if (payment.getRefundTransactionCode() != null
                    || payment.getRefundedAmount().signum() != 0) {
                throw new ConflictException("Payment already has a refund");
            }
            if (source == CancellationSource.CUSTOMER) {
                percentage =
                        refundPolicy.refundPercentage(
                                now, bookingTime.startsAt(booking), payment.getPaidAt());
            }
            BigDecimal refund = refundPolicy.refundAmount(payment.getAmount(), percentage);
            if (source == CancellationSource.CUSTOMER
                    && (expectedRefundAmount == null
                            || refund.compareTo(expectedRefundAmount) != 0)) {
                throw new ConflictException(
                        "Refund quote changed or is missing. Request a new quote and confirm again");
            }
            if (payment.getOrderCode() != null) {
                payment.setRefundRequestedAmount(refund);
                if (refund.signum() > 0) payment.setReconciliationReason("REFUND_REQUIRED");
            } else {
                payment.setRefundedAmount(refund);
                payment.setRefundedAt(now);
                payment.setRefundTransactionCode("MOCK-REFUND-" + UUID.randomUUID());
                payment.setStatus(
                        refund.compareTo(payment.getAmount()) == 0
                                ? PaymentStatus.REFUNDED
                                : PaymentStatus.PARTIALLY_REFUNDED);
            }
            payment.setUpdatedAt(now);
            paymentRepository.save(payment);
        } else {
            throw new ConflictException("Booking is not eligible for cancellation");
        }
        booking.setStatus(BookingStatus.CANCELLED);
        booking.setCancelledBy(actorId);
        booking.setCancelledAt(now);
        booking.setCancellationSource(source);
        booking.setCancellationReason(reason);
        booking.setUpdatedAt(now);
    }

    private boolean isMockRefundEnabled(Payment payment) {
        return mockEnabled
                && payment.getTransactionCode() != null
                && payment.getTransactionCode().startsWith("MOCK-");
    }

    private boolean hasReceivedMoney(Long bookingId) {
        if (!paymentRepository.existsByBookingId(bookingId)) return false;
        return paymentRepository
                .findByBookingId(bookingId)
                .map(
                        p ->
                                p.getStatus() != PaymentStatus.PENDING
                                        || p.getReceivedAmount().signum() > 0)
                .orElse(true);
    }
}
