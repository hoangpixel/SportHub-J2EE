package com.sporthubrank.workflow;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
/** Same existing unit only; entity presence is never a trusted-roster attestation. */
public interface WorkflowOfficialEntryRepository extends JpaRepository<WorkflowOfficialEntryEntity,Long> {
    Optional<WorkflowOfficialEntryEntity> findByTournamentTeamId(Long tournamentTeamId);
}
