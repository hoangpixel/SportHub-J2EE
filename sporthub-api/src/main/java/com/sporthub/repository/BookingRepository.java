package com.sporthub.repository;

import com.sporthub.entity.Booking;
import com.sporthub.enums.BookingStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface BookingRepository extends JpaRepository<Booking, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.id = :id")
    Optional<Booking> lockById(@Param("id") Long id);

    java.util.List<Booking> findByBookingGroupIdOrderByBookingDateAsc(Long groupId);

    boolean existsByBookingGroupIdAndStatus(Long groupId, BookingStatus status);

    boolean existsByBookingGroupIdAndStatusNot(Long groupId, BookingStatus status);

    Page<Booking> findByUserId(Long userId, Pageable pageable);

    Page<Booking> findByUserIdAndBookingGroupIsNull(Long userId, Pageable pageable);

    @Query(
            "select b from Booking b where exists (select d.id from BookingDetail d "
                    + "where d.booking = b and d.court.venue.owner.id = :ownerId) "
                    + "and not exists (select d.id from BookingDetail d where d.booking = b "
                    + "and d.court.venue.owner.id <> :ownerId)")
    Page<Booking> findByOwnerId(@Param("ownerId") Long ownerId, Pageable pageable);

    @Query(
            """
            select count(booking) from Booking booking
            where (:status is null or booking.status = :status)
            and (:ownerId is null or exists (select detail.id from BookingDetail detail
                 where detail.booking = booking and detail.court.venue.owner.id = :ownerId)
                 and not exists (select detail.id from BookingDetail detail
                 where detail.booking = booking and detail.court.venue.owner.id <> :ownerId))
            """)
    long countForDashboard(@Param("ownerId") Long ownerId, @Param("status") BookingStatus status);

    Optional<Booking> findByBookingCode(String bookingCode);

    @Query(
            "select b from Booking b where exists (select d.id from BookingDetail d where d.booking=b and d.court.venue.id in :venueIds) and not exists (select d.id from BookingDetail d where d.booking=b and d.court.venue.id not in :venueIds)")
    Page<Booking> findByAssignedVenues(
            @Param("venueIds") java.util.List<Long> venueIds, Pageable pageable);
}
