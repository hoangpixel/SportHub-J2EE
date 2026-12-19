package com.sporthub.repository;

import com.sporthub.entity.PasswordResetChallenge;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PasswordResetChallengeRepository
        extends JpaRepository<PasswordResetChallenge, Long> {
    Optional<PasswordResetChallenge> findByUser_Id(Long userId);
}
