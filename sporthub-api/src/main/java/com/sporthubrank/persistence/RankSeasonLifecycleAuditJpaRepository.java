package com.sporthubrank.persistence;

import java.util.List;
import java.util.Optional;
import org.springframework.data.repository.Repository;

public interface RankSeasonLifecycleAuditJpaRepository
        extends Repository<RankSeasonLifecycleAuditEntity, Long> {
    RankSeasonLifecycleAuditEntity save(RankSeasonLifecycleAuditEntity entity);

    Optional<RankSeasonLifecycleAuditEntity> findBySeasonIdAndNewStatus(
            long seasonId, String newStatus);

    List<RankSeasonLifecycleAuditEntity> findBySeasonIdOrderByIdAsc(long seasonId);
}
