package com.sporthub.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.domain.tournament.*;
import com.sporthub.domain.tournament.TournamentResultEngine.*;
import com.sporthub.dto.request.MatchResultRequest;
import com.sporthub.entity.Match;
import com.sporthub.exception.ConflictException;
import com.sporthubrank.persistence.*;
import jakarta.persistence.*;
import org.springframework.orm.jpa.JpaTransactionManager;
import java.time.*;
import java.util.*;
import java.util.function.Function;
import static com.sporthub.domain.tournament.TournamentMatchResultCommand.*;

public final class JpaTournamentResultStore implements TournamentResultWorkflow.V2Store {

    public interface InstalledSchema {
        void require(EntityManager em, JpaTransactionManager manager);

        default void requireReadSnapshot(EntityManager em, JpaTransactionManager manager) {
            throw new IllegalStateException("COMPETITION_SCHEMA_SNAPSHOT_NOT_APPROVED");
        }
    }

    public interface FairPlaySource {
        FairPlay require(long tournament, long match);

        default FairPlay historical(
                long tournament, long match, String report, long expectedVersion) {
            throw new ConflictException("HISTORICAL_FAIR_PLAY_SOURCE_UNAVAILABLE");
        }

        default FairPlay historical(
                long tournament, long match, String report, long expectedVersion,
                VerifiedFrameMatch evidence) {
            return historical(tournament, match, report, expectedVersion);
        }
    }

    static final class VerifiedFrameMatch {
        final StartProof proof;
        final Row state;
        final Row physical;
        final Row lastCommand;

        private VerifiedFrameMatch(StartProof proof, Row state, Row physical, Row lastCommand) {
            this.proof = proof;
            this.state = state;
            this.physical = physical;
            this.lastCommand = lastCommand;
        }
    }

    public record FairPlay(int home, int away, String canonicalEvidence, String sourceCommandId) {
        public FairPlay(int home, int away, String canonicalEvidence) {
            this(home, away, canonicalEvidence, null);
        }

        public FairPlay {
            if (home > 0 || away > 0 || canonicalEvidence == null || canonicalEvidence.isBlank())
                throw new IllegalArgumentException("AUTHORITATIVE_FAIR_PLAY_REQUIRED");
        }
    }

    private final EntityManager em;
    private final MatchLifecycleService lifecycle;
    private final JpaTransactionManager manager;
    private final WorkflowRosterReader rosters;
    private final InstalledSchema schema;
    private final FairPlaySource fairPlay;
    private final boolean readSnapshot;
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    public JpaTournamentResultStore(
            EntityManager em,
            MatchLifecycleService lifecycle,
            WorkflowRosterReader rosters,
            InstalledSchema schema,
            FairPlaySource fairPlay) {
        this(em, lifecycle, rosters, schema, fairPlay, false);
    }

    JpaTournamentResultStore(
            EntityManager em,
            MatchLifecycleService lifecycle,
            WorkflowRosterReader rosters,
            InstalledSchema schema,
            FairPlaySource fairPlay,
            boolean readSnapshot) {
        this.readSnapshot = readSnapshot;
        this.em = Objects.requireNonNull(em);
        this.lifecycle = Objects.requireNonNull(lifecycle);
        this.rosters = Objects.requireNonNull(rosters);
        this.schema = schema;
        this.fairPlay = fairPlay;
        if (!(lifecycle.seasonTransactionManager() instanceof JpaTransactionManager tx)
                || lifecycle.seasonPersistenceContext() != em
                || tx.getEntityManagerFactory() != em.getEntityManagerFactory()
                || tx.getDataSource() == null)
            throw new IllegalStateException("EXISTING_MATCH_UNIT_REQUIRED");
        manager = tx;
    }

    @Override
    public void requireVerifiedStorage() {
        requireSchema();
        if (fairPlay == null)
            throw new ConflictException("AUTHORITATIVE_FAIR_PLAY_SOURCE_UNAVAILABLE");
    }

    void requireSchema() {
        if (schema == null)
            throw new ConflictException("V11_INSTALLED_SCHEMA_VERIFIER_UNAVAILABLE");
        if (readSnapshot) {
            CompetitionReadSnapshot.require(em, manager);
            schema.requireReadSnapshot(em, manager);
        } else schema.require(em, manager);
    }

    @Override
    public <T> T write(
            long actor, long tournament, Function<TournamentResultWorkflow.Locked, T> action) {
        throw new ConflictException("EXPLICIT_ACTUAL_PLAYER_V2_COMMAND_REQUIRED");
    }

    @Override
    public <T> T read(
            long actor, long tournament, Function<TournamentResultWorkflow.Locked, T> action) {
        throw new ConflictException("V2_AUTHENTICATED_READ_COMPOSITION_UNAVAILABLE");
    }

    public TournamentResultWorkflow.View verifyCurrentStructure(
            long tournament, long actor, String username) {
        if (tournament <= 0) throw new IllegalArgumentException("INVALID_TOURNAMENT");
        requireVerifiedStorage();
        requireOwner();
        lifecycle.requirePersistedMatchActor(actor, username);
        return TournamentResultWorkflow.view(frame(tournament));
    }

    private String effectiveStatus(long tournament, String status) {
        return TournamentOperationsService.effectiveMatchStatus(
                one("SELECT status FROM tournaments WHERE id=:t", "t", tournament).s("status"),
                status);
    }

    public record MatchRead(
            String tournamentId,
            String matchId,
            String version,
            String status,
            String stage,
            String homeEntryId,
            String awayEntryId,
            String lastCommandId,
            String attestationCommandId) {}

    public MatchRead readActualMatch(String authenticatedUsername, long tournament, long match) {
        if (tournament <= 0 || match <= 0)
            throw new IllegalArgumentException("INVALID_MATCH_SCOPE");
        requireVerifiedStorage();
        return lifecycle.readResultEvidence(
                match,
                authenticatedUsername,
                () -> {
                    requireOwner();
                    var proof = startProof(tournament);
                    var states =
                            rows(
                                    "SELECT * FROM tournament_match_states WHERE match_id=:m",
                                    "m",
                                    match);
                    var physical =
                            one(
                                    "SELECT * FROM matches WHERE id=:m AND tournament_id=:t",
                                    "m",
                                    match,
                                    "t",
                                    tournament);
                    if (states.isEmpty()) return readUnadmitted(tournament, match, proof, physical);
                    var state = only(states);
                    need(
                            state.n("tournament_id") == tournament
                                    && state.n("sport_id") == proof.header().n("sport_id")
                                    && state.n("season_id") == proof.header().n("season_id")
                                    && state.s("start_command_id")
                                            .equals(proof.receipt().commandId())
                                    && state.s("generation_fingerprint")
                                            .equals(proof.receipt().generationFingerprint()),
                            "ORIGINAL_READ_SCOPE_REQUIRED");
                    var fixture =
                            proof.receipt().fixtures().stream()
                                    .filter(f -> f.id().equals(Long.toString(match)))
                                    .findFirst()
                                    .orElseThrow(
                                            () ->
                                                    new ConflictException(
                                                            "ORIGINAL_FIXTURE_REQUIRED"));
                    need(
                            state.n("fixture_number") == fixture.number()
                                    && physical.n("match_number") == fixture.matchNumber()
                                    && physical.n("round_id")
                                            == Long.parseLong(
                                                    proof.receipt().rounds().stream()
                                                            .filter(
                                                                    r ->
                                                                            r.number()
                                                                                    == fixture
                                                                                            .round())
                                                            .findFirst()
                                                            .orElseThrow()
                                                            .id())
                                    && verifyChain(state).equals(physical.s("status")),
                            "READ_LEDGER_MISMATCH");
                    if (state.nullable("last_command_id") != null) {
                        var last =
                                one(
                                        "SELECT * FROM tournament_match_commands WHERE command_id=:c",
                                        "c",
                                        state.s("last_command_id"));
                        need(
                                Objects.equals(
                                                last.num("team1_entry_id"),
                                                physical.num("tournament_team1_id"))
                                        && Objects.equals(
                                                last.num("team2_entry_id"),
                                                physical.num("tournament_team2_id")),
                                "READ_SIDE_HISTORY_MISMATCH");
                        if (last.s("operation").equals("RESULT")) verifyStoredFairPlay(last);
                    }
                    var reports =
                            rows(
                                    "SELECT command_id,expected_match_version FROM tournament_fair_play_reports WHERE tournament_id=:t AND match_id=:m",
                                    "t",
                                    tournament,
                                    "m",
                                    match);
                    need(reports.size() <= 1, "DUPLICATE_FAIR_PLAY_REPORT");
                    String report = null;
                    if (!reports.isEmpty()) {
                        var r = reports.getFirst();
                        var fact =
                                fairPlay.historical(
                                        tournament,
                                        match,
                                        r.s("command_id"),
                                        r.n("expected_match_version"));
                        need(
                                fact != null && r.s("command_id").equals(fact.sourceCommandId()),
                                "READ_ATTESTATION_MISMATCH");
                        report = r.s("command_id");
                    }
                    return new MatchRead(
                            Long.toString(tournament),
                            Long.toString(match),
                            Long.toString(state.n("version")),
                            effectiveStatus(tournament, physical.s("status")),
                            fixture.group() == null ? "KNOCKOUT" : "GROUP",
                            physical.nullable("tournament_team1_id"),
                            physical.nullable("tournament_team2_id"),
                            state.nullable("last_command_id"),
                            report);
                });
    }

    MatchRead readUnadmitted(long tournament, long match, StartProof proof, Row physical) {
        requirePristineUnadmitted(physical);
        var fixture =
                proof.receipt().fixtures().stream()
                        .filter(f -> f.id().equals(Long.toString(match)))
                        .findFirst()
                        .orElseThrow(() -> new ConflictException("ORIGINAL_FIXTURE_REQUIRED"));
        need(
                physical.n("tournament_id") == tournament
                        && physical.n("round_id")
                                == Long.parseLong(
                                        proof.receipt().rounds().stream()
                                                .filter(r -> r.number() == fixture.round())
                                                .findFirst()
                                                .orElseThrow()
                                                .id())
                        && physical.n("match_number") == fixture.matchNumber(),
                "START_MATCH_IDENTITY_MISMATCH");
        var planned =
                proof.plan().fixtures().stream()
                        .filter(f -> f.number() == fixture.number())
                        .findFirst()
                        .orElseThrow();
        need(
                Objects.equals(
                                physical.num("tournament_team1_id"),
                                planned.home().kind().equals("Entrant")
                                        ? planned.home().reference()
                                        : null)
                        && Objects.equals(
                                physical.num("tournament_team2_id"),
                                planned.away().kind().equals("Entrant")
                                        ? planned.away().reference()
                                        : null),
                "INITIAL_SLOT_IDENTITY_MISMATCH");
        for (String sql :
                List.of(
                        "SELECT command_id FROM tournament_match_commands WHERE match_id=:m",
                        "SELECT id FROM match_participants WHERE match_id=:m",
                        "SELECT command_id FROM tournament_fair_play_reports WHERE match_id=:m"))
            need(rows(sql, "m", match).isEmpty(), "UNADMITTED_MATCH_HAS_HISTORY");
        return new MatchRead(
                Long.toString(tournament),
                Long.toString(match),
                "1",
                effectiveStatus(tournament, "CREATED"),
                fixture.group() == null ? "KNOCKOUT" : "GROUP",
                physical.nullable("tournament_team1_id"),
                physical.nullable("tournament_team2_id"),
                null,
                null);
    }

    private TournamentResultWorkflow.View competitionProjection(
            long tournament, TournamentResultWorkflow.View view) {
        String status =
                one("SELECT status FROM tournaments WHERE id=:t", "t", tournament).s("status");
        if (!"CANCELLED".equals(status)) return view;
        return new TournamentResultWorkflow.View(
                view.protocol(),
                view.tournamentId(),
                view.startCommandId(),
                view.generationFingerprint(),
                view.groups(),
                view.matches().stream()
                        .map(
                                m ->
                                        new TournamentResultWorkflow.MatchRow(
                                                m.matchId(),
                                                m.fixture(),
                                                m.round(),
                                                m.group(),
                                                m.bronze(),
                                                m.homeEntryId(),
                                                m.awayEntryId(),
                                                m.homeScore(),
                                                m.awayScore(),
                                                m.winnerEntryId(),
                                                m.loserEntryId(),
                                                TournamentOperationsService.effectiveMatchStatus(
                                                        status, m.matchStatus()),
                                                m.version(),
                                                m.lastCommandId(),
                                                false))
                        .toList());
    }

    public TournamentResultWorkflow.View readCompetition(
            String username, long tournament, long match) {
        if (tournament <= 0 || match <= 0)
            throw new IllegalArgumentException("INVALID_MATCH_SCOPE");
        requireVerifiedStorage();
        return lifecycle.readResultEvidence(
                match,
                username,
                () -> {
                    requireOwner();
                    var f = frame(tournament);
                    need(f.matchIds().containsValue(match), "ORIGINAL_FIXTURE_REQUIRED");
                    return competitionProjection(tournament, TournamentResultWorkflow.view(f));
                });
    }

    @Override
    public TournamentResultWorkflow.Receipt record(
            long actor, long tournament, long match, TournamentMatchResultCommand command) {
        if (actor <= 0 || tournament <= 0 || match <= 0 || command == null)
            throw new IllegalArgumentException("INVALID_RESULT_SCOPE");
        requireVerifiedStorage();

        var accounts =
                rows(
                        "SELECT username FROM users WHERE id=:actor AND BINARY status='ACTIVE'",
                        "actor",
                        actor);
        need(accounts.size() == 1, "ACTIVE_MATCH_ACTOR_REQUIRED");
        String username = accounts.getFirst().s("username");
        Prepared[] prepared = {null};
        return lifecycle.completeResultCoordinated(
                match,
                new MatchResultRequest(
                        command.homeScore(),
                        command.awayScore(),
                        command.team1Players(),
                        command.team2Players()),
                username,
                new MatchLifecycleService.ResultHooks<>() {
                    public Optional<TournamentResultWorkflow.Receipt> reconcile(
                            Runnable authenticate) {
                        requireOwner();
                        var found =
                                rows(
                                        "SELECT * FROM tournament_match_commands WHERE command_id=:id",
                                        "id",
                                        command.commandId());
                        if (found.isEmpty()) return Optional.empty();
                        authenticate.run();
                        var c = only(found);
                        need(
                                c.n("actor_user_id") == actor
                                        && c.n("tournament_id") == tournament
                                        && c.n("match_id") == match
                                        && c.s("operation").equals("RESULT"),
                                "RESULT_COMMAND_CONFLICT");
                        var original = verifyResult(c, command, frame(tournament));
                        requireOwner();
                        return Optional.of(original);
                    }

                    public void beforeSettlement(
                            WorkflowActualPlayerEvidence.Evidence evidence, Instant occurred) {
                        requireOwner();
                        need(
                                evidence.tournament() == tournament && evidence.match() == match,
                                "MATCH_SCOPE_MISMATCH");
                        var frame = frame(tournament);
                        var state =
                                one(
                                        "SELECT * FROM tournament_match_states WHERE match_id=:m FOR UPDATE",
                                        "m",
                                        match);
                        need(
                                state.n("version") == command.expectedVersion()
                                        && frame.results().stream()
                                                .noneMatch(r -> r.matchId() == match),
                                "STALE_OR_COMPLETED_RESULT");
                        int fixture =
                                frame.matchIds().entrySet().stream()
                                        .filter(e -> e.getValue() == match)
                                        .findFirst()
                                        .orElseThrow(
                                                () -> new ConflictException("MATCH_NOT_IN_START"))
                                        .getKey();
                        var f = fairPlay.require(tournament, match);
                        need(f != null, "AUTHORITATIVE_FAIR_PLAY_REQUIRED");
                        var scope =
                                new Scope(
                                        actor,
                                        tournament,
                                        match,
                                        fixture,
                                        evidence.sport(),
                                        evidence.season(),
                                        frame.startCommandId(),
                                        frame.generationFingerprint(),
                                        state.nullable("last_command_id"),
                                        evidence.firstEntry(),
                                        evidence.secondEntry());
                        var next = new ArrayList<>(frame.results());
                        next.add(
                                new Completed(
                                        fixture,
                                        match,
                                        evidence.firstEntry(),
                                        evidence.secondEntry(),
                                        new TournamentPlanner.Score(
                                                command.homeScore(),
                                                command.awayScore(),
                                                f.home(),
                                                f.away())));
                        Projection projection =
                                TournamentResultEngine.evaluate(
                                        frame.plan(), frame.matchIds(), next, frame.occupied());
                        Object fairEvidence = verifiedFairPlay(f, scope, command.expectedVersion());
                        String proof =
                                json(
                                        Arrays.asList(
                                                "RESULT_EVIDENCE_V2",
                                                command.canonical(scope, f.home(), f.away()),
                                                before(evidence),
                                                fairEvidence,
                                                projection));
                        String fingerprint = command.fingerprint(scope, f.home(), f.away());
                        Long winner =
                                command.homeScore() == command.awayScore()
                                        ? null
                                        : command.homeScore() > command.awayScore()
                                                ? evidence.firstEntry()
                                                : evidence.secondEntry();
                        insertResult(command, scope, f, winner, fingerprint, proof, occurred);
                        selections(
                                command.commandId(),
                                command.team1Players(),
                                "TEAM1",
                                evidence.firstEntry(),
                                tournament);
                        selections(
                                command.commandId(),
                                command.team2Players(),
                                "TEAM2",
                                evidence.secondEntry(),
                                tournament);
                        em.flush();
                        prepared[0] =
                                new Prepared(
                                        scope, command, fingerprint, projection, occurred, frame);
                    }

                    public TournamentResultWorkflow.Receipt afterSettlement(
                            com.sporthub.dto.response.MatchDto ignored) {
                        requireOwner();
                        Prepared p =
                                Objects.requireNonNull(prepared[0], "PREPARED_COMMAND_REQUIRED");
                        progress(p);
                        links(p);
                        finish(
                                p.command.commandId(),
                                p.scope,
                                p.command.expectedVersion(),
                                p.fingerprint);
                        em.flush();
                        var stored =
                                one(
                                        "SELECT * FROM tournament_match_commands WHERE command_id=:id",
                                        "id",
                                        p.command.commandId());
                        var result = verifyResult(stored, command, frame(tournament));
                        completeDemoTournament(p);
                        requireOwner();
                        return result;
                    }
                });
    }

    private record Prepared(
            Scope scope,
            TournamentMatchResultCommand command,
            String fingerprint,
            Projection projection,
            Instant occurred,
            TournamentResultWorkflow.Frame before) {}

    static boolean allFixturesComplete(Projection projection) {
        return !projection.fixtures().isEmpty()
                && projection.fixtures().stream().allMatch(f -> f.score() != null)
                && projection.groups().stream().allMatch(GroupTable::complete);
    }

    private void completeDemoTournament(Prepared p) {
        if (!(schema instanceof com.sporthub.config.TournamentUnrankedSchemaVerifier.Ready ready)
                || !ready.terminalDemo()
                || !allFixturesComplete(p.projection)) return;

        need(
                !rows(
                                "SELECT p.id FROM permissions p JOIN role_permissions rp ON rp.permission_id=p.id JOIN user_roles ur ON ur.role_id=rp.role_id WHERE ur.user_id=:actor AND BINARY p.code='MANAGE_TOURNAMENTS' FOR SHARE",
                                "actor",
                                p.scope.actor())
                        .isEmpty(),
                "TOURNAMENT_COMPLETION_GRANT_REQUIRED");
        var tournament =
                em.find(
                        com.sporthub.entity.Tournament.class,
                        p.scope.tournament(),
                        LockModeType.PESSIMISTIC_WRITE);
        need(
                tournament != null && "ONGOING".equals(tournament.getStatus()),
                "TOURNAMENT_COMPLETION_STATE_CONFLICT");
        tournament.setStatus("COMPLETED");
        em.flush();
        need(
                "COMPLETED"
                        .equals(
                                one(
                                                "SELECT status FROM tournaments WHERE id=:t",
                                                "t",
                                                p.scope.tournament())
                                        .s("status")),
                "TOURNAMENT_COMPLETION_READBACK_FAILED");
    }

    public String verifyUnrankedSeasonEvidence(long match, long sport, long season) {
        requireOwner();
        var physical =
                one("SELECT tournament_id,rank_season_id FROM matches WHERE id=:m", "m", match);
        long tournament = physical.n("tournament_id");
        need(
                !ranked(tournament) && physical.n("rank_season_id") == season,
                "UNRANKED_SEASON_SCOPE_REQUIRED");
        var frame = frame(tournament);
        var state = one("SELECT * FROM tournament_match_states WHERE match_id=:m", "m", match);
        need(
                state.n("tournament_id") == tournament
                        && state.n("sport_id") == sport
                        && state.n("season_id") == season,
                "UNRANKED_SEASON_SCOPE_REQUIRED");
        var command =
                one(
                        "SELECT * FROM tournament_match_commands WHERE command_id=:c AND operation='RESULT'",
                        "c",
                        state.s("last_command_id"));
        need(
                command.n("match_id") == match
                        && command.n("sport_id") == sport
                        && command.n("season_id") == season,
                "UNRANKED_SEASON_SCOPE_REQUIRED");
        var request =
                new TournamentMatchResultCommand(
                        command.s("command_id"),
                        command.n("expected_version"),
                        (int) command.n("home_score"),
                        (int) command.n("away_score"),
                        selected(command.s("command_id"), "TEAM1"),
                        selected(command.s("command_id"), "TEAM2"));
        var receipt = verifyResult(command, request, frame);
        return digest(
                json(
                        List.of(
                                "UNRANKED_SEASON_RECEIPT_V1",
                                receiptHash(receipt),
                                command.s("request_fingerprint"),
                                command.s("evidence_fingerprint"))));
    }

    private void requireOwner() {
        new MatchCompletionParticipant(em, manager)
                .run(
                        () -> {
                            schema.require(em, manager);
                            return null;
                        });
    }

    private Object before(WorkflowActualPlayerEvidence.Evidence e) {
        return e.before().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(
                        x -> {
                            var b = x.getValue();
                            return List.of(
                                    x.getKey().toString(),
                                    Long.toString(b.rank()),
                                    Integer.toString(b.rating()),
                                    b.tier(),
                                    Integer.toString(b.matches()),
                                    Integer.toString(b.wins()),
                                    Integer.toString(b.losses()),
                                    Integer.toString(b.draws()));
                        })
                .toList();
    }

    private void selections(
            String command, List<Long> users, String side, long entry, long tournament) {
        long request =
                one(
                                "SELECT request_id FROM tournament_official_entries WHERE tournament_team_id=:e AND tournament_id=:t",
                                "e",
                                entry,
                                "t",
                                tournament)
                        .n("request_id");
        for (long user : users)
            update(
                    "INSERT INTO tournament_match_actual_players(command_id,user_id,side,entry_id,request_id) VALUES(:c,:u,:s,:e,:r)",
                    "c",
                    command,
                    "u",
                    user,
                    "s",
                    side,
                    "e",
                    entry,
                    "r",
                    request);
    }

    private void insertResult(
            TournamentMatchResultCommand c,
            Scope s,
            FairPlay f,
            Long winner,
            String fingerprint,
            String proof,
            Instant at) {
        update(
                "INSERT INTO tournament_match_commands(command_id,protocol,operation,match_id,tournament_id,fixture_number,sport_id,season_id,start_command_id,generation_fingerprint,actor_user_id,expected_version,resulting_version,previous_command_id,parent_result_command_id,request_fingerprint,evidence_fingerprint,team1_entry_id,team2_entry_id,home_score,away_score,winner_entry_id,home_fair_play,away_fair_play,fair_play_command_id,evidence_json,occurred_at) VALUES(:id,:protocol,'RESULT',:m,:t,:f,:sport,:season,:start,:gen,:actor,:v,:next,:previous,NULL,:hash,:proofHash,:a,:b,:home,:away,:winner,:hf,:af,:fairCommand,CAST(:proof AS JSON),:at)",
                "id",
                c.commandId(),
                "protocol",
                PROTOCOL,
                "m",
                s.match(),
                "t",
                s.tournament(),
                "f",
                s.fixture(),
                "sport",
                s.sport(),
                "season",
                s.season(),
                "start",
                s.startCommand(),
                "gen",
                s.generation(),
                "actor",
                s.actor(),
                "v",
                c.expectedVersion(),
                "next",
                Math.addExact(c.expectedVersion(), 1),
                "previous",
                s.previousCommand(),
                "hash",
                fingerprint,
                "proofHash",
                digest(proof),
                "a",
                s.firstEntry(),
                "b",
                s.secondEntry(),
                "home",
                c.homeScore(),
                "away",
                c.awayScore(),
                "winner",
                winner,
                "hf",
                f.home(),
                "af",
                f.away(),
                "fairCommand",
                f.sourceCommandId(),
                "proof",
                proof,
                "at",
                java.sql.Timestamp.from(at));
    }

    private Object verifiedFairPlay(FairPlay f, Scope scope, long expected) {
        need(f != null && f.sourceCommandId() != null, "DURABLE_FAIR_PLAY_REPORT_REQUIRED");
        UUID id;
        try {
            id = UUID.fromString(f.sourceCommandId());
        } catch (Exception invalid) {
            throw new ConflictException("CANONICAL_FAIR_PLAY_REPORT_REQUIRED");
        }
        need(
                id.toString().equals(f.sourceCommandId()) && id.version() == 4 && id.variant() == 2,
                "CANONICAL_FAIR_PLAY_REPORT_REQUIRED");
        Object parsed = parse(f.canonicalEvidence());
        need(
                parsed instanceof List<?> list && list.size() == 21,
                "PERSISTED_FAIR_PLAY_PROOF_REQUIRED");
        var proof = (List<?>) parsed;
        var prefix =
                List.of(
                        "FAIR_PLAY_SOURCE_V1",
                        f.sourceCommandId(),
                        Long.toString(scope.tournament()),
                        Long.toString(scope.match()),
                        Long.toString(scope.fixture()),
                        Long.toString(scope.sport()),
                        Long.toString(scope.season()),
                        scope.startCommand(),
                        scope.generation(),
                        Long.toString(expected),
                        Long.toString(scope.firstEntry()),
                        Long.toString(scope.secondEntry()),
                        JpaTournamentFairPlayRecorder.POLICY,
                        Integer.toString(f.home()),
                        Integer.toString(f.away()));
        need(proof.subList(0, 15).equals(prefix), "FAIR_PLAY_COMPOSITE_SCOPE_MISMATCH");
        return parsed;
    }

    private void verifyStoredFairPlay(Row command) {
        verifyStoredFairPlay(command, null);
    }

    private void verifyStoredFairPlay(Row command, VerifiedFrameMatch evidence) {
        need(fairPlay != null, "AUTHORITATIVE_FAIR_PLAY_SOURCE_UNAVAILABLE");
        String report = command.s("fair_play_command_id");
        long tournament = command.n("tournament_id");
        long match = command.n("match_id");
        long version = command.n("expected_version");
        var fact = evidence == null
                ? fairPlay.historical(tournament, match, report, version)
                : fairPlay.historical(tournament, match, report, version, evidence);
        need(
                fact != null
                        && report.equals(fact.sourceCommandId())
                        && command.n("home_fair_play") == fact.home()
                        && command.n("away_fair_play") == fact.away(),
                "ORIGINAL_FAIR_PLAY_FACT_MISMATCH");
        Object source = verifiedFairPlay(fact, scope(command), command.n("expected_version"));
        need(
                !Instant.parse(((List<?>) source).get(17).toString())
                        .isAfter(time(command, "occurred_at")),
                "FAIR_PLAY_ATTESTATION_AFTER_RESULT");
        Object proof = parse(command.s("evidence_json"));
        need(
                proof instanceof List<?> p
                        && p.size() == 5
                        && p.get(0).equals("RESULT_EVIDENCE_V2")
                        && p.get(3).equals(source),
                "ORIGINAL_FAIR_PLAY_EVIDENCE_MISMATCH");
    }

    private void links(Prepared p) {
        if (!ranked(p.scope.tournament())) {
            need(
                    rows(
                                    "SELECT id FROM match_participants WHERE match_id=:m",
                                    "m",
                                    p.scope.match())
                            .isEmpty(),
                    "UNRANKED_RATING_HISTORY_FORBIDDEN");
            return;
        }
        var history =
                rows(
                        "SELECT id,user_id,tournament_team_id FROM match_participants WHERE match_id=:m ORDER BY user_id",
                        "m",
                        p.scope.match());
        need(
                history.size() == p.command.team1Players().size() + p.command.team2Players().size(),
                "EXACT_ACTUAL_HISTORY_REQUIRED");
        for (var h : history) {
            long u = h.n("user_id");
            long entry =
                    p.command.team1Players().contains(u)
                            ? p.scope.firstEntry()
                            : p.command.team2Players().contains(u) ? p.scope.secondEntry() : -1;
            need(entry == h.n("tournament_team_id"), "HISTORY_SELECTION_MISMATCH");
            update(
                    "INSERT INTO tournament_match_participant_links(command_id,user_id,entry_id,match_id,participant_id) VALUES(:c,:u,:e,:m,:p)",
                    "c",
                    p.command.commandId(),
                    "u",
                    u,
                    "e",
                    entry,
                    "m",
                    p.scope.match(),
                    "p",
                    h.n("id"));
        }
    }

    private void finish(String command, Scope scope, long expected, String fingerprint) {
        update(
                "UPDATE tournament_match_states SET version=:next,last_command_id=:c WHERE match_id=:m AND version=:v",
                "next",
                Math.addExact(expected, 1),
                "c",
                command,
                "m",
                scope.match(),
                "v",
                expected);
        persistReceipt(
                command,
                scope.tournament(),
                scope.match(),
                scope.startCommand(),
                scope.generation(),
                expected + 1,
                fingerprint);
    }

    void persistReceipt(
            String command,
            long tournament,
            long match,
            String start,
            String generation,
            long version,
            String hash) {
        var r =
                new TournamentResultWorkflow.Receipt(
                        PROTOCOL,
                        command,
                        hash,
                        Long.toString(tournament),
                        Long.toString(match),
                        start,
                        generation,
                        Long.toString(version));
        update(
                "INSERT INTO tournament_match_receipts(command_id,match_id,receipt_json,receipt_fingerprint) VALUES(:c,:m,CAST(:json AS JSON),:hash)",
                "c",
                command,
                "m",
                match,
                "json",
                encode(r),
                "hash",
                receiptHash(r));
    }

    private String receiptHash(TournamentResultWorkflow.Receipt r) {
        return digest(
                json(
                        List.of(
                                r.protocol(),
                                r.commandId(),
                                r.fingerprint(),
                                r.tournamentId(),
                                r.matchId(),
                                r.startCommandId(),
                                r.generationFingerprint(),
                                r.version())));
    }

    TournamentResultWorkflow.Receipt receipt(Row c) {
        var row =
                one(
                        "SELECT CAST(receipt_json AS CHAR CHARACTER SET utf8mb4) AS receipt_json,receipt_fingerprint FROM tournament_match_receipts WHERE command_id=:c AND match_id=:m",
                        "c",
                        c.s("command_id"),
                        "m",
                        c.n("match_id"));
        var r = decode(row.s("receipt_json"), TournamentResultWorkflow.Receipt.class);
        need(
                r.protocol().equals(PROTOCOL)
                        && r.commandId().equals(c.s("command_id"))
                        && r.fingerprint().equals(c.s("request_fingerprint"))
                        && r.matchId().equals(Long.toString(c.n("match_id")))
                        && r.tournamentId().equals(Long.toString(c.n("tournament_id")))
                        && r.startCommandId().equals(c.s("start_command_id"))
                        && r.generationFingerprint().equals(c.s("generation_fingerprint"))
                        && r.version().equals(Long.toString(c.n("resulting_version")))
                        && receiptHash(r).equals(row.s("receipt_fingerprint")),
                "CORRUPT_RESULT_RECEIPT");
        return r;
    }

    private TournamentResultWorkflow.Receipt verifyResult(
            Row c, TournamentMatchResultCommand request, TournamentResultWorkflow.Frame frame) {
        return verifyResult(c, request, frame, null);
    }

    private TournamentResultWorkflow.Receipt verifyResult(
            Row c, TournamentMatchResultCommand request, TournamentResultWorkflow.Frame frame,
            VerifiedFrameMatch evidence) {
        verifyStoredFairPlay(c, evidence);
        need(
                c.s("operation").equals("RESULT")
                        && c.n("expected_version") == request.expectedVersion()
                        && c.n("home_score") == request.homeScore()
                        && c.n("away_score") == request.awayScore(),
                "RESULT_COMMAND_CONFLICT");
        var a = selected(c.s("command_id"), "TEAM1");
        var b = selected(c.s("command_id"), "TEAM2");
        need(
                a.equals(request.team1Players()) && b.equals(request.team2Players()),
                "RESULT_ACTUAL_PLAYER_CONFLICT");
        var scope = scope(c);
        need(
                scope.tournament() == frame.tournament()
                        && scope.startCommand().equals(frame.startCommandId())
                        && scope.generation().equals(frame.generationFingerprint())
                        && request.fingerprint(
                                        scope,
                                        (int) c.n("home_fair_play"),
                                        (int) c.n("away_fair_play"))
                                .equals(c.s("request_fingerprint")),
                "RESULT_FINGERPRINT_CONFLICT");
        need(
                digest(json(parse(c.s("evidence_json")))).equals(c.s("evidence_fingerprint")),
                "CORRUPT_RESULT_EVIDENCE");
        var recorded = frame.results().stream().filter(r -> r.matchId() == scope.match()).toList();
        need(
                recorded.size() == 1
                        && recorded.getFirst().home() == scope.firstEntry()
                        && recorded.getFirst().away() == scope.secondEntry()
                        && recorded.getFirst().score().home() == request.homeScore()
                        && recorded.getFirst().score().away() == request.awayScore(),
                "PERSISTED_RESULT_MISMATCH");
        var h =
                rows(
                        "SELECT p.user_id,p.tournament_team_id,p.id FROM match_participants p JOIN tournament_match_participant_links l ON l.participant_id=p.id AND l.match_id=p.match_id AND l.user_id=p.user_id AND l.entry_id=p.tournament_team_id WHERE l.command_id=:c ORDER BY p.user_id",
                        "c",
                        request.commandId());
        if (!ranked(scope.tournament())) {
            verifyUnrankedHistory(c, request, a, b);
            need(h.isEmpty(), "UNRANKED_RATING_HISTORY_FORBIDDEN");
            return receipt(c);
        }
        need(
                h.size() == a.size() + b.size()
                        && new HashSet<>(h.stream().map(x -> x.n("user_id")).toList())
                                .equals(
                                        new HashSet<>(
                                                java.util.stream.Stream.concat(
                                                                a.stream(), b.stream())
                                                        .toList())),
                "CORRUPT_RESULT_HISTORY_LINKS");
        verifyHistory(c, request, a, b);
        return receipt(c);
    }

    boolean ranked(long tournament) {
        long value =
                one("SELECT is_ranked FROM tournaments WHERE id=:t", "t", tournament)
                        .n("is_ranked");
        need(value == 0 || value == 1, "EXPLICIT_TOURNAMENT_MODE_REQUIRED");
        if (value == 0) requireUnranked();
        return value == 1;
    }

    String policy(long tournament) {
        return JpaMatchSeasonCoordinator.policy(ranked(tournament));
    }

    private void requireUnranked() {
        need(
                schema instanceof com.sporthub.config.TournamentUnrankedSchemaVerifier.Ready,
                "V12_VERIFIED_UNRANKED_SCHEMA_REQUIRED");
        requireSchema();
    }

    private void verifyUnrankedHistory(
            Row c, TournamentMatchResultCommand request, List<Long> first, List<Long> second) {
        need(
                rows("SELECT id FROM match_participants WHERE match_id=:m", "m", c.n("match_id"))
                                .isEmpty()
                        && rows(
                                        "SELECT user_id FROM tournament_match_participant_links WHERE command_id=:c",
                                        "c",
                                        c.s("command_id"))
                                .isEmpty(),
                "UNRANKED_RATING_HISTORY_FORBIDDEN");
        Object document = parse(c.s("evidence_json"));
        need(
                document instanceof List<?> p
                        && p.size() == 5
                        && p.get(0).equals("RESULT_EVIDENCE_V2")
                        && p.get(1)
                                .equals(
                                        request.canonical(
                                                scope(c),
                                                (int) c.n("home_fair_play"),
                                                (int) c.n("away_fair_play")))
                        && p.get(2) instanceof List<?> empty
                        && empty.isEmpty(),
                "UNRANKED_ORIGINAL_EVIDENCE_REQUIRED");
        for (var side :
                List.of(
                        Map.entry(first, c.n("team1_entry_id")),
                        Map.entry(second, c.n("team2_entry_id")))) {
            var entry = rosters.entry(side.getValue());
            need(
                    entry.receipt().tournamentId().equals(Long.toString(c.n("tournament_id")))
                            && entry.receipt().sportId().equals(Long.toString(c.n("sport_id")))
                            && entry.receipt().seasonId().equals(Long.toString(c.n("season_id")))
                            && entry.receipt()
                                    .tournamentTeamId()
                                    .equals(Long.toString(side.getValue())),
                    "UNRANKED_ORIGINAL_ROSTER_SCOPE_REQUIRED");
            String label = side.getValue() == c.n("team1_entry_id") ? "TEAM1" : "TEAM2";
            var persisted =
                    rows(
                            "SELECT user_id,entry_id,request_id FROM tournament_match_actual_players WHERE command_id=:c AND side=:s ORDER BY user_id",
                            "c",
                            c.s("command_id"),
                            "s",
                            label);
            need(
                    persisted.size() == side.getKey().size()
                            && persisted.stream()
                                    .map(r -> r.n("user_id"))
                                    .toList()
                                    .equals(side.getKey())
                            && persisted.stream()
                                    .allMatch(
                                            r ->
                                                    r.n("entry_id") == side.getValue()
                                                            && r.n("request_id")
                                                                    == Long.parseLong(
                                                                            entry.receipt()
                                                                                    .requestId())),
                    "UNRANKED_ORIGINAL_SELECTION_REQUIRED");
            for (long user : side.getKey())
                need(
                        entry.players().stream()
                                .anyMatch(
                                        p ->
                                                p.userId() == user
                                                        && !p.ranked()
                                                        && p.rankId() == null
                                                        && p.enrollmentId() == null
                                                        && p.rating() == null
                                                        && p.tier() == null),
                        "UNRANKED_ORIGINAL_PLAYER_REQUIRED");
        }
        if (request.homeScore() == request.awayScore())
            new GroupMatchEvidence(em).verify(c.n("match_id"), c.n("sport_id"), c.n("season_id"));
    }

    private void verifyHistory(
            Row command,
            TournamentMatchResultCommand request,
            List<Long> first,
            List<Long> second) {
        var histories =
                rows(
                        "SELECT * FROM match_participants WHERE match_id=:m ORDER BY user_id",
                        "m",
                        command.n("match_id"));
        need(histories.size() == first.size() + second.size(), "UNLINKED_OR_MISSING_HISTORY");
        var proof = parse(command.s("evidence_json"));
        need(
                proof instanceof List<?> list
                        && list.size() == 5
                        && list.get(0).equals("RESULT_EVIDENCE_V2"),
                "ORIGINAL_BEFORE_EVIDENCE_REQUIRED");
        var document = (List<?>) proof;
        need(
                document.get(1)
                                .equals(
                                        request.canonical(
                                                scope(command),
                                                (int) command.n("home_fair_play"),
                                                (int) command.n("away_fair_play")))
                        && document.get(2) instanceof List<?>,
                "EVIDENCE_COMMAND_MISMATCH");
        Map<Long, List<?>> before = new HashMap<>();
        for (Object fact : (List<?>) document.get(2)) {
            need(fact instanceof List<?> row && row.size() == 8, "INVALID_BEFORE_EVIDENCE");
            var row = (List<?>) fact;
            long user = Long.parseLong(row.get(0).toString());
            need(before.put(user, row) == null, "DUPLICATE_BEFORE_EVIDENCE");
        }
        need(
                before.keySet()
                        .equals(
                                new HashSet<>(
                                        java.util.stream.Stream.concat(
                                                        first.stream(), second.stream())
                                                .toList())),
                "BEFORE_SELECTION_MISMATCH");
        double
                avgA =
                        first.stream()
                                .mapToInt(u -> Integer.parseInt(before.get(u).get(2).toString()))
                                .average()
                                .orElseThrow(),
                avgB =
                        second.stream()
                                .mapToInt(u -> Integer.parseInt(before.get(u).get(2).toString()))
                                .average()
                                .orElseThrow();
        boolean draw = request.homeScore() == request.awayScore(),
                homeWins = request.homeScore() > request.awayScore();
        int deltaA =
                EloPolicy.calculate(
                                avgA,
                                avgB,
                                draw
                                        ? EloPolicy.Outcome.DRAW
                                        : homeWins
                                                ? EloPolicy.Outcome.TEAM_A_WIN
                                                : EloPolicy.Outcome.TEAM_B_WIN)
                        .deltaA();
        int deltaB =
                EloPolicy.calculate(
                                avgB,
                                avgA,
                                draw
                                        ? EloPolicy.Outcome.DRAW
                                        : homeWins
                                                ? EloPolicy.Outcome.TEAM_B_WIN
                                                : EloPolicy.Outcome.TEAM_A_WIN)
                        .deltaA();
        Set<Long> seen = new HashSet<>();
        var elo = new EloService();
        for (var h : histories) {
            long user = h.n("user_id");
            need(before.containsKey(user) && seen.add(user), "HISTORY_SELECTION_MISMATCH");
            boolean home = first.contains(user);
            int old = Integer.parseInt(before.get(user).get(2).toString()),
                    delta = home ? deltaA : deltaB;
            need(
                    h.n("tournament_team_id")
                                    == command.n(home ? "team1_entry_id" : "team2_entry_id")
                            && h.n("rating_before") == old
                            && h.n("rating_change") == delta
                            && h.n("rating_after") == Math.addExact(old, delta)
                            && h.s("result")
                                    .equals(draw ? "DRAW" : home == homeWins ? "WIN" : "LOSS")
                            && h.s("rank_tier_before").equals(elo.tier(old))
                            && h.s("rank_tier_after").equals(elo.tier(old + delta)),
                    "HISTORICAL_SETTLEMENT_CORRUPT");
        }
        if (draw)
            new GroupMatchEvidence(em)
                    .verify(command.n("match_id"), command.n("sport_id"), command.n("season_id"));
    }

    private List<Long> selected(String c, String side) {
        return rows(
                        "SELECT user_id FROM tournament_match_actual_players WHERE command_id=:c AND side=:s ORDER BY user_id",
                        "c",
                        c,
                        "s",
                        side)
                .stream()
                .map(r -> r.n("user_id"))
                .toList();
    }

    private Scope scope(Row c) {
        return new Scope(
                c.n("actor_user_id"),
                c.n("tournament_id"),
                c.n("match_id"),
                (int) c.n("fixture_number"),
                c.n("sport_id"),
                c.n("season_id"),
                c.s("start_command_id"),
                c.s("generation_fingerprint"),
                c.nullable("previous_command_id"),
                c.n("team1_entry_id"),
                c.n("team2_entry_id"));
    }

    private void progress(Prepared p) {
        var current =
                p.projection.fixtures().stream()
                        .filter(f -> f.matchId() == p.scope.match())
                        .findFirst()
                        .orElseThrow();
        for (var q : p.projection.qualifications().entrySet()) {
            var existing =
                    rows(
                            "SELECT entry_id FROM tournament_match_qualifications WHERE tournament_id=:t AND qualifier_number=:q",
                            "t",
                            p.scope.tournament(),
                            "q",
                            q.getKey());
            if (!existing.isEmpty()) {
                need(only(existing).n("entry_id") == q.getValue(), "QUALIFICATION_CONFLICT");
                continue;
            }
            need(current.group() != null, "GROUP_COMPLETION_REQUIRED_FOR_QUALIFICATION");
            update(
                    "INSERT INTO tournament_match_qualifications(tournament_id,qualifier_number,entry_id,result_command_id,standings_fingerprint) VALUES(:t,:q,:e,:c,:h)",
                    "t",
                    p.scope.tournament(),
                    "q",
                    q.getKey(),
                    "e",
                    q.getValue(),
                    "c",
                    p.command.commandId(),
                    "h",
                    digest(json(p.projection.groups())));
        }
        for (var target :
                p.projection.fixtures().stream()
                        .sorted(Comparator.comparingLong(FixtureState::matchId))
                        .toList()) {
            if (target.matchId() == p.scope.match()) continue;
            var old = p.before.occupied().get(target.fixture());
            var wanted = target.participants();
            if (Objects.equals(old.home(), wanted.home())
                    && Objects.equals(old.away(), wanted.away())) continue;
            Match match = em.find(Match.class, target.matchId(), LockModeType.PESSIMISTIC_WRITE);
            need(match != null, "PROGRESSION_TARGET_MISSING");
            em.refresh(match, LockModeType.PESSIMISTIC_WRITE);
            need(
                    Set.of("CREATED", "SCHEDULED").contains(match.getStatus())
                            && Objects.equals(id(match.getTeam1TournamentTeam()), old.home())
                            && Objects.equals(id(match.getTeam2TournamentTeam()), old.away()),
                    "OCCUPIED_OR_STARTED_TARGET");
            assign(p, target, old);
        }
    }

    private Row assignmentState(Prepared p, FixtureState target) {
        var existing =
                rows(
                        "SELECT * FROM tournament_match_states WHERE match_id=:m FOR UPDATE",
                        "m",
                        target.matchId());
        if (!existing.isEmpty()) return only(existing);
        need(
                p.before.tournament() == p.scope.tournament()
                        && p.before.startCommandId().equals(p.scope.startCommand())
                        && p.before.generationFingerprint().equals(p.scope.generation())
                        && Objects.equals(
                                p.before.matchIds().get(target.fixture()), target.matchId()),
                "ORIGINAL_PROGRESSION_FIXTURE_REQUIRED");
        var physical = one("SELECT * FROM matches WHERE id=:m FOR UPDATE", "m", target.matchId());
        need(
                physical.n("tournament_id") == p.scope.tournament(),
                "PROGRESSION_TARGET_SCOPE_MISMATCH");
        requirePristineUnadmitted(physical);
        need(
                rows(
                                        "SELECT command_id FROM tournament_match_commands WHERE match_id=:m",
                                        "m",
                                        target.matchId())
                                .isEmpty()
                        && rows(
                                        "SELECT id FROM match_participants WHERE match_id=:m",
                                        "m",
                                        target.matchId())
                                .isEmpty()
                        && rows(
                                        "SELECT command_id FROM tournament_fair_play_reports WHERE match_id=:m",
                                        "m",
                                        target.matchId())
                                .isEmpty(),
                "UNADMITTED_MATCH_HAS_HISTORY");
        update(
                "INSERT INTO tournament_match_states(match_id,tournament_id,fixture_number,sport_id,season_id,start_command_id,generation_fingerprint,version,last_command_id) VALUES(:m,:t,:f,:sport,:season,:start,:gen,1,NULL)",
                "m",
                target.matchId(),
                "t",
                p.scope.tournament(),
                "f",
                target.fixture(),
                "sport",
                p.scope.sport(),
                "season",
                p.scope.season(),
                "start",
                p.scope.startCommand(),
                "gen",
                p.scope.generation());
        return one(
                "SELECT * FROM tournament_match_states WHERE match_id=:m FOR UPDATE",
                "m",
                target.matchId());
    }

    private void assign(Prepared p, FixtureState target, Pair old) {
        var state = assignmentState(p, target);
        String command = UUID.randomUUID().toString();
        long version = state.n("version");
        var wanted = target.participants();
        var fields =
                Arrays.asList(
                        PROTOCOL,
                        "ASSIGN",
                        command,
                        Long.toString(p.scope.actor()),
                        Long.toString(p.scope.tournament()),
                        Long.toString(target.matchId()),
                        Integer.toString(target.fixture()),
                        Long.toString(p.scope.sport()),
                        Long.toString(p.scope.season()),
                        p.scope.startCommand(),
                        p.scope.generation(),
                        Long.toString(version),
                        state.nullable("last_command_id"),
                        p.command.commandId(),
                        str(wanted.home()),
                        str(wanted.away()),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        List.of(),
                        List.of());
        String canonical = json(fields),
                proof = json(List.of("ASSIGN_EVIDENCE_V2", canonical, p.command.commandId()));
        String fingerprint = digest(canonical);
        update(
                "INSERT INTO tournament_match_commands(command_id,protocol,operation,match_id,tournament_id,fixture_number,sport_id,season_id,start_command_id,generation_fingerprint,actor_user_id,expected_version,resulting_version,previous_command_id,parent_result_command_id,request_fingerprint,evidence_fingerprint,team1_entry_id,team2_entry_id,evidence_json,occurred_at) VALUES(:id,:protocol,'ASSIGN',:m,:t,:f,:sport,:season,:start,:gen,:actor,:v,:next,:previous,:parent,:hash,:proofHash,:a,:b,CAST(:proof AS JSON),:at)",
                "id",
                command,
                "protocol",
                PROTOCOL,
                "m",
                target.matchId(),
                "t",
                p.scope.tournament(),
                "f",
                target.fixture(),
                "sport",
                p.scope.sport(),
                "season",
                p.scope.season(),
                "start",
                p.scope.startCommand(),
                "gen",
                p.scope.generation(),
                "actor",
                p.scope.actor(),
                "v",
                version,
                "next",
                Math.addExact(version, 1),
                "previous",
                state.nullable("last_command_id"),
                "parent",
                p.command.commandId(),
                "hash",
                fingerprint,
                "proofHash",
                digest(proof),
                "a",
                wanted.home(),
                "b",
                wanted.away(),
                "proof",
                proof,
                "at",
                java.sql.Timestamp.from(p.occurred));
        for (String slot : List.of("TEAM1", "TEAM2")) {
            Long was = slot.equals("TEAM1") ? old.home() : old.away(),
                    next = slot.equals("TEAM1") ? wanted.home() : wanted.away();
            if (Objects.equals(was, next)) continue;
            need(was == null && next != null, "OCCUPIED_SLOT_CONFLICT");
            update(
                    "INSERT INTO tournament_match_progressions(tournament_id,destination_fixture,slot,entry_id,source_result_command_id,assignment_command_id) VALUES(:t,:f,:s,:e,:c,:a)",
                    "t",
                    p.scope.tournament(),
                    "f",
                    target.fixture(),
                    "s",
                    slot,
                    "e",
                    next,
                    "c",
                    p.command.commandId(),
                    "a",
                    command);
        }
        update(
                "UPDATE matches SET tournament_team1_id=:a,tournament_team2_id=:b WHERE id=:m",
                "a",
                wanted.home(),
                "b",
                wanted.away(),
                "m",
                target.matchId());
        var managed = em.find(Match.class, target.matchId());
        em.refresh(managed, LockModeType.PESSIMISTIC_WRITE);
        update(
                "UPDATE tournament_match_states SET version=:next,last_command_id=:c WHERE match_id=:m AND version=:v",
                "next",
                version + 1,
                "c",
                command,
                "m",
                target.matchId(),
                "v",
                version);
        persistReceipt(
                command,
                p.scope.tournament(),
                target.matchId(),
                p.scope.startCommand(),
                p.scope.generation(),
                version + 1,
                fingerprint);
        receipt(one("SELECT * FROM tournament_match_commands WHERE command_id=:c", "c", command));
    }

    private Long id(com.sporthub.entity.TournamentTeam e) {
        return e == null ? null : e.getId();
    }

    private String str(Long n) {
        return n == null ? null : n.toString();
    }

    record StartProof(
            TournamentStartWriter.Result receipt, TournamentStartPlan.Plan plan, Row header) {}

    StartProof startProof(long tournament) {
        var h =
                one(
                        "SELECT s.*,CAST(r.receipt_json AS CHAR CHARACTER SET utf8mb4) AS receipt_json FROM tournament_starts s JOIN tournament_start_receipts r ON r.tournament_id=s.tournament_id AND r.command_id=s.command_id WHERE s.tournament_id=:t",
                        "t",
                        tournament);
        var original = decode(h.s("receipt_json"), TournamentStartWriter.Result.class);
        need(
                h.s("capture_state").equals("FROZEN")
                        && h.s("protocol").equals(TournamentStartWriter.PROTOCOL)
                        && h.s("algorithm").equals(TournamentStartPlan.ALGORITHM)
                        && original.protocol().equals(TournamentStartWriter.PROTOCOL)
                        && original.commandId().equals(h.s("command_id"))
                        && original.tournamentId().equals(Long.toString(tournament))
                        && original.generationFingerprint().equals(h.s("generation_fingerprint"))
                        && original.fingerprint().equals(h.s("request_fingerprint")),
                "ORIGINAL_START_RECEIPT_REQUIRED");
        need(
                SeasonRegistrationProtocol.digest(
                                        List.of(
                                                TournamentStartWriter.PROTOCOL,
                                                h.s("command_id"),
                                                h.n("actor_user_id"),
                                                tournament,
                                                h.n("expected_version")))
                                .equals(original.fingerprint())
                        && h.n("resulting_version") == h.n("expected_version") + 1
                        && original.version().equals(Long.toString(h.n("resulting_version"))),
                "START_COMMAND_DIGEST_MISMATCH");
        var plan =
                TournamentStartPlan.create(
                        original.entrants().stream()
                                .map(
                                        e ->
                                                new TournamentStartPlan.Entry(
                                                        Long.parseLong(e.entryId()),
                                                        e.seed(),
                                                        e.drawLot(),
                                                        e.rosterFingerprint(),
                                                        e.materializationCommandId()))
                                .toList(),
                        original.options());
        need(
                TournamentResultEngine.generationFingerprint(plan)
                                .equals(original.generationFingerprint())
                        && plan.qualifiers().equals(original.qualifiers()),
                "CORRUPT_START_GENERATION");
        need(
                original.startedAt().equals(time(h, "started_at")),
                "ORIGINAL_START_TIME_MISMATCH:receipt="
                        + original.startedAt()
                        + ":jdbc="
                        + time(h, "started_at"));
        need(h.n("structure_version") == 1, "ORIGINAL_STRUCTURE_VERSION_MISMATCH");
        var binding =
                one(
                        "SELECT t.sport_id,t.is_ranked,b.season_id FROM tournaments t JOIN tournament_season_bindings b ON b.tournament_id=t.id AND b.sport_id=t.sport_id WHERE t.id=:t",
                        "t",
                        tournament);
        need(
                binding.n("sport_id") == h.n("sport_id")
                        && binding.n("season_id") == h.n("season_id")
                        && (binding.n("is_ranked") == 1 || binding.n("is_ranked") == 0),
                "ORIGINAL_TOURNAMENT_BINDING_MISMATCH");
        if (binding.n("is_ranked") == 0) requireUnranked();
        verifyStructure(tournament, original, plan, h);
        return new StartProof(original, plan, h);
    }

    private TournamentResultWorkflow.Frame frame(long tournament) {
        return frame(tournament, startProof(tournament));
    }

    private TournamentResultWorkflow.Frame frame(long tournament, StartProof verified) {
        var original = verified.receipt();
        var plan = verified.plan();
        var h = verified.header();
        Map<Integer, Long> identities = new LinkedHashMap<>();
        Map<Integer, Pair> occupied = new LinkedHashMap<>();
        Map<Integer, Long> versions = new LinkedHashMap<>();
        Map<Integer, String> statuses = new LinkedHashMap<>(), last = new LinkedHashMap<>();
        var completed = new ArrayList<Completed>();
        Map<Integer, VerifiedFrameMatch> verifiedMatches = new HashMap<>();
        var recordable = new HashSet<Integer>();
        for (var f : original.fixtures()) {
            long match = Long.parseLong(f.id());
            var m =
                    one(
                            "SELECT * FROM matches WHERE id=:m AND tournament_id=:t",
                            "m",
                            match,
                            "t",
                            tournament);
            need(
                    m.n("round_id")
                                    == Long.parseLong(
                                            original.rounds().stream()
                                                    .filter(r -> r.number() == f.round())
                                                    .findFirst()
                                                    .orElseThrow()
                                                    .id())
                            && m.n("match_number") == f.matchNumber(),
                    "START_MATCH_IDENTITY_MISMATCH");
            if (m.data.get("actual_start_at") != null)
                need(
                        !time(m, "actual_start_at").isBefore(original.startedAt())
                                && m.n("rank_season_id") == h.n("season_id")
                                && m.n("start_version") > 1
                                && policy(tournament).equals(m.s("policy_id")),
                        "MATCH_START_PROVENANCE_MISMATCH");
            var admitted =
                    rows("SELECT * FROM tournament_match_states WHERE match_id=:m", "m", match);
            if (admitted.isEmpty()) {
                requirePristineUnadmitted(m);
                need(
                        rows(
                                                "SELECT command_id FROM tournament_match_commands WHERE match_id=:m",
                                                "m",
                                                match)
                                        .isEmpty()
                                && rows(
                                                "SELECT id FROM match_participants WHERE match_id=:m",
                                                "m",
                                                match)
                                        .isEmpty()
                                && rows(
                                                "SELECT command_id FROM tournament_fair_play_reports WHERE match_id=:m",
                                                "m",
                                                match)
                                        .isEmpty(),
                        "UNADMITTED_MATCH_HAS_HISTORY");

                identities.put(f.number(), match);
                occupied.put(
                        f.number(),
                        new Pair(m.num("tournament_team1_id"), m.num("tournament_team2_id")));
                versions.put(f.number(), 1L);
                statuses.put(f.number(), "CREATED");
                continue;
            }
            var state = only(admitted);
            need(
                    state.n("tournament_id") == tournament
                            && state.n("fixture_number") == f.number()
                            && state.n("sport_id") == h.n("sport_id")
                            && state.n("season_id") == h.n("season_id")
                            && state.s("start_command_id").equals(original.commandId())
                            && state.s("generation_fingerprint")
                                    .equals(original.generationFingerprint()),
                    "RESULT_STATE_SCOPE_MISMATCH");
            need(verifyChain(state).equals(m.s("status")), "PHYSICAL_MATCH_LEDGER_STATUS_MISMATCH");
            identities.put(f.number(), match);
            occupied.put(
                    f.number(),
                    new Pair(m.num("tournament_team1_id"), m.num("tournament_team2_id")));
            versions.put(f.number(), state.n("version"));
            statuses.put(f.number(), m.s("status"));
            if (state.nullable("last_command_id") != null)
                last.put(f.number(), state.s("last_command_id"));
            if (m.s("status").equals("COMPLETED")) {
                var command =
                        one(
                                "SELECT * FROM tournament_match_commands WHERE command_id=:c AND operation='RESULT'",
                                "c",
                                state.s("last_command_id"));
                receipt(command);
                need(
                        command.n("home_score") == m.n("team1_score")
                                && command.n("away_score") == m.n("team2_score")
                                && Objects.equals(
                                        command.num("winner_entry_id"),
                                        m.num("winner_tournament_team_id"))
                                && (ranked(tournament)
                                        ? m.num("result_sequence") != null
                                                && m.nullable("rating_processed_at") != null
                                        : m.num("result_sequence") == null
                                                && m.nullable("rating_processed_at") == null)
                                && m.n("rank_season_id") == h.n("season_id")
                                && policy(tournament).equals(m.s("policy_id")),
                        "MATCH_RESULT_PROVENANCE_MISMATCH");
                verifiedMatches.put(f.number(), new VerifiedFrameMatch(verified, state, m, command));
                completed.add(
                        new Completed(
                                f.number(),
                                match,
                                m.n("tournament_team1_id"),
                                m.n("tournament_team2_id"),
                                new TournamentPlanner.Score(
                                        (int) m.n("team1_score"),
                                        (int) m.n("team2_score"),
                                        (int) command.n("home_fair_play"),
                                        (int) command.n("away_fair_play"))));
            } else if (m.s("status").equals("IN_PROGRESS")) recordable.add(f.number());
        }
        var projection = TournamentResultEngine.evaluate(plan, identities, completed, occupied);
        verifyEffects(tournament, plan, projection, occupied);
        var result =
                new TournamentResultWorkflow.Frame(
                        tournament,
                        original.commandId(),
                        original.generationFingerprint(),
                        plan,
                        identities,
                        List.copyOf(completed),
                        occupied,
                        versions,
                        statuses,
                        last,
                        recordable);
        for (var c : completed) {
            var evidence = verifiedMatches.get(c.fixture());
            var cmd = evidence.lastCommand;
            verifyResult(
                    cmd,
                    new TournamentMatchResultCommand(
                            cmd.s("command_id"),
                            cmd.n("expected_version"),
                            (int) cmd.n("home_score"),
                            (int) cmd.n("away_score"),
                            selected(cmd.s("command_id"), "TEAM1"),
                            selected(cmd.s("command_id"), "TEAM2")),
                    result, evidence);
        }
        return result;
    }

    record CompetitionSnapshot(TournamentResultWorkflow.Frame frame, StartProof proof) {}

    CompetitionSnapshot competitionSnapshot(long tournament) {
        CompetitionReadSnapshot.require(em, manager);
        requireVerifiedStorage();
        var proof = startProof(tournament);
        return new CompetitionSnapshot(frame(tournament, proof), proof);
    }

    static void requirePristineUnadmitted(Row m) {
        need("CREATED".equals(m.s("status")), "UNADMITTED_MATCH_NOT_PRISTINE");
        for (String key :
                List.of(
                        "court_id",
                        "scheduled_start_at",
                        "scheduled_end_at",
                        "actual_start_at",
                        "actual_end_at",
                        "rank_season_id",
                        "start_version",
                        "policy_id",
                        "result_sequence",
                        "result_recorded_at",
                        "result_recorded_by",
                        "rating_processed_at",
                        "team1_score",
                        "team2_score",
                        "winner_tournament_team_id"))
            need(m.nullable(key) == null, "UNADMITTED_MATCH_NOT_PRISTINE");
    }

    private void verifyStructure(
            long tournament,
            TournamentStartWriter.Result r,
            TournamentStartPlan.Plan plan,
            Row header) {
        var entries =
                rows(
                                "SELECT * FROM tournament_start_entrants WHERE tournament_id=:t ORDER BY seed_number,entry_id",
                                "t",
                                tournament)
                        .stream()
                        .map(
                                e ->
                                        new TournamentStartWriter.EntrantRow(
                                                Long.toString(e.n("entry_id")),
                                                (int) e.n("seed_number"),
                                                (int) e.n("draw_lot"),
                                                e.s("roster_fingerprint"),
                                                e.s("materialization_command_id")))
                        .toList();
        need(
                entries.equals(r.entrants()) && entries.size() == header.n("entrant_count"),
                "START_ENTRANTS_CHANGED");
        for (var e : entries) {
            var proof = rosters.entry(Long.parseLong(e.entryId()));
            need(
                    proof.receipt().rosterFingerprint().equals(e.rosterFingerprint())
                            && proof.receipt().commandId().equals(e.materializationCommandId())
                            && proof.receipt().tournamentId().equals(Long.toString(tournament))
                            && proof.receipt().sportId().equals(Long.toString(header.n("sport_id")))
                            && proof.receipt()
                                    .seasonId()
                                    .equals(Long.toString(header.n("season_id"))),
                    "ORIGINAL_ROSTER_RECEIPT_MISMATCH");
        }
        need(
                plan.groups().stream()
                        .map(
                                g ->
                                        new TournamentStartWriter.GroupRow(
                                                g.number(),
                                                g.name(),
                                                g.entries().stream()
                                                        .map(Object::toString)
                                                        .toList()))
                        .toList()
                        .equals(r.groups()),
                "ORIGINAL_GROUPS_CHANGED");
        var groups =
                rows(
                        "SELECT * FROM tournament_start_groups WHERE tournament_id=:t ORDER BY group_number",
                        "t",
                        tournament);
        need(
                groups.size() == plan.groups().size() && groups.size() == header.n("group_count"),
                "GROUP_INVENTORY_CHANGED");
        for (var g : plan.groups()) {
            var row = only(groups.stream().filter(x -> x.n("group_number") == g.number()).toList());
            need(row.s("name").equals(g.name()), "GROUP_IDENTITY_CHANGED");
            need(
                    rows(
                                    "SELECT entry_id FROM tournament_start_group_members WHERE tournament_id=:t AND group_number=:g ORDER BY entry_id",
                                    "t",
                                    tournament,
                                    "g",
                                    g.number())
                            .stream()
                            .map(x -> x.n("entry_id"))
                            .toList()
                            .equals(g.entries().stream().sorted().toList()),
                    "GROUP_MEMBERS_CHANGED");
        }
        var rounds =
                rows(
                        "SELECT * FROM tournament_start_rounds WHERE tournament_id=:t ORDER BY round_number",
                        "t",
                        tournament);
        need(
                rounds.size() == r.rounds().size() && rounds.size() == header.n("round_count"),
                "ROUND_INVENTORY_CHANGED");
        for (var round : r.rounds()) {
            var actual =
                    only(
                            rounds.stream()
                                    .filter(x -> x.n("round_number") == round.number())
                                    .toList());
            need(actual.n("round_id") == Long.parseLong(round.id()), "ROUND_IDENTITY_CHANGED");
        }
        var qualifiers =
                rows(
                        "SELECT * FROM tournament_start_qualifiers WHERE tournament_id=:t ORDER BY qualifier_number",
                        "t",
                        tournament);
        need(
                qualifiers.size() == plan.qualifiers().size()
                        && qualifiers.size() == header.n("qualifier_count"),
                "QUALIFIER_INVENTORY_CHANGED");
        for (var q : plan.qualifiers()) {
            var actual =
                    only(
                            qualifiers.stream()
                                    .filter(x -> x.n("qualifier_number") == q.number())
                                    .toList());
            need(
                    actual.s("kind").equals(q.kind())
                            && Objects.equals(
                                    actual.num("group_number"),
                                    q.group() == null ? null : q.group().longValue())
                            && Objects.equals(
                                    actual.num("placement"),
                                    q.placement() == null ? null : q.placement().longValue())
                            && Objects.equals(
                                    actual.num("algorithm_slot"),
                                    q.algorithmSlot() == null
                                            ? null
                                            : q.algorithmSlot().longValue()),
                    "QUALIFIER_IDENTITY_CHANGED");
        }
        var fixtures =
                rows(
                        "SELECT * FROM tournament_start_fixtures WHERE tournament_id=:t ORDER BY fixture_number",
                        "t",
                        tournament);
        need(
                fixtures.size() == r.fixtures().size()
                        && fixtures.size() == plan.fixtures().size()
                        && fixtures.size() == header.n("fixture_count"),
                "FIXTURE_INVENTORY_CHANGED");
        need(
                rows(
                                                "SELECT * FROM tournament_start_sources WHERE tournament_id=:t ORDER BY fixture_number,slot",
                                                "t",
                                                tournament)
                                        .size()
                                == 2 * fixtures.size()
                        && r.sources().size() == 2 * fixtures.size(),
                "SOURCE_INVENTORY_CHANGED");
        for (var f : plan.fixtures()) {
            var stored =
                    only(
                            fixtures.stream()
                                    .filter(x -> x.n("fixture_number") == f.number())
                                    .toList());
            var originals = r.fixtures().stream().filter(x -> x.number() == f.number()).toList();
            need(originals.size() == 1, "DUPLICATE_RECEIPT_FIXTURE");
            var original = originals.getFirst();
            need(
                    original.round() == f.round()
                            && original.matchNumber() == f.matchNumber()
                            && Objects.equals(original.group(), f.group())
                            && original.thirdPlace() == f.thirdPlace()
                            && stored.n("match_id") == Long.parseLong(original.id())
                            && stored.n("round_number") == f.round()
                            && stored.n("match_number") == f.matchNumber()
                            && Objects.equals(
                                    stored.num("group_number"),
                                    f.group() == null ? null : f.group().longValue())
                            && stored.n("third_place") == (f.thirdPlace() ? 1 : 0)
                            && stored.s("stage").equals(f.group() == null ? "KNOCKOUT" : "GROUP"),
                    "FIXTURE_SCOPE_CHANGED");
            var sources =
                    rows(
                            "SELECT * FROM tournament_start_sources WHERE tournament_id=:t AND fixture_number=:f ORDER BY slot",
                            "t",
                            tournament,
                            "f",
                            f.number());
            need(sources.size() == 2, "SOURCE_INVENTORY_CHANGED");
            for (int side = 0; side < 2; side++) {
                var source = side == 0 ? f.home() : f.away();
                String slot = side == 0 ? "TEAM1" : "TEAM2";
                var x = only(sources.stream().filter(z -> z.s("slot").equals(slot)).toList());
                var rs =
                        r.sources().stream()
                                .filter(z -> z.fixture() == f.number() && z.slot().equals(slot))
                                .toList();
                need(rs.size() == 1, "RECEIPT_SOURCE_MISSING");
                var declared = rs.getFirst();
                Long entry = source.kind().equals("Entrant") ? source.reference() : null,
                        parent =
                                Set.of("Winner", "Loser").contains(source.kind())
                                        ? source.reference()
                                        : null,
                        qualification =
                                source.kind().equals("Qualification") ? source.reference() : null;
                need(
                        x.s("kind").equals(source.kind())
                                && Objects.equals(x.num("entry_id"), entry)
                                && Objects.equals(x.num("source_fixture"), parent)
                                && Objects.equals(x.num("qualifier_number"), qualification)
                                && declared.kind().equals(source.kind())
                                && Objects.equals(declared.entryId(), str(entry))
                                && Objects.equals(
                                        declared.sourceFixture(),
                                        parent == null ? null : Math.toIntExact(parent))
                                && Objects.equals(
                                        declared.qualifier(),
                                        qualification == null
                                                ? null
                                                : Math.toIntExact(qualification)),
                        "SOURCE_TOPOLOGY_CHANGED");
            }
            var physical =
                    one(
                            "SELECT next_match_id,next_match_slot FROM matches WHERE id=:m",
                            "m",
                            Long.parseLong(original.id()));
            var next =
                    r.sources().stream()
                            .filter(
                                    x ->
                                            x.kind().equals("Winner")
                                                    && Objects.equals(
                                                            x.sourceFixture(), f.number()))
                            .toList();
            need(next.size() <= 1, "DUPLICATE_WINNER_DESTINATION");
            if (next.isEmpty())
                need(
                        physical.num("next_match_id") == null
                                && physical.nullable("next_match_slot") == null,
                        "UNEXPECTED_NEXT_LINK");
            else {
                var destination =
                        r.fixtures().stream()
                                .filter(x -> x.number() == next.getFirst().fixture())
                                .findFirst()
                                .orElseThrow();
                need(
                        Objects.equals(
                                        physical.num("next_match_id"),
                                        Long.parseLong(destination.id()))
                                && Objects.equals(
                                        physical.nullable("next_match_slot"),
                                        next.getFirst().slot()),
                        "NEXT_LINK_CHANGED");
            }
        }
    }

    private void verifyEffects(
            long tournament,
            TournamentStartPlan.Plan plan,
            Projection projection,
            Map<Integer, Pair> occupied) {
        var effects =
                rows(
                        "SELECT * FROM tournament_match_progressions WHERE tournament_id=:t ORDER BY destination_fixture,slot",
                        "t",
                        tournament);
        int expected = 0;
        for (var fixture : projection.fixtures()) {
            need(
                    fixture.participants().equals(occupied.get(fixture.fixture())),
                    "MISSING_DURABLE_SLOT_ASSIGNMENT");
            var original =
                    plan.fixtures().stream()
                            .filter(x -> x.number() == fixture.fixture())
                            .findFirst()
                            .orElseThrow();
            for (String slot : List.of("TEAM1", "TEAM2")) {
                var source = slot.equals("TEAM1") ? original.home() : original.away();
                Long entry =
                        slot.equals("TEAM1")
                                ? fixture.participants().home()
                                : fixture.participants().away();
                if (source.kind().equals("Entrant") || entry == null) continue;
                expected++;
                var e =
                        only(
                                effects.stream()
                                        .filter(
                                                x ->
                                                        x.n("destination_fixture")
                                                                        == fixture.fixture()
                                                                && x.s("slot").equals(slot))
                                        .toList());
                need(e.n("entry_id") == entry, "CORRUPT_PROGRESSION_ENTRY");
                var parent =
                        one(
                                "SELECT * FROM tournament_match_commands WHERE command_id=:c AND operation='RESULT'",
                                "c",
                                e.s("source_result_command_id"));
                var assignment =
                        one(
                                "SELECT * FROM tournament_match_commands WHERE command_id=:c AND operation='ASSIGN'",
                                "c",
                                e.s("assignment_command_id"));
                need(
                        parent.n("tournament_id") == tournament
                                && assignment.n("tournament_id") == tournament
                                && assignment.n("match_id") == fixture.matchId()
                                && assignment
                                        .s("parent_result_command_id")
                                        .equals(parent.s("command_id"))
                                && parent.s("generation_fingerprint")
                                        .equals(assignment.s("generation_fingerprint")),
                        "CORRUPT_EFFECT_COMMAND_SCOPE");
                receipt(parent);
                receipt(assignment);
                if (Set.of("Winner", "Loser").contains(source.kind()))
                    need(parent.n("fixture_number") == source.reference(), "FOREIGN_RESULT_SOURCE");
            }
        }
        need(effects.size() == expected, "EXTRA_OR_MISSING_PROGRESSION_EFFECT");
        var qualifications =
                rows(
                        "SELECT * FROM tournament_match_qualifications WHERE tournament_id=:t ORDER BY qualifier_number",
                        "t",
                        tournament);
        need(
                qualifications.size() == projection.qualifications().size(),
                "QUALIFICATION_EFFECT_COUNT_MISMATCH");
        for (var q : qualifications)
            need(
                    Objects.equals(
                                    projection.qualifications().get((int) q.n("qualifier_number")),
                                    q.n("entry_id"))
                            && q.s("standings_fingerprint")
                                    .equals(digest(json(projection.groups()))),
                    "QUALIFICATION_PROJECTION_MISMATCH");
    }

    String verifyChain(Row state) {
        var commands =
                rows(
                        "SELECT * FROM tournament_match_commands WHERE match_id=:m ORDER BY resulting_version",
                        "m",
                        state.n("match_id"));
        long expected = 1;
        String previous = null, status = "CREATED";
        for (var c : commands) {
            need(
                    c.n("expected_version") == expected
                            && c.n("resulting_version") == expected + 1
                            && Objects.equals(c.nullable("previous_command_id"), previous)
                            && c.n("tournament_id") == state.n("tournament_id")
                            && c.n("sport_id") == state.n("sport_id")
                            && c.n("season_id") == state.n("season_id")
                            && c.s("start_command_id").equals(state.s("start_command_id"))
                            && c.s("generation_fingerprint")
                                    .equals(state.s("generation_fingerprint")),
                    "CORRUPT_OR_ORPHAN_COMMAND_CHAIN");
            receipt(c);
            need(
                    digest(json(parse(c.s("evidence_json")))).equals(c.s("evidence_fingerprint")),
                    "CORRUPT_COMMAND_EVIDENCE");
            need(
                    commandFingerprint(c).equals(c.s("request_fingerprint")),
                    "CORRUPT_COMMAND_FINGERPRINT");
            switch (c.s("operation")) {
                case "SCHEDULE" -> {
                    need(
                            Set.of("CREATED", "SCHEDULED").contains(status),
                            "INVALID_SCHEDULE_HISTORY");
                    status = "SCHEDULED";
                }
                case "START" -> {
                    need(status.equals("SCHEDULED"), "INVALID_START_HISTORY");
                    status = "IN_PROGRESS";
                }
                case "RESULT" -> {
                    need(status.equals("IN_PROGRESS"), "DUPLICATE_RESULT_HISTORY");
                    status = "COMPLETED";
                }
                case "ASSIGN" ->
                        need(
                                Set.of("CREATED", "SCHEDULED").contains(status),
                                "INVALID_ASSIGNMENT_HISTORY");
                default -> throw new ConflictException("UNKNOWN_MATCH_COMMAND");
            }
            expected++;
            previous = c.s("command_id");
        }
        need(
                state.n("version") == expected
                        && Objects.equals(state.nullable("last_command_id"), previous),
                "STATE_COMMAND_CHAIN_MISMATCH");
        return status;
    }

    String commandFingerprint(Row c) {
        List<String> a =
                c.s("operation").equals("RESULT")
                        ? selected(c.s("command_id"), "TEAM1").stream()
                                .map(Object::toString)
                                .toList()
                        : List.of();
        List<String> b =
                c.s("operation").equals("RESULT")
                        ? selected(c.s("command_id"), "TEAM2").stream()
                                .map(Object::toString)
                                .toList()
                        : List.of();
        return digest(
                json(
                        Arrays.asList(
                                PROTOCOL,
                                c.s("operation"),
                                c.s("command_id"),
                                c.s("actor_user_id"),
                                c.s("tournament_id"),
                                c.s("match_id"),
                                c.s("fixture_number"),
                                c.s("sport_id"),
                                c.s("season_id"),
                                c.s("start_command_id"),
                                c.s("generation_fingerprint"),
                                c.s("expected_version"),
                                c.nullable("previous_command_id"),
                                c.nullable("parent_result_command_id"),
                                c.nullable("team1_entry_id"),
                                c.nullable("team2_entry_id"),
                                c.nullable("home_score"),
                                c.nullable("away_score"),
                                c.nullable("home_fair_play"),
                                c.nullable("away_fair_play"),
                                c.nullable("court_id"),
                                utc(c, "scheduled_start_at"),
                                utc(c, "scheduled_end_at"),
                                a,
                                b)));
    }

    private Instant time(Row row, String key) {
        Object value = row.data.get(key);
        if (value instanceof java.sql.Timestamp t) return t.toInstant();
        if (value instanceof LocalDateTime t) return t.toInstant(ZoneOffset.UTC);
        if (value instanceof Instant t) return t;
        if (value instanceof String t)
            return LocalDateTime.parse(t.replace(' ', 'T')).toInstant(ZoneOffset.UTC);
        throw new ConflictException("UTC_MICROSECOND_EVIDENCE_REQUIRED");
    }

    String utc(Row row, String key) {
        Object v = row.data.get(key);
        if (v == null) return null;
        return new java.time.format.DateTimeFormatterBuilder()
                .appendInstant(6)
                .toFormatter()
                .format(time(row, key));
    }

    List<Row> rows(String sql, Object... params) {
        Query q = em.createNativeQuery(sql, Tuple.class);
        for (int i = 0; i < params.length; i += 2)
            q.setParameter((String) params[i], params[i + 1]);
        @SuppressWarnings("unchecked")
        List<Tuple> values = q.getResultList();
        return values.stream()
                .map(
                        t -> {
                            var data = new HashMap<String, Object>();
                            for (var e : t.getElements())
                                data.put(e.getAlias().toLowerCase(Locale.ROOT), t.get(e));
                            return new Row(data);
                        })
                .toList();
    }

    Row one(String sql, Object... params) {
        return only(rows(sql, params));
    }

    private static Row only(List<Row> rows) {
        need(rows.size() == 1, "EXACT_PERSISTED_EVIDENCE_REQUIRED");
        return rows.getFirst();
    }

    void update(String sql, Object... params) {
        Query q = em.createNativeQuery(sql);
        for (int i = 0; i < params.length; i += 2)
            q.setParameter((String) params[i], params[i + 1]);
        need(q.executeUpdate() == 1, "PERSISTENCE_WRITE_COUNT_MISMATCH");
    }

    record Row(Map<String, Object> data) {
        String s(String k) {
            Object v = data.get(k);
            need(v != null, "MISSING_" + k);
            return v instanceof byte[] b
                    ? new String(b, java.nio.charset.StandardCharsets.UTF_8)
                    : v.toString();
        }

        String nullable(String k) {
            return data.get(k) == null ? null : s(k);
        }

        Long num(String k) {
            return data.get(k) == null ? null : n(k);
        }

        long n(String k) {
            Object v = data.get(k);
            if (v instanceof Boolean b) return b ? 1 : 0;
            try {
                if (v instanceof java.math.BigDecimal b) return b.longValueExact();
                if (v instanceof java.math.BigInteger b) return b.longValueExact();
                if (v instanceof Byte
                        || v instanceof Short
                        || v instanceof Integer
                        || v instanceof Long) return ((Number) v).longValue();
            } catch (ArithmeticException ignored) {
            }
            throw new ConflictException("INVALID_INTEGER_" + k);
        }
    }

    String encode(Object o) {
        try {
            return mapper.writeValueAsString(o);
        } catch (Exception bad) {
            throw new ConflictException("RESULT_ENCODING_FAILED");
        }
    }

    private <T> T decode(String s, Class<T> type) {
        try {
            return mapper.readValue(s, type);
        } catch (Exception bad) {
            throw new ConflictException("CORRUPT_PERSISTED_RESULT_JSON");
        }
    }

    private Object parse(String value) {
        return decode(value, Object.class);
    }

    private static void need(boolean yes, String message) {
        if (!yes) throw new ConflictException(message);
    }
}
