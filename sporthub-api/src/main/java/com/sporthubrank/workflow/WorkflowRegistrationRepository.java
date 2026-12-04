package com.sporthubrank.workflow;

import java.util.Optional;
import org.springframework.data.domain.*;
import org.springframework.data.repository.Repository;

public interface WorkflowRegistrationRepository
        extends Repository<WorkflowRegistrationEntity, Long> {
    Optional<WorkflowRegistrationEntity> findById(Long id);

    Page<WorkflowRegistrationEntity> findByTournamentIdOrderByIdAsc(
            Long tournamentId, Pageable page);

    Page<WorkflowRegistrationEntity> findByTournamentIdAndStatusOrderByIdAsc(
            Long tournamentId, String status, Pageable page);
}
