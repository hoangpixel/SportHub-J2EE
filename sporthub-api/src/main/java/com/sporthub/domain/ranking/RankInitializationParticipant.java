package com.sporthub.domain.ranking;

import com.sporthub.domain.ranking.RankCreationPolicy.Rank;
import java.util.List;
import java.util.Optional;

public interface RankInitializationParticipant {
    void requireAccountTransaction();

    List<Long> lockedActiveSportIds();

    Optional<Rank> findRank(long userId, long sportId);

    Rank insertInitialRank(Rank initial);
}
