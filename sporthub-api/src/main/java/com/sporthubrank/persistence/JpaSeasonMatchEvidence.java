package com.sporthubrank.persistence;

import com.sporthub.domain.ranking.*;
import jakarta.persistence.EntityManager;

/** Truthful fail-closed adapter for legacy Java Match schema. No permissive empty-match inference:
 * legacy Match writers do not honor Sport/Season locks, so even zero current rows is not proof.
 * A future coordinated Match adapter must replace this class, not merely add columns.
 */
public final class JpaSeasonMatchEvidence implements SeasonEvidencePort {
    private final EntityManager em;
    public JpaSeasonMatchEvidence(EntityManager em) { this.em = em; }
    @Override public Evidence unboundMatches(SeasonLifecycleStore.Context context, SeasonLifecyclePolicy.State season) {
        Number present = (Number) em.createNativeQuery("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() "
            + "AND table_name='matches' AND column_name IN ('rank_season_id','result_sequence','start_version','policy_id')").getSingleResult();
        return new Evidence(present.intValue() == 4 ? Status.UNKNOWN : Status.MISSING,
            context.sportId(), season.season().id(), season.season().version());
    }
    @Override public TerminalEvidence completion(SeasonLifecycleStore.Context c, SeasonLifecyclePolicy.State s) {
        return new TerminalEvidence(unboundMatches(c, s), null, null);
    }
    @Override public TerminalEvidence emptySeason(SeasonLifecycleStore.Context c, SeasonLifecyclePolicy.State s) {
        return new TerminalEvidence(unboundMatches(c, s), null, null);
    }
}
