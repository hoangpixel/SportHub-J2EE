package com.sporthub.repository;

import com.sporthub.entity.PasswordResetChallenge;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Every write/read-for-decision is made under its parent User WRITE lock. */
public interface PasswordResetChallengeRepository extends JpaRepository<PasswordResetChallenge,Long> {
    Optional<PasswordResetChallenge> findByUser_Id(Long userId);
}
