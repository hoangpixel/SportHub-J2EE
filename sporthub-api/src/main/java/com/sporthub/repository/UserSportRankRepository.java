package com.sporthub.repository;

import com.sporthub.entity.UserSportRank;
import java.util.Optional;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.*;

public interface UserSportRankRepository extends JpaRepository<UserSportRank, Long> {
    Optional<UserSportRank> findByUser_IdAndSport_Id(Long userId, Long sportId);

    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from UserSportRank r where r.user.id = :userId and r.sport.id = :sportId")
    Optional<UserSportRank> findLockedByUserAndSport(
        @org.springframework.data.repository.query.Param("userId") Long userId,
        @org.springframework.data.repository.query.Param("sportId") Long sportId);
    @EntityGraph(attributePaths = {"user", "user.profile", "sport"})
    Page<UserSportRank> findBySport_Id(Long sportId, Pageable pageable);

    long countBySport_Id(Long sportId);
    @Query("select r.user.id from UserSportRank r where r.sport.id=:sportId order by r.user.id")
    java.util.List<Long> findUserIdsBySport(@org.springframework.data.repository.query.Param("sportId") Long sportId);
}
