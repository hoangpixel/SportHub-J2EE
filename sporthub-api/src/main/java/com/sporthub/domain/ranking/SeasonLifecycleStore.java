package com.sporthub.domain.ranking;

import static com.sporthub.domain.ranking.RankCreationPolicy.*;
import static com.sporthub.domain.ranking.SeasonLifecyclePolicy.*;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/** Future J7C port, not a DB implementation or evidence of locking in J7B.
 * One shared Rank Creation persistence unit/manager, independent clean READ_COMMITTED transaction.
 * Lock Sport -> target Season -> User/Rank ascending userId; reread every authoritative input.
 * Missing schema/unknown commit outcomes propagate, never empty history or blind retries.
 * J7B callback only prepares decisions: no persisted proof, mutation or success receipt.
 * Future writer must flush all baselines BEFORE proof/version/audit, recheck authority/time,
 * and commit the entire operation before returning any successful write receipt.
 * No competing Season writer; result sequence must not auto-increment lifecycle version.
 */
public interface SeasonLifecycleStore {
    <T> T inspectLocked(long sportId, Long seasonId, Function<Context, T> inspection);

    /** Complete history/rank/enrollment/audit inventories, captured after locks, never cached hints.
     * authoritative=false means unknown/missing inventory, NOT an empty sport/season.
     * Enrollments and auditedTargets are scoped to seasonId; history and ranks to sportId.
     */
    record Context(long sportId, boolean sportActive, boolean authoritative, List<State> history,
                   List<Rank> ranks, List<Enrollment> enrollments, Set<SeasonStatus> auditedTargets) {
        public Context {
            history = List.copyOf(history); ranks = List.copyOf(ranks);
            enrollments = List.copyOf(enrollments); auditedTargets = Set.copyOf(auditedTargets);
        }
    }
}
