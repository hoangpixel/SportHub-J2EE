package com.sporthub.repository;

import com.sporthub.entity.Payment;
import com.sporthub.dto.response.MonthlyRevenueResponse;
import com.sporthub.enums.PaymentStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {
    boolean existsByBookingId(Long bookingId);

    Optional<Payment> findByBookingId(Long bookingId);

    Optional<Payment> findByBookingGroupId(Long groupId);

    boolean existsByBookingGroupIdAndStatus(Long groupId, PaymentStatus status);

    Optional<Payment> findByOrderCode(Long orderCode);

    boolean existsByBookingIdAndStatus(Long bookingId, PaymentStatus status);

    Optional<Payment> findByBookingIdAndStatus(Long bookingId, PaymentStatus status);

    Page<Payment> findByUserId(Long userId, Pageable pageable);

    boolean existsByRefundTransactionCode(String reference);

    @Query(value = """
            SELECT p.* FROM payments p JOIN booking_refund_requests r ON p.id=r.payment_id
            WHERE r.status<>'REFUNDED' ORDER BY r.due_at, p.id
            """, countQuery = """
            SELECT count(*) FROM booking_refund_requests WHERE status<>'REFUNDED'
            """, nativeQuery = true)
    Page<Payment> findRefundQueue(Pageable pageable);

    @Query(value = """
            SELECT p.* FROM payments p LEFT JOIN booking_refund_requests r ON p.id=r.payment_id
            WHERE p.order_code IS NOT NULL AND (
                (p.reconciliation_reason IS NOT NULL AND p.reconciliation_reason<>'REFUND_REQUIRED'
                 AND p.received_amount>0)
                OR (r.payment_id IS NULL AND p.refund_requested_amount>p.refunded_amount))
            ORDER BY p.id DESC
            """, countQuery = """
            SELECT count(*) FROM payments p LEFT JOIN booking_refund_requests r ON p.id=r.payment_id
            WHERE p.order_code IS NOT NULL AND (
                (p.reconciliation_reason IS NOT NULL AND p.reconciliation_reason<>'REFUND_REQUIRED'
                 AND p.received_amount>0)
                OR (r.payment_id IS NULL AND p.refund_requested_amount>p.refunded_amount))
            """, nativeQuery = true)
    Page<Payment> findReconciliationCandidates(Pageable pageable);

    @Query(
            """
            select p.id from Payment p
            where p.id > :afterId and p.status = com.sporthub.enums.PaymentStatus.PENDING
            and p.orderCode is not null and p.paymentLinkId is not null
            and (p.providerExpiresAt >= :cutoff or (p.bookingGroup.id is not null and p.providerExpiresAt >= :groupCutoff))
            and p.reconciliationReason is null
            order by p.id
            """)
    List<Long> findPayosIntentsToCheck(
            long afterId, LocalDateTime cutoff, LocalDateTime groupCutoff, Pageable limit);

    @Query(
            """
            select distinct p.booking.id from Payment p where p.booking.id in :bookingIds
            and p.status in (com.sporthub.enums.PaymentStatus.COMPLETED,
                com.sporthub.enums.PaymentStatus.PARTIALLY_REFUNDED, com.sporthub.enums.PaymentStatus.REFUNDED)
            """)
    java.util.Set<Long> findConsumedBookingIds(
            @Param("bookingIds") java.util.Collection<Long> bookingIds);

    @Query(
            """
            select payment from Payment payment
            where payment.revenueOwnerId = :ownerId or (payment.orderCode is null and exists (select detail.id from BookingDetail detail
                where detail.booking = payment.booking and detail.court.venue.owner.id = :ownerId)
            and not exists (select detail.id from BookingDetail detail
                where detail.booking = payment.booking and detail.court.venue.owner.id <> :ownerId))
            """)
    Page<Payment> findByCourtOwnerId(@Param("ownerId") Long ownerId, Pageable pageable);

    @Query(
            """
            select sum(payment.amount - payment.refundedAmount) from Payment payment
            where payment.status in (com.sporthub.enums.PaymentStatus.COMPLETED,
                com.sporthub.enums.PaymentStatus.PARTIALLY_REFUNDED, com.sporthub.enums.PaymentStatus.REFUNDED)
            and (:ownerId is null or (payment.bookingGroup.id is not null and payment.revenueOwnerId = :ownerId)
                 or exists (select detail.id from BookingDetail detail
                 where detail.booking = payment.booking and detail.court.venue.owner.id = :ownerId)
                 and not exists (select detail.id from BookingDetail detail
                 where detail.booking = payment.booking and detail.court.venue.owner.id <> :ownerId))
            """)
    BigDecimal revenueForDashboard(@Param("ownerId") Long ownerId);

    @Query(
            """
            select sum(payment.amount) from Payment payment
            where payment.status in (com.sporthub.enums.PaymentStatus.COMPLETED,
                com.sporthub.enums.PaymentStatus.PARTIALLY_REFUNDED, com.sporthub.enums.PaymentStatus.REFUNDED)
            and (:ownerId is null or (payment.bookingGroup.id is not null and payment.revenueOwnerId = :ownerId)
                 or exists (select detail.id from BookingDetail detail
                 where detail.booking = payment.booking and detail.court.venue.owner.id = :ownerId)
                 and not exists (select detail.id from BookingDetail detail
                 where detail.booking = payment.booking and detail.court.venue.owner.id <> :ownerId))
            """)
    BigDecimal grossRevenueForDashboard(@Param("ownerId") Long ownerId);

    @Query(
            """
            select sum(payment.refundedAmount) from Payment payment
            where payment.status in (com.sporthub.enums.PaymentStatus.COMPLETED,
                com.sporthub.enums.PaymentStatus.PARTIALLY_REFUNDED, com.sporthub.enums.PaymentStatus.REFUNDED)
            and (:ownerId is null or (payment.bookingGroup.id is not null and payment.revenueOwnerId = :ownerId)
                 or exists (select detail.id from BookingDetail detail
                 where detail.booking = payment.booking and detail.court.venue.owner.id = :ownerId)
                 and not exists (select detail.id from BookingDetail detail
                 where detail.booking = payment.booking and detail.court.venue.owner.id <> :ownerId))
            """)
    BigDecimal refundedForDashboard(@Param("ownerId") Long ownerId);

    @Query(
            """
            select new com.sporthub.dto.response.MonthlyRevenueResponse(
                year(payment.paidAt), month(payment.paidAt), sum(payment.amount - payment.refundedAmount),
                count(payment), sum(payment.amount), sum(payment.refundedAmount))
            from Payment payment
            where payment.status in (com.sporthub.enums.PaymentStatus.COMPLETED,
                com.sporthub.enums.PaymentStatus.PARTIALLY_REFUNDED, com.sporthub.enums.PaymentStatus.REFUNDED)
            and payment.paidAt is not null
            and (:ownerId is null or (payment.bookingGroup.id is not null and payment.revenueOwnerId = :ownerId)
                 or exists (select detail.id from BookingDetail detail
                 where detail.booking = payment.booking and detail.court.venue.owner.id = :ownerId)
                 and not exists (select detail.id from BookingDetail detail
                 where detail.booking = payment.booking and detail.court.venue.owner.id <> :ownerId))
            group by year(payment.paidAt), month(payment.paidAt)
            order by year(payment.paidAt) desc, month(payment.paidAt) desc
            """)
    List<MonthlyRevenueResponse> monthlyRevenueForDashboard(
            @Param("ownerId") Long ownerId, Pageable pageable);
}
