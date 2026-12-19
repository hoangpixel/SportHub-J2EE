package com.sporthub.repository;

import com.sporthub.entity.Match;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;

public interface BookingMatchOccupancyRepository extends Repository<Match, Long> {
    @Query(
            """
            select count(match) > 0 from Match match
            where match.court.id = :courtId
              and (match.status is null or match.status <> 'CANCELLED')
              and match.scheduledStartAt < :endAt and match.scheduledEndAt > :startAt
            """)
    boolean overlaps(
            @Param("courtId") Long courtId,
            @Param("startAt") LocalDateTime startAt,
            @Param("endAt") LocalDateTime endAt);
}
