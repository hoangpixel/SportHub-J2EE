package com.sporthub.repository;

import com.sporthub.entity.Court;
import com.sporthub.dto.response.CourtSummaryDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.List;
import java.time.LocalDateTime;
import org.springframework.data.repository.query.Param;

public interface CourtRepository extends JpaRepository<Court, Long> {

    boolean existsByVenueIdAndNameIgnoreCase(Long venueId, String name);

    @Query(
            """
        select c from Court c join fetch c.venue join fetch c.sport
        where (:global = true or c.venue.id in :venues)
        and (:keyword = '' or lower(c.name) like lower(concat('%',:keyword,'%')))
        and (:sport is null or c.sport.id = :sport)
        and (:venue is null or c.venue.id = :venue)
        and (:status is null or c.status = :status)
        """)
    Page<Court> searchBatchScoped(
            @Param("global") boolean global,
            @Param("venues") List<Long> venues,
            @Param("keyword") String keyword,
            @Param("sport") Long sport,
            @Param("venue") Long venue,
            @Param("status") String status,
            Pageable pageable);

    @Query(
            value =
                    """
            SELECT new com.sporthub.dto.response.CourtSummaryDto(c.id, c.name, c.venue.id, c.sport.id)
            FROM Court c
            WHERE (:keyword IS NULL OR :keyword = ''
                   OR LOWER(c.name) LIKE LOWER(CONCAT('%%', :keyword, '%%'))
                   OR LOWER(c.description) LIKE LOWER(CONCAT('%%', :keyword, '%%')))
            AND (:sportId IS NULL OR c.sport.id = :sportId)
            AND (:venueId IS NULL OR c.venue.id = :venueId)
            AND (:status IS NULL OR c.status = :status)
            """,
            countQuery =
                    """
            SELECT COUNT(c) FROM Court c
            WHERE (:keyword IS NULL OR :keyword = ''
                   OR LOWER(c.name) LIKE LOWER(CONCAT('%%', :keyword, '%%'))
                   OR LOWER(c.description) LIKE LOWER(CONCAT('%%', :keyword, '%%')))
            AND (:sportId IS NULL OR c.sport.id = :sportId)
            AND (:venueId IS NULL OR c.venue.id = :venueId)
            AND (:status IS NULL OR c.status = :status)
            """)
    Page<CourtSummaryDto> searchSummaries(
            @Param("keyword") String keyword,
            @Param("sportId") Long sportId,
            @Param("venueId") Long venueId,
            @Param("status") String status,
            Pageable pageable);

    @Query(
            """
            SELECT new com.sporthub.dto.response.CourtSummaryDto(c.id, c.name, c.venue.id, c.sport.id)
            FROM Court c WHERE c.id = :id
            """)
    Optional<CourtSummaryDto> findSummaryById(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Court c WHERE c.id = :id")
    Optional<Court> findForUpdate(@Param("id") Long id);

    @Query(
            """
            select court from Court court join fetch court.venue join fetch court.sport
            where court.venue.id in :venueIds
              and (:venueId is null or court.venue.id = :venueId)
              and (:sportId is null or court.sport.id = :sportId)
              and (:keyword = '' or lower(court.name) like lower(concat('%', :keyword, '%')))
              and (:status is null or court.status = :status)
            order by court.name
            """)
    List<Court> findOperationsCourts(
            @Param("venueIds") List<Long> venueIds,
            @Param("venueId") Long venueId,
            @Param("sportId") Long sportId,
            @Param("keyword") String keyword,
            @Param("status") String status);

    @Query(
            """
            select court from Court court join fetch court.venue join fetch court.sport
            where (:venueId is null or court.venue.id = :venueId)
              and (:sportId is null or court.sport.id = :sportId)
              and (:keyword = '' or lower(court.name) like lower(concat('%', :keyword, '%')))
              and (:status is null or court.status = :status)
            order by court.name
            """)
    List<Court> findAllOperationsCourts(
            @Param("venueId") Long venueId,
            @Param("sportId") Long sportId,
            @Param("keyword") String keyword,
            @Param("status") String status);

    @Query(
            "select court from Court court join fetch court.venue join fetch court.sport where court.id = :id")
    Optional<Court> findOperationsCourtById(@Param("id") Long id);

    @Modifying
    @Query(
            """
            update Court court set court.status = :status, court.updatedAt = :updatedAt
            where court.id = :id and court.status <> 'INACTIVE'
              and exists (select venue.id from Venue venue
                          where venue = court.venue and venue.status = 'ACTIVE')
            """)
    int updateOperationsStatus(
            @Param("id") Long id,
            @Param("status") String status,
            @Param("updatedAt") LocalDateTime updatedAt);

    @Query(
            """
            SELECT c FROM Court c
            JOIN FETCH c.venue
            JOIN FETCH c.sport
            WHERE (:keyword IS NULL OR :keyword = ''
                   OR LOWER(c.name) LIKE LOWER(CONCAT('%%', :keyword, '%%'))
                   OR LOWER(c.description) LIKE LOWER(CONCAT('%%', :keyword, '%%')))
            AND (:sportId IS NULL OR c.sport.id = :sportId)
            AND (:venueId IS NULL OR c.venue.id = :venueId)
            AND (:status IS NULL OR c.status = :status)
            AND (:activeOnly = false OR c.sport.status = com.sporthub.enums.SportStatus.ACTIVE)
            """)
    Page<Court> searchBySportAvailability(
            @Param("keyword") String keyword,
            @Param("sportId") Long sportId,
            @Param("venueId") Long venueId,
            @Param("status") String status,
            @Param("activeOnly") boolean activeOnly,
            Pageable pageable);

    default Page<Court> search(String keyword, Long sportId, Long venueId, String status, Pageable pageable) {
        return searchBySportAvailability(keyword, sportId, venueId, status, false, pageable);
    }

    @Query(
            """
            SELECT c FROM Court c
            JOIN FETCH c.venue
            JOIN FETCH c.sport
            WHERE c.venue.owner.id = :ownerId
            AND (:keyword IS NULL OR :keyword = ''
                 OR LOWER(c.name) LIKE LOWER(CONCAT('%%', :keyword, '%%'))
                 OR LOWER(c.description) LIKE LOWER(CONCAT('%%', :keyword, '%%')))
            AND (:sportId IS NULL OR c.sport.id = :sportId)
            AND (:venueId IS NULL OR c.venue.id = :venueId)
            AND (:status IS NULL OR c.status = :status)
            """)
    Page<Court> searchByOwner(
            @Param("ownerId") Long ownerId,
            @Param("keyword") String keyword,
            @Param("sportId") Long sportId,
            @Param("venueId") Long venueId,
            @Param("status") String status,
            Pageable pageable);
}
