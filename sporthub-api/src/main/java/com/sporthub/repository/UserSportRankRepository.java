package com.sporthub.repository;

import com.sporthub.entity.UserSportRank;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.*;

public interface UserSportRankRepository extends JpaRepository<UserSportRank, Long> {
    @EntityGraph(attributePaths = {"user", "user.profile", "sport"})
    Optional<UserSportRank> findByUser_IdAndSport_Id(Long userId, Long sportId);

    @EntityGraph(attributePaths = {"user", "user.profile", "sport"})
    List<UserSportRank> findByUser_IdOrderBySport_IdAsc(Long userId);

    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from UserSportRank r where r.user.id = :userId and r.sport.id = :sportId")
    Optional<UserSportRank> findLockedByUserAndSport(
            @org.springframework.data.repository.query.Param("userId") Long userId,
            @org.springframework.data.repository.query.Param("sportId") Long sportId);

    @EntityGraph(attributePaths = {"user", "user.profile", "sport"})
    Page<UserSportRank> findBySport_Id(Long sportId, Pageable pageable);
}
