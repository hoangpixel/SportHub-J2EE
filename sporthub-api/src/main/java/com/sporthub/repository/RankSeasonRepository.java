package com.sporthub.repository;

import com.sporthub.entity.RankSeason;
import com.sporthub.entity.Sport;
import com.sporthub.enums.RankSeasonStatus;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface RankSeasonRepository extends JpaRepository<RankSeason, Long> {
    List<RankSeason> findBySport_IdOrderBySeasonNumberDesc(Long sportId);
    Optional<RankSeason> findBySport_IdAndSeasonNumber(Long sportId, int seasonNumber);
    List<RankSeason> findBySport_IdAndStatusIn(Long sportId, Collection<RankSeasonStatus> statuses);

    @Query("select s.sport.id from RankSeason s where s.id=:id")
    Optional<Long> findSportId(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from RankSeason s where s.sport.id=:sportId and s.status<>com.sporthub.enums.RankSeasonStatus.UPCOMING order by s.id")
    List<RankSeason> findManagedForUpdate(@Param("sportId") Long sportId);

    // Phase 3 writers MUST lock Sport, then current-read seasons, before schedule validation/write.
    // This repository is not an activation service. It never resets legacy ranks.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Sport s where s.id=:sportId")
    Optional<Sport> lockSport(@Param("sportId") Long sportId);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from RankSeason s where s.id=:id")
    Optional<RankSeason> findLockedById(@Param("id") Long id);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from RankSeason s where s.sport.id=:sportId and s.startAt < :endAt and s.endAt > :startAt and (:excludeId is null or s.id<>:excludeId) order by s.id")
    List<RankSeason> findOverlappingForUpdate(@Param("sportId") Long sportId,
        @Param("startAt") LocalDateTime startAt, @Param("endAt") LocalDateTime endAt, @Param("excludeId") Long excludeId);
}
