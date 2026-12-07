package com.sporthub.repository;

import com.sporthub.entity.BookingDetail;
import com.sporthub.dto.response.TopCourtResponse;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import com.sporthub.entity.TimeSlot;
import java.util.List;

public interface BookingDetailRepository extends JpaRepository<BookingDetail, Long> {
    @Query(
            """
            select new com.sporthub.dto.response.TopCourtResponse(
                detail.court.id, detail.court.name, detail.court.venue.id,
                detail.court.venue.name, count(distinct detail.booking.id))
            from BookingDetail detail
            where detail.booking.status = com.sporthub.enums.BookingStatus.COMPLETED
                and (:ownerId is null or detail.court.venue.owner.id = :ownerId)
            group by detail.court.id, detail.court.name, detail.court.venue.id, detail.court.venue.name
            order by count(distinct detail.booking.id) desc, detail.court.id asc
            """)
    List<TopCourtResponse> topCompletedCourts(@Param("ownerId") Long ownerId, Pageable pageable);

    @Query(
            """
            select count(d) > 0 from BookingDetail d left join d.booking.bookingGroup g
            where d.court.id = :courtId and d.bookingDate = :date
            and d.timeSlot.startTime < :end and d.timeSlot.endTime > :start
            and (d.booking.status in (com.sporthub.enums.BookingStatus.CONFIRMED,
                 com.sporthub.enums.BookingStatus.COMPLETED)
                 or (d.booking.status = com.sporthub.enums.BookingStatus.PENDING
                     and (g.expiresAt > :now or (g.id is null and d.booking.createdAt > :holdCutoff
                     and not exists (select started.id from BookingDetail started
                         where started.booking = d.booking
                         and ((d.booking.bookingType = com.sporthub.enums.BookingType.PRIVATE
                               and (started.bookingDate < :graceDate
                                   or (started.bookingDate = :graceDate and started.timeSlot.startTime <= :graceTime)))
                              or (d.booking.bookingType <> com.sporthub.enums.BookingType.PRIVATE
                                  and (started.bookingDate < :today
                                      or (started.bookingDate = :today and started.timeSlot.startTime <= :currentTime)))))))))
            """)
    boolean overlaps(
            @Param("courtId") Long courtId,
            @Param("date") LocalDate date,
            @Param("start") LocalTime start,
            @Param("end") LocalTime end,
            @Param("holdCutoff") LocalDateTime holdCutoff,
            @Param("now") LocalDateTime now,
            @Param("today") LocalDate today,
            @Param("currentTime") LocalTime currentTime,
            @Param("graceDate") LocalDate graceDate,
            @Param("graceTime") LocalTime graceTime);

    List<BookingDetail> findByBookingId(Long bookingId);

    @Query(
            """
            select d.timeSlot from BookingDetail d left join d.booking.bookingGroup g
            where d.court.id = :courtId and d.bookingDate = :date
            and d.booking.status not in (com.sporthub.enums.BookingStatus.CANCELLED, com.sporthub.enums.BookingStatus.EXPIRED)
            and (g.id is null or d.booking.status <> com.sporthub.enums.BookingStatus.PENDING or g.expiresAt > :now)
            """)
    List<TimeSlot> findOccupiedSlots(
            @Param("courtId") Long courtId,
            @Param("date") LocalDate date,
            @Param("now") LocalDateTime now);
}
