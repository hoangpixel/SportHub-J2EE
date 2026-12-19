package com.sporthub.repository;

import com.sporthub.entity.Venue;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface VenueRepository extends JpaRepository<Venue, Long> {

    boolean existsByOwnerIdAndNameIgnoreCaseAndAddressIgnoreCase(
            Long ownerId, String name, String address);

    Page<Venue> findByOwnerId(Long ownerId, Pageable pageable);

    @Query(
            """
        SELECT v FROM Venue v JOIN FETCH v.owner
        WHERE v.owner.id = :ownerId
        AND (:keyword IS NULL OR :keyword = '' OR LOWER(v.name) LIKE LOWER(CONCAT('%', :keyword, '%'))
             OR LOWER(v.address) LIKE LOWER(CONCAT('%', :keyword, '%')))
        AND (:status IS NULL OR v.status = :status)
        AND (:sportId IS NULL OR EXISTS (SELECT c.id FROM Court c
             WHERE c.venue = v AND c.sport.id = :sportId AND c.status = 'AVAILABLE'))
        """)
    Page<Venue> searchOwned(
            @Param("ownerId") Long ownerId,
            @Param("keyword") String keyword,
            @Param("status") String status,
            @Param("sportId") Long sportId,
            Pageable pageable);

    @Query(
            """
        SELECT v FROM Venue v JOIN FETCH v.owner
        WHERE v.id IN :venueIds
        AND (:keyword = '' OR LOWER(v.name) LIKE LOWER(CONCAT('%', :keyword, '%'))
             OR LOWER(v.address) LIKE LOWER(CONCAT('%', :keyword, '%')))
        AND (:status IS NULL OR v.status = :status)
        AND (:sportId IS NULL OR EXISTS (SELECT c.id FROM Court c
             WHERE c.venue = v AND c.sport.id = :sportId AND c.status = 'AVAILABLE'))
        """)
    Page<Venue> searchAssigned(
            @Param("venueIds") List<Long> venueIds,
            @Param("keyword") String keyword,
            @Param("status") String status,
            @Param("sportId") Long sportId,
            Pageable pageable);

    List<Venue> findByOwner_Id(Long ownerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select venue from Venue venue where venue.id = :id")
    Optional<Venue> findForStaffUpdate(@Param("id") Long id);

    boolean existsByIdAndOwnerId(Long id, Long ownerId);

    @Query("SELECT COUNT(c) FROM Court c WHERE c.venue.id = :venueId")
    long countCourts(@Param("venueId") Long venueId);

    interface CourtCount {
        Long getVenueId();

        Long getTotalCourts();
    }

    @Query(
            """
        SELECT c.venue.id AS venueId, COUNT(c) AS totalCourts
        FROM Court c WHERE c.venue.id IN :venueIds GROUP BY c.venue.id
        """)
    List<CourtCount> countCourtsByVenueIds(@Param("venueIds") List<Long> venueIds);

    @Query("SELECT COUNT(t) FROM Tournament t WHERE t.venue.id = :venueId")
    long countTournaments(@Param("venueId") Long venueId);

    @Query(
            """
            SELECT v FROM Venue v
            JOIN FETCH v.owner
            WHERE (:keyword IS NULL OR :keyword = ''
                   OR LOWER(v.name) LIKE LOWER(CONCAT('%%', :keyword, '%%'))
                   OR LOWER(v.address) LIKE LOWER(CONCAT('%%', :keyword, '%%')))
            AND (:city IS NULL OR :city = '' OR LOWER(v.city) = LOWER(:city))
            AND (:district IS NULL OR :district = '' OR LOWER(v.district) = LOWER(:district))
            AND (:ward IS NULL OR :ward = '' OR LOWER(v.ward) = LOWER(:ward))
            AND (:sportId IS NULL OR EXISTS (SELECT c.id FROM Court c
                WHERE c.venue = v AND c.sport.id = :sportId AND c.status = 'AVAILABLE'))
            AND (:status IS NULL OR v.status = :status)
            """)
    Page<Venue> search(
            @Param("keyword") String keyword,
            @Param("city") String city,
            @Param("district") String district,
            @Param("ward") String ward,
            @Param("sportId") Long sportId,
            @Param("status") String status,
            Pageable pageable);
}
