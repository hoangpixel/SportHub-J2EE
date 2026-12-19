package com.sporthub.service;

import com.sporthub.config.*;
import com.sporthubrank.persistence.WorkflowRosterReader;
import com.sporthub.exception.ConflictException;
import jakarta.persistence.EntityManager;
import java.util.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public class TournamentCompetitionReadService {
    private final TournamentDiscoveryService discovery;
    private final MatchLifecycleService lifecycle;
    private final ObjectProvider<WorkflowRosterReader> rosters;
    private final ObjectProvider<JpaTournamentResultStore.InstalledSchema> schemas;
    private final Environment env;

    public TournamentCompetitionReadService(
            TournamentDiscoveryService discovery,
            MatchLifecycleService lifecycle,
            ObjectProvider<WorkflowRosterReader> rosters,
            ObjectProvider<JpaTournamentResultStore.InstalledSchema> schemas,
            Environment env) {
        this.discovery = discovery;
        this.lifecycle = lifecycle;
        this.rosters = rosters;
        this.schemas = schemas;
        this.env = env;
    }

    public TournamentCompetitionView read(long actor, long tournament) {

        discovery.detail(actor, tournament);
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("COMPETITION_REQUIRES_OWN_READ_SNAPSHOT");
        if (!(lifecycle.seasonTransactionManager() instanceof JpaTransactionManager manager))
            throw unavailable();
        EntityManager em = lifecycle.seasonPersistenceContext();
        var roster = rosters.getIfAvailable();
        if (roster == null) throw unavailable();
        var schema =
                schemas.orderedStream()
                        .findFirst()
                        .orElseGet(
                                () -> {
                                    try {
                                        return TournamentUnrankedSchemaVerifier.verifyUnit(
                                                env, em, manager, manager.getDataSource());
                                    } catch (RuntimeException blocked) {
                                        throw unavailable();
                                    }
                                });
        var recorder = new JpaTournamentFairPlayRecorder(em, lifecycle, roster, schema, true);
        var facts =
                new JpaTournamentResultStore.FairPlaySource() {
                    public JpaTournamentResultStore.FairPlay require(long t, long m) {
                        throw new IllegalStateException("READ_ONLY_SOURCE");
                    }

                    public JpaTournamentResultStore.FairPlay historical(
                            long t, long m, String command, long version) {
                        return recorder.verifiedFactSnapshot(t, m, command, version);
                    }

                    public JpaTournamentResultStore.FairPlay historical(
                            long t, long m, String command, long version,
                            JpaTournamentResultStore.VerifiedFrameMatch evidence) {
                        return evidence == null
                                ? historical(t, m, command, version)
                                : recorder.verifiedFrameFact(t, m, command, version, evidence);
                    }
                };
        var ledger = new JpaTournamentResultStore(em, lifecycle, roster, schema, facts, true);
        var tx = new TransactionTemplate(manager);
        tx.setReadOnly(true);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        return tx.execute(
                status -> {
                    if (!status.isNewTransaction())
                        throw new IllegalStateException("COMPETITION_NEW_READ_SNAPSHOT_REQUIRED");
                    CompetitionReadSnapshot.require(em, manager);
                    ledger.requireSchema();
                    var metadata = discovery.detail(actor, tournament);
                    var view = project(ledger, metadata);
                    CompetitionReadSnapshot.require(em, manager);
                    return view;
                });
    }

    static TournamentCompetitionView project(
            JpaTournamentResultStore ledger, TournamentDiscoveryService.View metadata) {
        long tournament = Long.parseLong(metadata.id()), sport = Long.parseLong(metadata.sportId());
        var starts =
                ledger.rows(
                        "SELECT tournament_id FROM tournament_starts WHERE tournament_id=:t",
                        "t",
                        tournament);
        if (starts.isEmpty()) {
            need(
                    Set.of("UPCOMING", "CANCELLED").contains(metadata.status()),
                    "ORIGINAL_START_REQUIRED");
            need(
                    ledger.rows("SELECT id FROM matches WHERE tournament_id=:t", "t", tournament)
                                    .isEmpty()
                            && ledger.rows(
                                            "SELECT id FROM tournament_rounds WHERE tournament_id=:t",
                                            "t",
                                            tournament)
                                    .isEmpty()
                            && ledger.rows(
                                            "SELECT match_id FROM tournament_start_fixtures WHERE tournament_id=:t",
                                            "t",
                                            tournament)
                                    .isEmpty(),
                    "ORPHAN_COMPETITION_STRUCTURE");
            return TournamentCompetitionView.pending(tournament, metadata.status());
        }
        need(starts.size() == 1, "DUPLICATE_COMPETITION_START");
        need(
                Set.of("ONGOING", "COMPLETED", "CANCELLED").contains(metadata.status()),
                "START_LIFECYCLE_STATUS_MISMATCH");
        var snapshot = ledger.competitionSnapshot(tournament);
        var frame = snapshot.frame();
        var proof = snapshot.proof();
        var physicalIds =
                ledger
                        .rows(
                                "SELECT id FROM matches WHERE tournament_id=:t ORDER BY id",
                                "t",
                                tournament)
                        .stream()
                        .map(r -> r.n("id"))
                        .toList();
        need(
                physicalIds.size() == frame.matchIds().size()
                        && new HashSet<>(physicalIds)
                                .equals(new HashSet<>(frame.matchIds().values())),
                "COMPETITION_MATCH_INVENTORY_MISMATCH");
        need(proof.header().n("sport_id") == sport, "COMPETITION_SPORT_SCOPE_MISMATCH");
        var entries =
                ledger
                        .rows(
                                "SELECT e.id,e.tournament_id,e.team_id,t.sport_id,t.name,t.logo_url,e.registration_status FROM tournament_teams e JOIN teams t ON t.id=e.team_id WHERE e.tournament_id=:t ORDER BY e.id",
                                "t",
                                tournament)
                        .stream()
                        .map(
                                r -> {
                                    need(
                                            "APPROVED".equals(r.s("registration_status")),
                                            "OFFICIAL_ENTRY_REQUIRED");
                                    return new TournamentCompetitionView.EntryFact(
                                            r.n("id"),
                                            r.n("tournament_id"),
                                            r.n("team_id"),
                                            r.n("sport_id"),
                                            r.s("name"),
                                            r.nullable("logo_url"));
                                })
                        .toList();
        var rounds =
                ledger
                        .rows(
                                "SELECT id,tournament_id,round_number,name FROM tournament_rounds WHERE tournament_id=:t ORDER BY round_number",
                                "t",
                                tournament)
                        .stream()
                        .map(
                                r -> {
                                    need(
                                            proof.receipt().rounds().stream()
                                                    .anyMatch(
                                                            x ->
                                                                    x.number()
                                                                                    == r.n(
                                                                                            "round_number")
                                                                            && x.id().equals(
                                                                                            Long
                                                                                                    .toString(
                                                                                                            r
                                                                                                                    .n(
                                                                                                                            "id")))),
                                            "COMPETITION_ROUND_IDENTITY_MISMATCH");
                                    return new TournamentCompetitionView.RoundFact(
                                            r.n("id"),
                                            r.n("tournament_id"),
                                            Math.toIntExact(r.n("round_number")),
                                            r.s("name"));
                                })
                        .toList();
        var schedules = new HashMap<Integer, TournamentCompetitionView.Schedule>();
        for (var f : proof.receipt().fixtures()) {
            var physical =
                    ledger.one(
                            "SELECT m.*,c.name AS court_name FROM matches m LEFT JOIN courts c ON c.id=m.court_id WHERE m.id=:m AND m.tournament_id=:t",
                            "m",
                            Long.parseLong(f.id()),
                            "t",
                            tournament);
            var commands =
                    ledger.rows(
                            "SELECT court_id,scheduled_start_at,scheduled_end_at FROM tournament_match_commands WHERE tournament_id=:t AND match_id=:m AND operation='SCHEDULE' ORDER BY resulting_version DESC",
                            "t",
                            tournament,
                            "m",
                            Long.parseLong(f.id()));
            if ("CREATED".equals(physical.s("status"))) {
                need(commands.isEmpty(), "UNADMITTED_SCHEDULE_HISTORY");
                continue;
            }
            need(!commands.isEmpty(), "SCHEDULE_EVIDENCE_REQUIRED");
            var schedule = commands.getFirst();
            need(
                    schedule.num("court_id") != null
                            && Objects.equals(schedule.num("court_id"), physical.num("court_id"))
                            && physical.nullable("court_name") != null
                            && Objects.equals(
                                    ledger.utc(schedule, "scheduled_start_at"),
                                    ledger.utc(physical, "scheduled_start_at"))
                            && Objects.equals(
                                    ledger.utc(schedule, "scheduled_end_at"),
                                    ledger.utc(physical, "scheduled_end_at")),
                    "SCHEDULE_READ_EVIDENCE_MISMATCH");
            schedules.put(
                    f.number(),
                    new TournamentCompetitionView.Schedule(
                            Long.toString(schedule.n("court_id")),
                            physical.s("court_name"),
                            ledger.utc(schedule, "scheduled_start_at"),
                            ledger.utc(schedule, "scheduled_end_at")));
        }
        return TournamentCompetitionView.project(
                tournament, sport, metadata.status(), frame, entries, rounds, schedules);
    }

    private static void need(boolean yes, String code) {
        if (!yes) throw new ConflictException(code);
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE, "COMPETITION_READ_NOT_READY");
    }
}
