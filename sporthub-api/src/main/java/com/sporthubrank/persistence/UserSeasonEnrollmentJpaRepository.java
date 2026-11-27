package com.sporthubrank.persistence;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** No baseline update/bootstrap command. Repository wiring requires explicit schema opt-in. */
public interface UserSeasonEnrollmentJpaRepository extends JpaRepository<UserSeasonEnrollmentEntity, Long> {
    java.util.List<UserSeasonEnrollmentEntity> findBySeasonIdOrderByUserIdAsc(long seasonId);
    Optional<UserSeasonEnrollmentEntity> findBySeasonIdAndUserId(long seasonId, long userId);
}
