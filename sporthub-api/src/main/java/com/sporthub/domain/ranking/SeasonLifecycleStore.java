package com.sporthub.domain.ranking;

import static com.sporthub.domain.ranking.RankCreationPolicy.*;
import static com.sporthub.domain.ranking.SeasonLifecyclePolicy.*;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

public interface SeasonLifecycleStore {
    <T> T inspectLocked(long sportId, Long seasonId, Function<Context, T> inspection);

    record Context(
            long sportId,
            boolean sportActive,
            boolean authoritative,
            List<State> history,
            List<Rank> ranks,
            List<Enrollment> enrollments,
            Set<SeasonStatus> auditedTargets) {
        public Context {
            history = List.copyOf(history);
            ranks = List.copyOf(ranks);
            enrollments = List.copyOf(enrollments);
            auditedTargets = Set.copyOf(auditedTargets);
        }
    }
}
