package com.sporthubrank.persistence;

import java.util.List;
import java.util.Optional;
import org.springframework.data.repository.Repository;

public interface RankSeasonFinalizationAuditJpaRepository
        extends Repository<RankSeasonFinalizationAuditEntity, Long> {
    RankSeasonFinalizationAuditEntity save(RankSeasonFinalizationAuditEntity entity);

    Optional<RankSeasonFinalizationAuditEntity> findBySeasonId(long seasonId);
}
