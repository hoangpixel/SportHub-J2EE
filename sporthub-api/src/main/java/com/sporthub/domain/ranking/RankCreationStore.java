package com.sporthub.domain.ranking;

import static com.sporthub.domain.ranking.RankCreationPolicy.*;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/** Persistence port only: no implementation/bean until schema and J7 writer coordination are approved. */
public interface RankCreationStore {
    /** Read-only controller-equivalent precheck outside the write transaction. */
    Optional<Rank> findRank(long userId, long sportId);

    /**
     * Own a clean READ_COMMITTED unit of work; reject an ambient/dirty transaction.
     * Lock existing Sport FOR UPDATE, then ACTIVE/CLOSING Season rows, before callback.
     * All J7 writers must share Sport -> Season -> Rank order (any parent User locks follow Season).
     * Hold locks through commit. Rank + Enrollment inserts commit together, or roll back on any error.
     * Return the callback result only after a successful commit; never convert commit failure to success.
     * Do not silently retry unknown commit outcomes or treat missing schema as no Season rows.
     */
    <T> T inSportTransaction(long sportId, Function<LockedSport, T> work);

    interface LockedSport {
        /** All authoritative Season rows for the locked Sport, including terminal/UPCOMING history. */
        List<Season> seasons();
        /** Fresh locking read after the Sport/Season locks; do not reuse precheck persistence state. */
        Optional<Rank> findRank(long userId);
        Optional<Enrollment> findEnrollment(long seasonId, long userId);
        /** Insert only, never upsert/reset; unique(user,sport). Return the real generated Rank ID. */
        Rank insertRank(Rank candidate);
        /** Same transaction, unique(season,user), composite identity FKs, immutable baseline. */
        void insertEnrollment(Enrollment enrollment);
    }
}
