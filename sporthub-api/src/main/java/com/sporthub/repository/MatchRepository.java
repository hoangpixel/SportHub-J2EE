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
    @Query("select m.tournament.id from Match m where m.id = :id")
    Optional<Long> findTournamentId(@Param("id") Long id);
    @Query("select m.tournament.sport.id from Match m where m.id = :id")
    Optional<Long> findSportId(@Param("id") Long id);
    Page<Match> findByTournament_Id(Long tournamentId, Pageable pageable);
}
