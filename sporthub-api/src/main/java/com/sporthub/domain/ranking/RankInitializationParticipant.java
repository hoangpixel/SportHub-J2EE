package com.sporthub.domain.ranking;

import com.sporthub.domain.ranking.RankCreationPolicy.Rank;
import java.util.List;
import java.util.Optional;

/** Account-owned transaction port. No transaction opening, clearing, retry or fake Season history.
 * The participant owns authoritative ACTIVE Sport locks and validates its transaction lifetime.
 * A future approved Season-aware participant must complete enrollment before returning an insert.
 */
public interface RankInitializationParticipant {
    void requireAccountTransaction();
    List<Long> lockedActiveSportIds();
    Optional<Rank> findRank(long userId, long sportId);
    Rank insertInitialRank(Rank initial);
}
