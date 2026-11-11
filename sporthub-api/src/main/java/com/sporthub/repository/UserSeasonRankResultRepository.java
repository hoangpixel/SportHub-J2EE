package com.sporthub.repository;

import com.sporthub.entity.UserSeasonRankResult;
import java.util.Optional;
import org.springframework.data.domain.*;
import org.springframework.data.repository.Repository;

/** Read-only public surface: future archive writer must persist once in the close transaction. */
public interface UserSeasonRankResultRepository extends Repository<UserSeasonRankResult, Long> {
    Optional<UserSeasonRankResult> findBySeason_IdAndUser_Id(Long seasonId, Long userId);
    Page<UserSeasonRankResult> findBySeason_IdOrderByFinalPositionAscUser_IdAsc(Long seasonId, Pageable pageable);
    Page<UserSeasonRankResult> findByUser_IdOrderByArchivedAtDescIdDesc(Long userId, Pageable pageable);
    long countBySeason_Id(Long seasonId);
    java.util.List<UserSeasonRankResult> findBySeason_IdOrderByUser_IdAsc(Long seasonId);
    boolean existsByUser_IdAndSeason_Sport_Id(Long userId,Long sportId);
}
