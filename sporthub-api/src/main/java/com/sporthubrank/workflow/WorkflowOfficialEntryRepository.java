package com.sporthubrank.workflow;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkflowOfficialEntryRepository
        extends JpaRepository<WorkflowOfficialEntryEntity, Long> {
    Optional<WorkflowOfficialEntryEntity> findByTournamentTeamId(Long tournamentTeamId);
}
