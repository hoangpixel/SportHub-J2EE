package com.sporthub.service;

import com.sporthub.domain.tournament.TournamentMatchResultCommand;
import com.sporthub.security.CustomUserDetails;
import com.sporthubrank.persistence.WorkflowRosterReader;
import jakarta.persistence.EntityManager;
import org.springframework.security.core.context.SecurityContextHolder;

public final class TournamentResultV2Access {
    private final JpaTournamentFairPlayRecorder recorder;
    private final JpaTournamentResultStore store;
    private final TournamentResultWorkflow workflow;

    public TournamentResultV2Access(
            EntityManager em,
            MatchLifecycleService lifecycle,
            WorkflowRosterReader rosters,
            JpaTournamentResultStore.InstalledSchema schema) {
        recorder = new JpaTournamentFairPlayRecorder(em, lifecycle, rosters, schema);
        var source = new JpaTournamentFairPlaySource(em, lifecycle, rosters, schema);
        store = new JpaTournamentResultStore(em, lifecycle, rosters, schema, source);
        workflow = new TournamentResultWorkflow(store);
    }

    public void requireAvailable() {
        try {
            store.requireVerifiedStorage();
        } catch (com.sporthub.exception.ConflictException unavailable) {
            throw new IllegalStateException("V2_SCHEMA_NOT_READY", unavailable);
        }
    }

    private CustomUserDetails principal() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null
                || !auth.isAuthenticated()
                || !(auth.getPrincipal() instanceof CustomUserDetails user)
                || !user.isEnabled()
                || user.getId() == null
                || user.getId() <= 0) throw new SecurityException("AUTHENTICATION_REQUIRED");
        return user;
    }

    public TournamentResultWorkflow.View verifyCurrentStructure(long tournament) {
        var actor = principal();
        requireAvailable();
        return store.verifyCurrentStructure(tournament, actor.getId(), actor.getUsername());
    }

    public JpaTournamentFairPlayRecorder.Receipt attest(
            long tournament, long match, JpaTournamentFairPlayRecorder.Command command) {
        principal();
        requireAvailable();
        return recorder.recordForTournament(tournament, match, command);
    }

    public TournamentResultWorkflow.Receipt result(
            long tournament, long match, TournamentMatchResultCommand command) {
        var actor = principal();
        requireAvailable();
        return workflow.recordActual(actor.getId(), tournament, match, command);
    }

    public JpaTournamentResultStore.MatchRead read(long tournament, long match) {
        var actor = principal();
        requireAvailable();
        return store.readActualMatch(actor.getUsername(), tournament, match);
    }

    public TournamentResultWorkflow.View competition(long tournament, long match) {
        var actor = principal();
        requireAvailable();
        return store.readCompetition(actor.getUsername(), tournament, match);
    }
}
