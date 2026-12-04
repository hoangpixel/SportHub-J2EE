package com.sporthub.repository;

import com.sporthub.entity.VenueStaffAssignment;
import com.sporthub.entity.VenueStaffAssignmentId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface VenueStaffAssignmentRepository
        extends JpaRepository<VenueStaffAssignment, VenueStaffAssignmentId> {
    @Query(
            """
            select assignment from VenueStaffAssignment assignment
            join fetch assignment.user user
            left join fetch user.profile
            join fetch assignment.venue venue
            where venue.id = :venueId
            order by user.username
            """)
    List<VenueStaffAssignment> findForVenue(@Param("venueId") Long venueId);

    @Query(
            "select assignment.venue.id from VenueStaffAssignment assignment where assignment.user.id = :userId and assignment.active = true and assignment.user.status = com.sporthub.enums.UserStatus.ACTIVE")
    List<Long> findActiveVenueIdsByUserId(@Param("userId") Long userId);

    boolean existsByVenue_IdAndUser_IdAndActiveTrue(Long venueId, Long userId);
}
