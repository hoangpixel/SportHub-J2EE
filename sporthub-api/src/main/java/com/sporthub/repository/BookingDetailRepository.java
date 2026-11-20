package com.sporthub.repository;

import com.sporthub.entity.BookingDetail;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDate;
import java.util.List;

public interface BookingDetailRepository extends JpaRepository<BookingDetail, Long> {
    List<BookingDetail> findByBookingId(Long bookingId);

    @Query("select d.timeSlot.id from BookingDetail d where d.court.id = :courtId and d.bookingDate = :date and upper(d.booking.status) not in ('CANCELLED', 'CANCELED', 'EXPIRED', 'REJECTED')")
    List<Long> findOccupiedSlotIds(@Param("courtId") Long courtId, @Param("date") LocalDate date);
}
