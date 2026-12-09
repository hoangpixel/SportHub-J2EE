package com.sporthub.service;

import com.sporthubrank.persistence.MatchCompletionParticipant;
import com.sporthubrank.persistence.WorkflowRosterReader;
import jakarta.persistence.EntityManager;
import java.util.Objects;
import org.springframework.orm.jpa.JpaTransactionManager;
import com.sporthub.exception.ConflictException;

public final class JpaTournamentFairPlaySource implements JpaTournamentResultStore.FairPlaySource {
    private final EntityManager em;
    private final JpaTransactionManager manager;
    private final JpaTournamentResultStore ledger;
    private final JpaTournamentFairPlayRecorder verifier;

    public JpaTournamentFairPlaySource(
            EntityManager em,
            MatchLifecycleService lifecycle,
            WorkflowRosterReader rosters,
            JpaTournamentResultStore.InstalledSchema schema) {
        this.em = Objects.requireNonNull(em);
        ledger = new JpaTournamentResultStore(em, lifecycle, rosters, schema, null);
        manager = (JpaTransactionManager) lifecycle.seasonTransactionManager();
        verifier = new JpaTournamentFairPlayRecorder(em, lifecycle, rosters, schema);
    }

    @Override
    public JpaTournamentResultStore.FairPlay require(long tournament, long match) {
        return new MatchCompletionParticipant(em, manager)
                .run(
                        () -> {
                            ledger.requireSchema();
                            var reports =
                                    ledger.rows(
                                            "SELECT command_id,expected_match_version FROM tournament_fair_play_reports WHERE tournament_id=:t AND match_id=:m",
                                            "t",
                                            tournament,
                                            "m",
                                            match);
                            if (reports.size() != 1)
                                throw new ConflictException(
                                        "EXACT_FINAL_FAIR_PLAY_REPORT_REQUIRED");
                            var report = reports.getFirst();
                            return verifier.verifiedFact(
                                    tournament,
                                    match,
                                    report.s("command_id"),
                                    report.n("expected_match_version"),
                                    true);
                        });
    }

    @Override
    public JpaTournamentResultStore.FairPlay historical(
            long tournament, long match, String report, long expectedVersion,
            JpaTournamentResultStore.VerifiedFrameMatch evidence) {
        return evidence == null
                ? historical(tournament, match, report, expectedVersion)
                : verifier.verifiedFrameFact(tournament, match, report, expectedVersion, evidence);
    }

    @Override
    public JpaTournamentResultStore.FairPlay historical(
            long tournament, long match, String report, long expectedVersion) {
        return new MatchCompletionParticipant(em, manager)
                .run(
                        () -> {
                            ledger.requireSchema();
                            return verifier.verifiedFact(
                                    tournament, match, report, expectedVersion, false);
                        });
    }
}
