package com.sporthub.domain.ranking;

@FunctionalInterface
public interface SeasonAuthorizationPort {
    enum Grant {
        MANAGE_RANK_SEASONS,
        FINALIZE_RANK_SEASONS
    }

    boolean hasCurrentGrant(SeasonLifecycleStore.Context context, long actorId, Grant grant);
}
