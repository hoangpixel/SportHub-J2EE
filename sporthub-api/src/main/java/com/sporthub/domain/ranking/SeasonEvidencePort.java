package com.sporthub.domain.ranking;

/** Trust boundary: future adapters derive evidence from locked canonical Match/receipt inventories.
 * UNKNOWN/MISSING never means zero activity. Fingerprints must bind canonical evidence to the
 * exact sport/season/version. No permissive default implementation and no fabricated ACTIVE proof.
 */
public interface SeasonEvidencePort {
    enum Status { VERIFIED, BLOCKED, UNKNOWN, MISSING }
    enum EmptyClassification { A, B, C }
    record Evidence(Status status, long sportId, long seasonId, int version) {}
    record TerminalEvidence(Evidence scope, String fingerprint, EmptyClassification classification) {}
    Evidence unboundMatches(SeasonLifecycleStore.Context context, SeasonLifecyclePolicy.State season);
    TerminalEvidence completion(SeasonLifecycleStore.Context context, SeasonLifecyclePolicy.State season);
    /** Must additionally establish zero sequence/snapshots/bound matches, unchanged baselines,
     * and only legitimate unbound WALKOVER evidence for C. No DELETE/reset action is authorized. */
    TerminalEvidence emptySeason(SeasonLifecycleStore.Context context, SeasonLifecyclePolicy.State season);
}
