package com.sporthub.service;

import com.sporthub.entity.Match;
import com.sporthub.dto.request.MatchScheduleRequest;
import com.sporthub.domain.tournament.TournamentMatchResultCommand;
import com.sporthub.exception.ConflictException;
import com.sporthubrank.persistence.*;
import jakarta.persistence.*;
import java.time.*;
import java.time.format.DateTimeFormatterBuilder;
import java.util.*;
import static com.sporthub.domain.tournament.TournamentMatchResultCommand.*;

public final class JpaTournamentMatchLifecycle {
    public record Command(
            String commandId, long expectedVersion, Long courtId, Instant start, Instant end) {
        public Command {
            UUID u;
            try {
                u = UUID.fromString(commandId);
            } catch (Exception bad) {
                throw new IllegalArgumentException("CANONICAL_UUID_V4_REQUIRED");
            }
            if (!u.toString().equals(commandId)
                    || u.version() != 4
                    || u.variant() != 2
                    || expectedVersion <= 0
                    || expectedVersion == Long.MAX_VALUE)
                throw new IllegalArgumentException("INVALID_LIFECYCLE_COMMAND");
            if (courtId == null) {
                if (start != null || end != null)
                    throw new IllegalArgumentException("START_HAS_NO_CLIENT_TIME");
            } else if (courtId <= 0
                    || start == null
                    || end == null
                    || !end.isAfter(start)
                    || start.getNano() % 1000 != 0
                    || end.getNano() % 1000 != 0)
                throw new IllegalArgumentException("EXACT_UTC_SCHEDULE_REQUIRED");
        }

        public static Command start(String id, long expected) {
            return new Command(id, expected, null, null, null);
        }

        public boolean schedule() {
            return courtId != null;
        }
    }

    private final EntityManager em;
    private final MatchLifecycleService lifecycle;
    private final JpaTournamentResultStore ledger;

    public JpaTournamentMatchLifecycle(
            EntityManager em,
            MatchLifecycleService lifecycle,
            WorkflowRosterReader rosters,
            JpaTournamentResultStore.InstalledSchema schema) {
        this.em = Objects.requireNonNull(em);
        this.lifecycle = Objects.requireNonNull(lifecycle);
        ledger = new JpaTournamentResultStore(em, lifecycle, rosters, schema, null);
    }

    public void requireAvailable() {
        ledger.requireSchema();
    }

    public record Context(
            String identity,
            String tournamentId,
            String matchId,
            String version,
            String status,
            String lastCommandId) {}

    public record Inspection(
            Context context,
            String commandId,
            String operation,
            String expectedVersion,
            String outcome,
            TournamentResultWorkflow.Receipt receipt) {}

    public Context context(long actor, long tournament, long match) {
        return inspect(actor, tournament, match, (proof, context) -> context);
    }

    public Inspection inspectCommand(
            long actor,
            long tournament,
            long match,
            String commandId,
            String operation,
            long expectedVersion,
            String contextIdentity) {
        Command.start(commandId, expectedVersion);
        need(Set.of("schedule", "start").contains(operation), "INVALID_LIFECYCLE_OPERATION");
        return inspect(
                actor,
                tournament,
                match,
                (proof, context) -> {
                    need(context.identity().equals(contextIdentity), "LIFECYCLE_CONTEXT_CHANGED");
                    return reconcileRead(
                            actor,
                            tournament,
                            match,
                            proof,
                            context,
                            commandId,
                            operation,
                            expectedVersion);
                });
    }

    Inspection reconcileRead(
            long actor,
            long tournament,
            long match,
            JpaTournamentResultStore.StartProof proof,
            Context context,
            String commandId,
            String operation,
            long expectedVersion) {
        var found =
                ledger.rows(
                        "SELECT * FROM tournament_match_commands WHERE command_id=:c",
                        "c",
                        commandId);
        if (found.isEmpty()) {
            boolean unchanged =
                    context.version().equals(Long.toString(expectedVersion))
                            && context.status()
                                    .equals(operation.equals("schedule") ? "CREATED" : "SCHEDULED");

            boolean obsolete = Long.parseLong(context.version()) > expectedVersion;
            return new Inspection(
                    context,
                    commandId,
                    operation,
                    Long.toString(expectedVersion),
                    unchanged || obsolete ? "NOT_APPLIED" : "UNRESOLVED",
                    null);
        }
        need(found.size() == 1, "DUPLICATE_COMMAND_IDENTITY");
        var c = found.getFirst();
        requireScope(c, actor, tournament, match, proof);
        need(
                c.s("operation").equals(operation.toUpperCase(Locale.ROOT))
                        && c.n("expected_version") == expectedVersion,
                "COMMAND_OPERATION_CONFLICT");
        need(
                ledger.commandFingerprint(c).equals(c.s("request_fingerprint")),
                "CORRUPT_ORIGINAL_COMMAND");
        return new Inspection(
                context,
                commandId,
                operation,
                Long.toString(expectedVersion),
                "APPLIED",
                ledger.receipt(c));
    }

    private <T> T inspect(
            long actor,
            long tournament,
            long match,
            java.util.function.BiFunction<JpaTournamentResultStore.StartProof, Context, T> read) {
        if (actor <= 0 || tournament <= 0 || match <= 0)
            throw new IllegalArgumentException("INVALID_MATCH_SCOPE");
        ledger.requireSchema();
        String username =
                ledger.one(
                                "SELECT username FROM users WHERE id=:actor AND BINARY status='ACTIVE'",
                                "actor",
                                actor)
                        .s("username");
        return lifecycle.readResultEvidence(
                match,
                username,
                () -> {
                    ledger.requireSchema();
                    var proof = ledger.startProof(tournament);
                    String version, status, last = null;
                    var admitted =
                            ledger.rows(
                                    "SELECT * FROM tournament_match_states WHERE match_id=:m",
                                    "m",
                                    match);
                    if (admitted.isEmpty()) {
                        var physical =
                                ledger.one(
                                        "SELECT * FROM matches WHERE id=:m AND tournament_id=:t",
                                        "m",
                                        match,
                                        "t",
                                        tournament);
                        var initial = ledger.readUnadmitted(tournament, match, proof, physical);
                        version = initial.version();
                        status = initial.status();
                    } else {
                        need(admitted.size() == 1, "DUPLICATE_MATCH_STATE");
                        var state = admitted.getFirst();
                        validateCurrent(state, match, proof);
                        version = Long.toString(state.n("version"));
                        last = state.nullable("last_command_id");
                        status =
                                ledger.one("SELECT * FROM matches WHERE id=:m", "m", match)
                                        .s("status");
                    }
                    var server =
                            ledger.one(
                                    "SELECT DATABASE() AS schema_name,@@server_uuid AS server_uuid");
                    String identity =
                            digest(
                                    json(
                                            List.of(
                                                    "MATCH_LIFECYCLE_CONTEXT_V1",
                                                    server.s("server_uuid"),
                                                    server.s("schema_name"),
                                                    proof.receipt().commandId(),
                                                    proof.receipt().generationFingerprint(),
                                                    Long.toString(tournament),
                                                    Long.toString(match))));
                    return read.apply(
                            proof,
                            new Context(
                                    identity,
                                    Long.toString(tournament),
                                    Long.toString(match),
                                    version,
                                    status,
                                    last));
                });
    }

    public TournamentResultWorkflow.Receipt execute(
            long actor, long tournament, long match, Command command) {
        if (actor <= 0 || tournament <= 0 || match <= 0 || command == null)
            throw new IllegalArgumentException("INVALID_MATCH_SCOPE");
        ledger.requireSchema();
        var user =
                ledger.one(
                        "SELECT username FROM users WHERE id=:actor AND BINARY status='ACTIVE'",
                        "actor",
                        actor);
        String username = user.s("username");
        Prepared[] prepared = {null};
        MatchScheduleRequest schedule =
                command.schedule()
                        ? new MatchScheduleRequest(
                                command.courtId(),
                                LocalDateTime.ofInstant(command.start(), ZoneOffset.UTC),
                                LocalDateTime.ofInstant(command.end(), ZoneOffset.UTC))
                        : null;
        return lifecycle.lifecycleCommand(
                match,
                username,
                command.schedule(),
                schedule,
                new MatchLifecycleService.LifecycleHooks<>() {
                    public Optional<TournamentResultWorkflow.Receipt> reconcile(
                            Runnable authenticate) {
                        ledger.requireSchema();
                        var found =
                                ledger.rows(
                                        "SELECT * FROM tournament_match_commands WHERE command_id=:c",
                                        "c",
                                        command.commandId());
                        if (found.isEmpty()) return Optional.empty();
                        authenticate.run();
                        var proof = ledger.startProof(tournament);
                        var c = found.getFirst();
                        requireScope(c, actor, tournament, match, proof);
                        need(
                                c.s("operation").equals(command.schedule() ? "SCHEDULE" : "START"),
                                "COMMAND_OPERATION_CONFLICT");
                        need(
                                c.n("expected_version") == command.expectedVersion()
                                        && Objects.equals(c.num("court_id"), command.courtId())
                                        && Objects.equals(
                                                time(c, "scheduled_start_at"), command.start())
                                        && Objects.equals(
                                                time(c, "scheduled_end_at"), command.end()),
                                "LIFECYCLE_COMMAND_CONFLICT");
                        var state = state(match);
                        validateCurrent(state, match, proof);
                        need(
                                ledger.commandFingerprint(c).equals(c.s("request_fingerprint")),
                                "CORRUPT_ORIGINAL_COMMAND");
                        return Optional.of(ledger.receipt(c));
                    }

                    public void prepare(Match actual, Instant occurred) {
                        ledger.requireSchema();
                        var proof = ledger.startProof(tournament);
                        need(
                                actual.getTournament().getId() == tournament
                                        && actual.getTournament().getSport().getId()
                                                == proof.header().n("sport_id")
                                        && "ONGOING".equals(actual.getTournament().getStatus()),
                                "TOURNAMENT_NOT_ONGOING");
                        var fixture =
                                proof.receipt().fixtures().stream()
                                        .filter(f -> f.id().equals(Long.toString(match)))
                                        .toList();
                        need(fixture.size() == 1, "ORIGINAL_FIXTURE_REQUIRED");
                        var states =
                                ledger.rows(
                                        "SELECT * FROM tournament_match_states WHERE match_id=:m FOR UPDATE",
                                        "m",
                                        match);
                        if (states.isEmpty()) {
                            need(
                                    command.schedule()
                                            && "CREATED".equals(actual.getStatus())
                                            && actual.getActualStartAt() == null
                                            && actual.getActualEndAt() == null
                                            && actual.getResultEnteredAt() == null
                                            && actual.getRatingProcessedAt() == null
                                            && actual.getWinnerTournamentTeam() == null,
                                    "PRISTINE_MATCH_ADMISSION_REQUIRED");
                            var raw = ledger.one("SELECT * FROM matches WHERE id=:m", "m", match);
                            need(
                                    raw.num("rank_season_id") == null
                                            && raw.num("start_version") == null
                                            && raw.num("result_sequence") == null
                                            && raw.nullable("policy_id") == null
                                            && raw.num("team1_score") == null
                                            && raw.num("team2_score") == null,
                                    "LEGACY_MATCH_QUARANTINED");

                            ledger.update(
                                    "INSERT INTO tournament_match_states(match_id,tournament_id,fixture_number,sport_id,season_id,start_command_id,generation_fingerprint,version,last_command_id) VALUES(:m,:t,:f,:sport,:season,:start,:gen,1,NULL)",
                                    "m",
                                    match,
                                    "t",
                                    tournament,
                                    "f",
                                    fixture.getFirst().number(),
                                    "sport",
                                    proof.header().n("sport_id"),
                                    "season",
                                    proof.header().n("season_id"),
                                    "start",
                                    proof.receipt().commandId(),
                                    "gen",
                                    proof.receipt().generationFingerprint());
                        }
                        var state = state(match);
                        validateCurrent(state, match, proof);
                        need(
                                state.n("version") == command.expectedVersion(),
                                "STALE_MATCH_VERSION");
                        if (!command.schedule()) {
                            var schedules =
                                    ledger.rows(
                                            "SELECT * FROM tournament_match_commands WHERE match_id=:m AND operation='SCHEDULE' ORDER BY resulting_version DESC",
                                            "m",
                                            match);
                            need(!schedules.isEmpty(), "ORIGINAL_SCHEDULE_COMMAND_REQUIRED");
                            var original = schedules.getFirst();
                            ledger.receipt(original);
                            need(
                                    Objects.equals(
                                                    original.num("court_id"),
                                                    actual.getCourt() == null
                                                            ? null
                                                            : actual.getCourt().getId())
                                            && Objects.equals(
                                                    time(original, "scheduled_start_at"),
                                                    actual.getScheduledStartAt()
                                                            .toInstant(ZoneOffset.UTC))
                                            && Objects.equals(
                                                    time(original, "scheduled_end_at"),
                                                    actual.getScheduledEndAt()
                                                            .toInstant(ZoneOffset.UTC)),
                                    "SCHEDULE_EVIDENCE_MISMATCH");
                        }
                        window(actual, command, occurred, proof.header().n("season_id"));
                        need(
                                !occurred.isBefore(proof.receipt().startedAt()),
                                "MATCH_PRECEDES_TOURNAMENT_START");
                        String fingerprint =
                                canonical(command, actor, tournament, match, proof, state, actual);
                        String proofJson =
                                json(
                                        List.of(
                                                "MATCH_LIFECYCLE_EVIDENCE_V2",
                                                fingerprint,
                                                proof.receipt().generationFingerprint(),
                                                utc(occurred)));
                        insert(
                                command,
                                actor,
                                tournament,
                                match,
                                proof,
                                state,
                                actual,
                                digest(fingerprint),
                                proofJson,
                                occurred);
                        em.flush();
                        prepared[0] = new Prepared(proof, digest(fingerprint));
                    }

                    public TournamentResultWorkflow.Receipt readback(Match actual) {
                        ledger.requireSchema();
                        need(prepared[0] != null, "PREPARED_LIFECYCLE_REQUIRED");
                        var p = prepared[0];
                        if (command.schedule())
                            need(
                                    actual.getStatus().equals("SCHEDULED")
                                            && actual.getCourt().getId().equals(command.courtId())
                                            && actual.getScheduledStartAt()
                                                    .equals(schedule.startAt())
                                            && actual.getScheduledEndAt().equals(schedule.endAt())
                                            && actual.getActualStartAt() == null,
                                    "SCHEDULE_READBACK_MISMATCH");
                        else {
                            var raw = ledger.one("SELECT * FROM matches WHERE id=:m", "m", match);
                            need(
                                    actual.getStatus().equals("IN_PROGRESS")
                                            && raw.n("rank_season_id")
                                                    == p.proof.header().n("season_id")
                                            && raw.n("start_version") > 1
                                            && ledger.policy(tournament).equals(raw.s("policy_id"))
                                            && raw.num("result_sequence") == null,
                                    "START_PROVENANCE_READBACK_MISMATCH");
                        }
                        ledger.update(
                                "UPDATE tournament_match_states SET version=:next,last_command_id=:c WHERE match_id=:m AND version=:v",
                                "next",
                                command.expectedVersion() + 1,
                                "c",
                                command.commandId(),
                                "m",
                                match,
                                "v",
                                command.expectedVersion());
                        ledger.persistReceipt(
                                command.commandId(),
                                tournament,
                                match,
                                p.proof.receipt().commandId(),
                                p.proof.receipt().generationFingerprint(),
                                command.expectedVersion() + 1,
                                p.fingerprint);
                        em.flush();
                        validateCurrent(state(match), match, p.proof);
                        var c =
                                ledger.one(
                                        "SELECT * FROM tournament_match_commands WHERE command_id=:c",
                                        "c",
                                        command.commandId());
                        requireScope(c, actor, tournament, match, p.proof);
                        need(
                                ledger.commandFingerprint(c).equals(p.fingerprint),
                                "COMMAND_READBACK_MISMATCH");
                        return ledger.receipt(c);
                    }
                });
    }

    private record Prepared(JpaTournamentResultStore.StartProof proof, String fingerprint) {}

    private JpaTournamentResultStore.Row state(long match) {
        return ledger.one(
                "SELECT * FROM tournament_match_states WHERE match_id=:m FOR UPDATE", "m", match);
    }

    private void validateCurrent(
            JpaTournamentResultStore.Row state,
            long match,
            JpaTournamentResultStore.StartProof proof) {
        need(
                state.n("match_id") == match
                        && state.n("tournament_id")
                                == Long.parseLong(proof.receipt().tournamentId())
                        && state.n("sport_id") == proof.header().n("sport_id")
                        && state.n("season_id") == proof.header().n("season_id")
                        && state.s("start_command_id").equals(proof.receipt().commandId())
                        && state.s("generation_fingerprint")
                                .equals(proof.receipt().generationFingerprint()),
                "LEDGER_START_SCOPE_MISMATCH");
        var physical = ledger.one("SELECT * FROM matches WHERE id=:m", "m", match);
        need(ledger.verifyChain(state).equals(physical.s("status")), "CORRUPT_LIFECYCLE_HISTORY");
        var fixture =
                proof.receipt().fixtures().stream()
                        .filter(f -> f.id().equals(Long.toString(match)))
                        .findFirst()
                        .orElseThrow(() -> new ConflictException("FOREIGN_FIXTURE"));
        need(
                state.n("fixture_number") == fixture.number()
                        && physical.n("tournament_id") == state.n("tournament_id")
                        && physical.n("match_number") == fixture.matchNumber()
                        && physical.n("round_id")
                                == Long.parseLong(
                                        proof.receipt().rounds().stream()
                                                .filter(r -> r.number() == fixture.round())
                                                .findFirst()
                                                .orElseThrow()
                                                .id()),
                "FIXTURE_IDENTITY_MISMATCH");
        if (state.nullable("last_command_id") == null) {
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
        } else {
            var last =
                    ledger.one(
                            "SELECT * FROM tournament_match_commands WHERE command_id=:c",
                            "c",
                            state.s("last_command_id"));
            need(
                    Objects.equals(last.num("team1_entry_id"), physical.num("tournament_team1_id"))
                            && Objects.equals(
                                    last.num("team2_entry_id"),
                                    physical.num("tournament_team2_id")),
                    "LEDGER_SLOT_IDENTITY_MISMATCH");
        }
        var schedules =
                ledger.rows(
                        "SELECT * FROM tournament_match_commands WHERE match_id=:m AND operation='SCHEDULE' ORDER BY resulting_version DESC",
                        "m",
                        match);
        if (!schedules.isEmpty()) {
            var scheduled = schedules.getFirst();
            need(
                    Objects.equals(scheduled.num("court_id"), physical.num("court_id"))
                            && Objects.equals(
                                    time(scheduled, "scheduled_start_at"),
                                    time(physical, "scheduled_start_at"))
                            && Objects.equals(
                                    time(scheduled, "scheduled_end_at"),
                                    time(physical, "scheduled_end_at")),
                    "PHYSICAL_SCHEDULE_MISMATCH");
        }
        if (Set.of("IN_PROGRESS", "COMPLETED").contains(physical.s("status")))
            need(
                    physical.n("rank_season_id") == state.n("season_id")
                            && physical.n("start_version") > 1
                            && ledger.policy(state.n("tournament_id"))
                                    .equals(physical.s("policy_id"))
                            && time(physical, "actual_start_at") != null,
                    "PHYSICAL_START_PROVENANCE_MISMATCH");
    }

    private void requireScope(
            JpaTournamentResultStore.Row c,
            long actor,
            long tournament,
            long match,
            JpaTournamentResultStore.StartProof proof) {
        need(
                c.n("actor_user_id") == actor
                        && c.n("tournament_id") == tournament
                        && c.n("match_id") == match
                        && c.s("start_command_id").equals(proof.receipt().commandId())
                        && c.s("generation_fingerprint")
                                .equals(proof.receipt().generationFingerprint()),
                "COMMAND_IDENTITY_CONFLICT");
    }

    private String canonical(
            Command c,
            long actor,
            long tournament,
            long match,
            JpaTournamentResultStore.StartProof proof,
            JpaTournamentResultStore.Row state,
            Match m) {
        return json(
                Arrays.asList(
                        PROTOCOL,
                        c.schedule() ? "SCHEDULE" : "START",
                        c.commandId(),
                        str(actor),
                        str(tournament),
                        str(match),
                        str(state.n("fixture_number")),
                        str(state.n("sport_id")),
                        str(state.n("season_id")),
                        proof.receipt().commandId(),
                        proof.receipt().generationFingerprint(),
                        str(c.expectedVersion()),
                        state.nullable("last_command_id"),
                        null,
                        str(id(m.getTeam1TournamentTeam())),
                        str(id(m.getTeam2TournamentTeam())),
                        null,
                        null,
                        null,
                        null,
                        str(c.courtId()),
                        utc(c.start()),
                        utc(c.end()),
                        List.of(),
                        List.of()));
    }

    private void insert(
            Command c,
            long actor,
            long tournament,
            long match,
            JpaTournamentResultStore.StartProof proof,
            JpaTournamentResultStore.Row state,
            Match m,
            String hash,
            String evidence,
            Instant at) {
        ledger.update(
                "INSERT INTO tournament_match_commands(command_id,protocol,operation,match_id,tournament_id,fixture_number,sport_id,season_id,start_command_id,generation_fingerprint,actor_user_id,expected_version,resulting_version,previous_command_id,request_fingerprint,evidence_fingerprint,team1_entry_id,team2_entry_id,court_id,scheduled_start_at,scheduled_end_at,evidence_json,occurred_at) VALUES(:c,:protocol,:op,:m,:t,:f,:sport,:season,:start,:gen,:actor,:v,:next,:previous,:hash,:proofHash,:a,:b,:court,:scheduledStart,:scheduledEnd,CAST(:proof AS JSON),:at)",
                "c",
                c.commandId(),
                "protocol",
                PROTOCOL,
                "op",
                c.schedule() ? "SCHEDULE" : "START",
                "m",
                match,
                "t",
                tournament,
                "f",
                state.n("fixture_number"),
                "sport",
                state.n("sport_id"),
                "season",
                state.n("season_id"),
                "start",
                proof.receipt().commandId(),
                "gen",
                proof.receipt().generationFingerprint(),
                "actor",
                actor,
                "v",
                c.expectedVersion(),
                "next",
                c.expectedVersion() + 1,
                "previous",
                state.nullable("last_command_id"),
                "hash",
                hash,
                "proofHash",
                digest(evidence),
                "a",
                id(m.getTeam1TournamentTeam()),
                "b",
                id(m.getTeam2TournamentTeam()),
                "court",
                c.courtId(),
                "scheduledStart",
                timestamp(c.start()),
                "scheduledEnd",
                timestamp(c.end()),
                "proof",
                evidence,
                "at",
                timestamp(at));
    }

    private void window(Match m, Command c, Instant occurred, long season) {
        var t = m.getTournament();
        need(t.getStartDate() != null && t.getEndDate() != null, "TOURNAMENT_DATES_REQUIRED");
        Instant start = c.schedule() ? c.start() : occurred,
                end = c.schedule() ? c.end() : occurred;
        need(
                !start.atOffset(ZoneOffset.UTC).toLocalDate().isBefore(t.getStartDate())
                        && !end.minusNanos(c.schedule() ? 1 : 0)
                                .atOffset(ZoneOffset.UTC)
                                .toLocalDate()
                                .isAfter(t.getEndDate()),
                "OUTSIDE_TOURNAMENT_DATES");
        var s = em.find(RankSeasonEntity.class, season);
        need(s != null, "OUTSIDE_SEASON_WINDOW");
        com.sporthub.domain.tournament.SeasonRegistrationPolicy.matchWindow(
                s.getStartAt(), s.getEndAt(), start, end);
    }

    private static Instant time(JpaTournamentResultStore.Row row, String key) {
        if (row.nullable(key) == null) return null;
        Object v = row.data().get(key);
        return v instanceof java.sql.Timestamp t
                ? t.toInstant()
                : v instanceof LocalDateTime t
                        ? t.toInstant(ZoneOffset.UTC)
                        : LocalDateTime.parse(v.toString().replace(' ', 'T'))
                                .toInstant(ZoneOffset.UTC);
    }

    static String utc(Instant i) {
        return i == null
                ? null
                : new DateTimeFormatterBuilder().appendInstant(6).toFormatter().format(i);
    }

    private static java.sql.Timestamp timestamp(Instant i) {
        return i == null ? null : java.sql.Timestamp.from(i);
    }

    private static Long id(com.sporthub.entity.TournamentTeam t) {
        return t == null ? null : t.getId();
    }

    private static String str(Long n) {
        return n == null ? null : n.toString();
    }

    private static String str(long n) {
        return Long.toString(n);
    }

    private static void need(boolean valid, String message) {
        if (!valid) throw new ConflictException(message);
    }
}
