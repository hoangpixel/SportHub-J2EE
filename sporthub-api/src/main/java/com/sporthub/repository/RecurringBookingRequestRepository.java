package com.sporthub.repository;

import com.sporthub.entity.RecurringBookingRequest;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface RecurringBookingRequestRepository
        extends JpaRepository<RecurringBookingRequest, Long> {
    @Query(
            """
            select r from RecurringBookingRequest r where r.user.id = :userId and r.bookingGroup is null
            and (:keyword = '' or cast(r.id as string) = :keyword
                or locate(:keyword, lower(r.court.name)) > 0
                or locate(:keyword, lower(r.court.venue.name)) > 0)
            """)
    Page<RecurringBookingRequest> searchMine(Long userId, String keyword, Pageable pageable);

    Page<RecurringBookingRequest> findByCourtVenueOwnerId(Long ownerId, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select request from RecurringBookingRequest request where request.id = :id")
    Optional<RecurringBookingRequest> lockById(Long id);
}
