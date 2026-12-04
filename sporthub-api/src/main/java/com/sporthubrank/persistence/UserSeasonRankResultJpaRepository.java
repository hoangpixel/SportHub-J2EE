package com.sporthubrank.persistence;

import java.util.List;
import java.util.Optional;
import org.springframework.data.repository.Repository;

public interface UserSeasonRankResultJpaRepository
        extends Repository<UserSeasonRankResultEntity, Long> {
    UserSeasonRankResultEntity save(UserSeasonRankResultEntity entity);

    List<UserSeasonRankResultEntity> findBySeasonIdOrderByFinalPositionAsc(long seasonId);
}
