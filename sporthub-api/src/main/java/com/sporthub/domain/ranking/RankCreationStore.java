package com.sporthub.domain.ranking;

import static com.sporthub.domain.ranking.RankCreationPolicy.*;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;

public interface RankCreationStore {

    Optional<Rank> findRank(long userId, long sportId);

    <T> T inSportTransaction(long sportId, Function<LockedSport, T> work);

    interface LockedSport {

        List<Season> seasons();

        Optional<Rank> findRank(long userId);

        Optional<Enrollment> findEnrollment(long seasonId, long userId);

        Rank insertRank(Rank candidate);

        void insertEnrollment(Enrollment enrollment);
    }
}
