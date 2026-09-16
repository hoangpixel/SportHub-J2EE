package com.sporthub.repository;

import com.sporthub.entity.Court;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CourtRepository
        extends JpaRepository<Court, Long> {

    @Query("""
            SELECT c FROM Court c
            WHERE (:keyword IS NULL OR :keyword = ''
                   OR LOWER(c.name) LIKE LOWER(CONCAT('%%', :keyword, '%%')))
            AND (:sportId IS NULL OR c.sport.id = :sportId)
            AND (:venueId IS NULL OR c.venue.id = :venueId)
            """)
    Page<Court> search(
            @Param("keyword") String keyword,
            @Param("sportId") Long sportId,
            @Param("venueId") Long venueId,
            Pageable pageable);

    @Query("""
            SELECT c FROM Court c
            WHERE c.venue.owner.id = :ownerId
            AND (:keyword IS NULL OR :keyword = ''
                 OR LOWER(c.name) LIKE LOWER(CONCAT('%%', :keyword, '%%')))
            AND (:sportId IS NULL OR c.sport.id = :sportId)
            AND (:venueId IS NULL OR c.venue.id = :venueId)
            """)
    Page<Court> searchByOwner(
            @Param("ownerId") Long ownerId,
            @Param("keyword") String keyword,
            @Param("sportId") Long sportId,
            @Param("venueId") Long venueId,
            Pageable pageable);
}
