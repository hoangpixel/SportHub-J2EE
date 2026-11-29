package com.sporthub.repository;

import com.sporthub.entity.TournamentTeam;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface TournamentTeamRepository extends JpaRepository<TournamentTeam, Long> {
    boolean existsByTournament_IdAndTeam_Id(Long tournamentId, Long teamId);
    long countByTournament_IdAndRegistrationStatus(Long tournamentId, String status);
    List<TournamentTeam> findByTournament_IdOrderByIdAsc(Long tournamentId);
    List<TournamentTeam> findByTournament_IdAndRegistrationStatusOrderByIdAsc(Long tournamentId, String status);

    @Query("select registration from TournamentTeam registration where registration.submittedBy.id = :userId order by registration.id desc")
    List<TournamentTeam> findSubmittedBy(@Param("userId") Long userId);
}
