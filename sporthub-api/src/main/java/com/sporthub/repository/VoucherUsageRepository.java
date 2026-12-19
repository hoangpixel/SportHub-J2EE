package com.sporthub.repository;

import com.sporthub.entity.VoucherUsage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;

public interface VoucherUsageRepository extends JpaRepository<VoucherUsage, Long> {
    @EntityGraph(attributePaths = {"booking", "user"})
    Page<VoucherUsage> findByVoucherId(Long voucherId, Pageable pageable);

    @Query(
            """
            select count(usage) from VoucherUsage usage where usage.voucher.id = :voucherId
            and exists (select p.id from Payment p where p.booking = usage.booking
                and p.status in (com.sporthub.enums.PaymentStatus.COMPLETED,
                    com.sporthub.enums.PaymentStatus.PARTIALLY_REFUNDED, com.sporthub.enums.PaymentStatus.REFUNDED))
            """)
    long countConsumed(@Param("voucherId") Long voucherId);

    @Query(
            """
            select count(usage) from VoucherUsage usage where usage.voucher.id = :voucherId
            and usage.booking.status in (com.sporthub.enums.BookingStatus.CONFIRMED, com.sporthub.enums.BookingStatus.COMPLETED)
            and not exists (select p.id from Payment p where p.booking = usage.booking
                and p.status in (com.sporthub.enums.PaymentStatus.COMPLETED,
                    com.sporthub.enums.PaymentStatus.PARTIALLY_REFUNDED, com.sporthub.enums.PaymentStatus.REFUNDED))
            """)
    long countInconsistent(@Param("voucherId") Long voucherId);

    @Query(
            """
            select count(usage) from VoucherUsage usage join usage.booking booking
            where usage.voucher.id = :voucherId and (:userId is null or usage.user.id = :userId)
            and (exists (select payment.id from Payment payment where payment.booking = booking
                         and payment.status in (com.sporthub.enums.PaymentStatus.COMPLETED,
                             com.sporthub.enums.PaymentStatus.PARTIALLY_REFUNDED,
                             com.sporthub.enums.PaymentStatus.REFUNDED))
                 or booking.status in (com.sporthub.enums.BookingStatus.CONFIRMED,
                                   com.sporthub.enums.BookingStatus.COMPLETED)
                 or (booking.status = com.sporthub.enums.BookingStatus.PENDING
                     and booking.createdAt > :holdCutoff and booking.bookingDate >= :graceDate
                     and not exists (select detail.id from BookingDetail detail
                         where detail.booking = booking and
                         ((booking.bookingType = com.sporthub.enums.BookingType.PRIVATE and booking.bookingGroup is null
                           and (detail.bookingDate < :graceDate or
                               (detail.bookingDate = :graceDate and detail.timeSlot.startTime <= :graceTime)))
                          or ((booking.bookingType <> com.sporthub.enums.BookingType.PRIVATE or booking.bookingGroup is not null)
                              and (detail.bookingDate < :today or
                                  (detail.bookingDate = :today and detail.timeSlot.startTime <= :currentTime)))))))
            """)
    long countReserved(
            @Param("voucherId") Long voucherId,
            @Param("userId") Long userId,
            @Param("holdCutoff") LocalDateTime holdCutoff,
            @Param("today") LocalDate today,
            @Param("currentTime") LocalTime currentTime,
            @Param("graceDate") LocalDate graceDate,
            @Param("graceTime") LocalTime graceTime);

    @Query(
            """
            select usage.user.id from VoucherUsage usage join usage.booking booking
            where usage.voucher.id = :voucherId
            and (exists (select payment.id from Payment payment where payment.booking = booking
                         and payment.status in (com.sporthub.enums.PaymentStatus.COMPLETED,
                             com.sporthub.enums.PaymentStatus.PARTIALLY_REFUNDED,
                             com.sporthub.enums.PaymentStatus.REFUNDED))
                 or booking.status in (com.sporthub.enums.BookingStatus.CONFIRMED,
                                   com.sporthub.enums.BookingStatus.COMPLETED)
                 or (booking.status = com.sporthub.enums.BookingStatus.PENDING
                     and booking.createdAt > :holdCutoff and booking.bookingDate >= :graceDate
                     and not exists (select detail.id from BookingDetail detail
                         where detail.booking = booking and
                         ((booking.bookingType = com.sporthub.enums.BookingType.PRIVATE and booking.bookingGroup is null
                           and (detail.bookingDate < :graceDate or
                               (detail.bookingDate = :graceDate and detail.timeSlot.startTime <= :graceTime)))
                          or ((booking.bookingType <> com.sporthub.enums.BookingType.PRIVATE or booking.bookingGroup is not null)
                              and (detail.bookingDate < :today or
                                  (detail.bookingDate = :today and detail.timeSlot.startTime <= :currentTime)))))))
            group by usage.user.id having count(usage) > :limit
            """)
    java.util.List<Long> findUsersOverReservedLimit(
            @Param("voucherId") Long voucherId,
            @Param("holdCutoff") LocalDateTime holdCutoff,
            @Param("today") LocalDate today,
            @Param("currentTime") LocalTime currentTime,
            @Param("graceDate") LocalDate graceDate,
            @Param("graceTime") LocalTime graceTime,
            @Param("limit") long limit,
            Pageable pageable);
}
