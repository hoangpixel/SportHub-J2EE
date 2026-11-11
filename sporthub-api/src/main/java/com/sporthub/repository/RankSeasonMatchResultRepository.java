package com.sporthub.repository;

import com.sporthub.entity.RankSeasonMatchResult;
import java.util.*;
import org.springframework.data.repository.Repository;

/** Read-only surface. MatchLifecycle inserts receipts; no public update/upsert/delete contract. */
public interface RankSeasonMatchResultRepository extends Repository<RankSeasonMatchResult,Long> {
    List<RankSeasonMatchResult> findBySeason_IdOrderByIdAsc(Long seasonId);
    boolean existsByMatch_Id(Long matchId);
    long countBySeason_Id(Long seasonId);
}
