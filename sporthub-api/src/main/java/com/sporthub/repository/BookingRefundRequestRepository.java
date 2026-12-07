package com.sporthub.repository;

import com.sporthub.entity.BookingRefundRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

public interface BookingRefundRequestRepository extends JpaRepository<BookingRefundRequest, Long> {
    @Query("select r.status from BookingRefundRequest r where r.bookingId = :bookingId")
    Optional<BookingRefundRequest.Status> findStatus(@Param("bookingId") Long bookingId);

    @Query("""
            select count(r) > 0 from BookingRefundRequest r, BookingDetail previous, BookingDetail current
            where previous.booking.id = r.bookingId and current.booking.id = :bookingId
              and previous.booking.user.id = :userId and r.usedFreeWindow = true
              and previous.court.id = current.court.id and previous.bookingDate = current.bookingDate
              and previous.timeSlot.startTime < current.timeSlot.endTime
              and previous.timeSlot.endTime > current.timeSlot.startTime
            """)
    boolean usedFreeWindowForOverlap(@Param("bookingId") Long bookingId, @Param("userId") Long userId);
}
