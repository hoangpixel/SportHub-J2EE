package com.sporthub.domain.ranking;

/** J7 adapter must check current ACTIVE account and canonical persisted ADMIN role OR exact persisted grants inside the locked
 * transaction, including retries. No client role claims, permission seeding or JWT-only proof.
 * actorId comes from current principal, never a request-body identity. No scheduler adapter in J7B.
 */
@FunctionalInterface
public interface SeasonAuthorizationPort {
    enum Grant { MANAGE_RANK_SEASONS, FINALIZE_RANK_SEASONS }
    boolean hasCurrentGrant(SeasonLifecycleStore.Context context, long actorId, Grant grant);
}
