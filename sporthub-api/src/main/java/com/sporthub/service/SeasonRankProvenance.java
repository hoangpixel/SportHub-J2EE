package com.sporthub.service;

import com.sporthub.entity.RankSeason;
import com.sporthub.entity.UserSportRank;
import java.util.List;

/** Season integration boundary; ProductionSeasonRankProvenance replays immutable receipts/history.
 * Called under Sport/Season/User/Rank locks in the caller's transaction. Must prove these
 * ranks/counters belong to this season (or its archived carry-in on activation), reject
 * legacy/ambiguous participation, and never write data or acquire Match/Court/Booking locks.
 * Every result/enrolment writer must use the same Sport mutex before any user/rank lock.
 * An implementation is not permission to activate/backfill legacy data.
 */
public interface SeasonRankProvenance {
    enum Operation { ACTIVATE, FINALIZE }
    void verify(RankSeason season, List<UserSportRank> lockedRanks, Operation operation);
}
