package com.sporthubrank.persistence;

import java.util.List;
import java.util.Optional;
import org.springframework.data.repository.Repository;

public interface RankSeasonVoidAuditJpaRepository
        extends Repository<RankSeasonVoidAuditEntity, Long> {
    RankSeasonVoidAuditEntity save(RankSeasonVoidAuditEntity entity);

    Optional<RankSeasonVoidAuditEntity> findBySeasonId(long seasonId);
}
