package com.sporthubrank.persistence;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserSeasonEnrollmentJpaRepository
        extends JpaRepository<UserSeasonEnrollmentEntity, Long> {
    java.util.List<UserSeasonEnrollmentEntity> findBySeasonIdOrderByUserIdAsc(long seasonId);

    Optional<UserSeasonEnrollmentEntity> findBySeasonIdAndUserId(long seasonId, long userId);
}
