package com.sporthub.repository;

import com.sporthub.entity.BookingGroup;
import com.sporthub.enums.BookingStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface BookingGroupRepository extends JpaRepository<BookingGroup, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from BookingGroup g where g.id = :id")
    Optional<BookingGroup> lockById(@Param("id") Long id);

    Optional<BookingGroup> findByUserIdAndRequestId(Long userId, String requestId);

    @Query(
            """
            select g from BookingGroup g where g.user.id = :userId
            and (:keyword = '' or cast(g.id as string) = :keyword
                or locate(:keyword, lower(g.court.name)) > 0
                or locate(:keyword, lower(g.court.venue.name)) > 0)
            """)
    Page<BookingGroup> searchMine(Long userId, String keyword, Pageable pageable);

    Page<BookingGroup> findByCourtIdAndCourtVenueOwnerId(
            Long courtId, Long ownerId, Pageable pageable);

    @Query(
            "select g.id from BookingGroup g where g.status = :status and g.expiresAt <= :now order by g.expiresAt, g.id")
    List<Long> findDueIds(BookingStatus status, LocalDateTime now, Pageable pageable);
}
