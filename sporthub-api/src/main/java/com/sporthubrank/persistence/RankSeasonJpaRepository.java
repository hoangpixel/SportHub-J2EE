package com.sporthubrank.persistence;

import com.sporthub.domain.ranking.RankCreationPolicy.SeasonStatus;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Opt-in repository, not discovered by the application's existing base package. */
public interface RankSeasonJpaRepository extends JpaRepository<RankSeasonEntity, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from RankSeasonEntity s where s.sportId = :sportId and s.status in :states order by s.id")
    List<RankSeasonEntity> lockLive(@Param("sportId") long sportId, @Param("states") Collection<SeasonStatus> states);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from RankSeasonEntity s where s.sportId = :sportId and (s.id = :seasonId or s.status in :states) order by s.id")
    List<RankSeasonEntity> lockRequestedAndLive(@Param("sportId") long sportId, @Param("seasonId") long seasonId,
                                             @Param("states") Collection<SeasonStatus> states);
    List<RankSeasonEntity> findBySportIdOrderByIdAsc(long sportId);
    /** Preliminary routing only; the writer revalidates Season/Sport under its owning locks. */
    @Query("select s.sportId from RankSeasonEntity s where s.id = :seasonId")
    java.util.Optional<Long> findSportIdBySeasonId(@Param("seasonId") long seasonId);
}
