package com.sporthub.repository;

import com.sporthub.entity.UserProfile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserProfileRepository extends JpaRepository<UserProfile, Long> {

    Optional<UserProfile> findByUser_Id(Long userId);

    @org.springframework.data.jpa.repository.Lock(
            jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query(
            "select p from UserProfile p where p.user.id = :userId")
    Optional<UserProfile> findLockedByUserId(
            @org.springframework.data.repository.query.Param("userId") Long userId);
}
