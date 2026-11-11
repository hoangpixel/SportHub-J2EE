package com.sporthub.repository;

import com.sporthub.entity.Match;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface MatchRepository extends JpaRepository<Match, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Match m where m.id = :id")
    Optional<Match> findLockedById(@Param("id") Long id);
    Page<Match> findByTournament_Id(Long tournamentId, Pageable pageable);

    @Query("select m.tournament.sport.id from Match m where m.id=:id")
    Optional<Long> findSportId(@Param("id") Long id);

    @Query("select m.tournament.id from Match m where m.id=:id")
    Optional<Long> findTournamentId(@Param("id") Long id);
    java.util.List<Match> findByRankSeason_IdOrderByIdAsc(Long seasonId);

    // Scalar current statements under Sport + READ_COMMITTED; never materialize an entire history.
    @Query("select count(m) from Match m where m.tournament.sport.id=:sportId and m.tournament.ranked=true and m.rankSeason is null")
    long countUnboundRankedForSport(@Param("sportId") Long sportId);

    long countByRankSeason_Id(Long seasonId);

    @Query("select count(m) from Match m where m.rankSeason.id=:seasonId and (m.tournament.sport.id<>:sportId or m.tournament.ranked=false or m.status is null or (m.status<>'CANCELLED' and (m.status<>'COMPLETED' or m.ratingProcessedAt is null or m.resultEnteredAt is null)))")
    long countUnsafeForSeason(@Param("sportId") Long sportId, @Param("seasonId") Long seasonId);
}
