package com.sporthubrank.persistence;

import java.util.List;
import java.util.Optional;
import org.springframework.data.repository.Repository;

/** Opt-in only. No delete/update API; future writers persist new entities in the shared JPA unit.
 * save is for new ID-null instances, never an upsert/repair receipt path.
 */
public interface RankSeasonLifecycleAuditJpaRepository extends Repository<RankSeasonLifecycleAuditEntity, Long> {
    RankSeasonLifecycleAuditEntity save(RankSeasonLifecycleAuditEntity entity);
    Optional<RankSeasonLifecycleAuditEntity> findBySeasonIdAndNewStatus(long seasonId, String newStatus);
    List<RankSeasonLifecycleAuditEntity> findBySeasonIdOrderByIdAsc(long seasonId);
}
