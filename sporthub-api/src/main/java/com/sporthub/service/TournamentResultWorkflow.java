package com.sporthub.service;

import java.util.*;
import java.util.function.Function;
import com.sporthub.domain.tournament.*;
import com.sporthub.domain.tournament.TournamentResultEngine.*;
import com.sporthub.domain.tournament.TournamentPlanner.Score;
import com.sporthub.exception.ConflictException;

public final class TournamentResultWorkflow {
    public static final String PROTOCOL = "TOURNAMENT_RESULT_V1";

    public record Command(
            String commandId, long expectedVersion, Integer homeScore, Integer awayScore) {
        public Command {
            if (!canonical(commandId)
                    || expectedVersion <= 0
                    || expectedVersion == Long.MAX_VALUE
                    || homeScore == null
                    || awayScore == null
                    || homeScore < 0
                    || awayScore < 0) throw new IllegalArgumentException("INVALID_RESULT_COMMAND");
        }
    }

    public record Receipt(
            String protocol,
            String commandId,
            String fingerprint,
            String tournamentId,
            String matchId,
            String startCommandId,
            String generationFingerprint,
            String version) {}

    public record StandingRow(
            String entryId,
            int played,
            int wins,
            int draws,
            int losses,
            int points,
            long goalsFor,
            long goalsAgainst,
            long goalDifference,
            long fairPlay) {}

    public record GroupRow(int number, String name, boolean complete, List<StandingRow> rows) {}

    public record MatchRow(
            String matchId,
            int fixture,
            int round,
            Integer group,
            boolean bronze,
            String homeEntryId,
            String awayEntryId,
            Integer homeScore,
            Integer awayScore,
            String winnerEntryId,
            String loserEntryId,
            String matchStatus,
            String version,
            String lastCommandId,
            boolean canRecord) {}

    public record View(
            String protocol,
            String tournamentId,
            String startCommandId,
            String generationFingerprint,
            List<GroupRow> groups,
            List<MatchRow> matches) {}

    public record Frame(
            long tournament,
            String startCommandId,
            String generationFingerprint,
            TournamentStartPlan.Plan plan,
            Map<Integer, Long> matchIds,
            List<Completed> results,
            Map<Integer, Pair> occupied,
            Map<Integer, Long> versions,
            Map<Integer, String> statuses,
            Map<Integer, String> lastCommands,
            Set<Integer> recordable) {}

    public interface Store {

        void requireVerifiedStorage();

        <T> T write(long actor, long tournament, Function<Locked, T> action);

        <T> T read(long actor, long tournament, Function<Locked, T> action);
    }

    public interface V2Store extends Store {
        Receipt record(
                long actor, long tournament, long match, TournamentMatchResultCommand command);
    }

    public Receipt recordActual(
            long actor, long tournament, long match, TournamentMatchResultCommand command) {
        scope(actor, tournament);
        if (match <= 0 || command == null) throw new IllegalArgumentException("INVALID_MATCH");
        store.requireVerifiedStorage();
        if (!(store instanceof V2Store v2))
            throw new ConflictException("ACTUAL_PLAYER_V2_STORE_UNAVAILABLE");
        return v2.record(actor, tournament, match, command);
    }

    public interface Locked {

        void authorize(long actor);

        Frame verifiedFrame();

        Receipt command(String commandId);

        int[] fairPlay(int fixture);

        void settleAndAssign(
                long actor,
                int fixture,
                Command command,
                String fingerprint,
                Projection projection);

        Receipt readback(String commandId);
    }

    private final Store store;

    public TournamentResultWorkflow(Store store) {
        this.store = Objects.requireNonNull(store);
    }

    public boolean available() {
        store.requireVerifiedStorage();
        return true;
    }

    public View read(long actor, long tournament) {
        scope(actor, tournament);
        store.requireVerifiedStorage();
        return store.read(
                actor,
                tournament,
                locked -> {
                    locked.authorize(actor);
                    Frame frame = locked.verifiedFrame();
                    require(frame.tournament() == tournament, "TOURNAMENT_SCOPE_MISMATCH");
                    return view(frame);
                });
    }

    public Receipt record(long actor, long tournament, long match, Command command) {
        scope(actor, tournament);
        if (match <= 0 || command == null) throw new IllegalArgumentException("INVALID_MATCH");
        store.requireVerifiedStorage();
        String fingerprint =
                SeasonRegistrationProtocol.digest(
                        List.of(
                                PROTOCOL,
                                command.commandId(),
                                actor,
                                tournament,
                                match,
                                command.expectedVersion(),
                                command.homeScore(),
                                command.awayScore()));
        return store.write(
                actor,
                tournament,
                locked -> {
                    locked.authorize(actor);
                    Frame frame = locked.verifiedFrame();
                    require(frame.tournament() == tournament, "TOURNAMENT_SCOPE_MISMATCH");
                    validate(frame);
                    int fixture =
                            frame.matchIds().entrySet().stream()
                                    .filter(e -> e.getValue() == match)
                                    .map(Map.Entry::getKey)
                                    .findFirst()
                                    .orElseThrow(() -> new ConflictException("MATCH_NOT_IN_START"));
                    var original = locked.command(command.commandId());
                    if (original != null) {
                        verifyReceipt(original, frame, match, command, fingerprint);
                        verifyPersisted(frame, fixture, command);
                        return original;
                    }
                    require(
                            frame.recordable().contains(fixture)
                                    && "IN_PROGRESS".equals(frame.statuses().get(fixture)),
                            "MATCH_NOT_RECORDABLE");
                    require(
                            Objects.equals(frame.versions().get(fixture), command.expectedVersion())
                                    && frame.results().stream()
                                            .noneMatch(r -> r.fixture() == fixture),
                            "STALE_OR_COMPLETED_RESULT");
                    Pair players = frame.occupied().get(fixture);
                    require(
                            players.home() != null && players.away() != null,
                            "UNRESOLVED_PARTICIPANTS");
                    int[] fair = locked.fairPlay(fixture);
                    require(fair != null && fair.length == 2, "FAIR_PLAY_EVIDENCE_REQUIRED");
                    var next = new ArrayList<>(frame.results());
                    next.add(
                            new Completed(
                                    fixture,
                                    match,
                                    players.home(),
                                    players.away(),
                                    new Score(
                                            command.homeScore(),
                                            command.awayScore(),
                                            fair[0],
                                            fair[1])));
                    Projection projection =
                            TournamentResultEngine.evaluate(
                                    frame.plan(), frame.matchIds(), next, frame.occupied());
                    locked.settleAndAssign(actor, fixture, command, fingerprint, projection);
                    Receipt receipt = locked.readback(command.commandId());
                    verifyReceipt(receipt, frame, match, command, fingerprint);
                    Frame after = locked.verifiedFrame();
                    require(
                            after.tournament() == frame.tournament()
                                    && Objects.equals(
                                            after.startCommandId(), frame.startCommandId())
                                    && Objects.equals(
                                            after.generationFingerprint(),
                                            frame.generationFingerprint()),
                            "START_CHANGED_DURING_RESULT");
                    validate(after);
                    verifyPersisted(after, fixture, command);
                    return receipt;
                });
    }

    private static Projection validate(Frame f) {
        require(
                f != null
                        && canonical(f.startCommandId())
                        && f.generationFingerprint() != null
                        && f.generationFingerprint().matches("[0-9A-F]{64}")
                        && f.generationFingerprint()
                                .equals(TournamentResultEngine.generationFingerprint(f.plan())),
                "START_RECEIPT_REQUIRED");
        require(
                f.versions().keySet().equals(f.matchIds().keySet())
                        && f.statuses().keySet().equals(f.matchIds().keySet())
                        && f.versions().values().stream().allMatch(v -> v != null && v > 0),
                "PERSISTED_MATCH_STATE_REQUIRED");
        for (var r : f.results())
            require(
                    "COMPLETED".equals(f.statuses().get(r.fixture()))
                            && canonical(f.lastCommands().get(r.fixture())),
                    "RESULT_HISTORY_REQUIRED");
        try {
            return TournamentResultEngine.evaluate(
                    f.plan(), f.matchIds(), f.results(), f.occupied());
        } catch (IllegalArgumentException corrupt) {
            throw new ConflictException("CORRUPT_PERSISTED_START_OR_RESULT");
        }
    }

    static View view(Frame f) {
        var p = validate(f);
        return new View(
                PROTOCOL,
                Long.toString(f.tournament()),
                f.startCommandId(),
                f.generationFingerprint(),
                p.groups().stream()
                        .map(
                                g ->
                                        new GroupRow(
                                                g.number(),
                                                g.name(),
                                                g.complete(),
                                                g.rows().stream()
                                                        .map(
                                                                s ->
                                                                        new StandingRow(
                                                                                Long.toString(
                                                                                        s.team()
                                                                                                .id()),
                                                                                s.played(),
                                                                                s.wins(),
                                                                                s.draws(),
                                                                                s.losses(),
                                                                                s.points(),
                                                                                s.goalsFor(),
                                                                                s.goalsAgainst(),
                                                                                s.goalDifference(),
                                                                                s.fairPlay()))
                                                        .toList()))
                        .toList(),
                p.fixtures().stream()
                        .map(
                                m ->
                                        new MatchRow(
                                                Long.toString(m.matchId()),
                                                m.fixture(),
                                                m.round(),
                                                m.group(),
                                                m.bronze(),
                                                id(f.occupied().get(m.fixture()).home()),
                                                id(f.occupied().get(m.fixture()).away()),
                                                m.score() == null ? null : m.score().home(),
                                                m.score() == null ? null : m.score().away(),
                                                id(m.winner()),
                                                id(m.loser()),
                                                f.statuses().get(m.fixture()),
                                                Long.toString(f.versions().get(m.fixture())),
                                                f.lastCommands().get(m.fixture()),
                                                m.score() == null
                                                        && m.participants().home() != null
                                                        && m.participants().away() != null
                                                        && "IN_PROGRESS"
                                                                .equals(
                                                                        f.statuses()
                                                                                .get(m.fixture()))
                                                        && f.recordable().contains(m.fixture())))
                        .toList());
    }

    private static void verifyPersisted(Frame f, int fixture, Command c) {
        var r =
                f.results().stream()
                        .filter(x -> x.fixture() == fixture)
                        .findFirst()
                        .orElseThrow(() -> new ConflictException("MISSING_PERSISTED_RESULT"));
        require(
                r.score().home() == c.homeScore()
                        && r.score().away() == c.awayScore()
                        && Objects.equals(f.versions().get(fixture), c.expectedVersion() + 1)
                        && c.commandId().equals(f.lastCommands().get(fixture))
                        && "COMPLETED".equals(f.statuses().get(fixture)),
                "RESULT_RECEIPT_STATE_MISMATCH");
    }

    private static void verifyReceipt(
            Receipt r, Frame f, long match, Command c, String fingerprint) {
        require(
                r != null
                        && PROTOCOL.equals(r.protocol())
                        && c.commandId().equals(r.commandId())
                        && fingerprint.equals(r.fingerprint())
                        && Long.toString(f.tournament()).equals(r.tournamentId())
                        && Long.toString(match).equals(r.matchId())
                        && f.startCommandId().equals(r.startCommandId())
                        && f.generationFingerprint().equals(r.generationFingerprint())
                        && Long.toString(c.expectedVersion() + 1).equals(r.version()),
                "RESULT_COMMAND_CONFLICT");
    }

    private static String id(Long n) {
        return n == null ? null : Long.toString(n);
    }

    private static boolean canonical(String id) {
        try {
            return id != null && UUID.fromString(id).toString().equals(id);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static void scope(long actor, long tournament) {
        if (actor <= 0 || tournament <= 0)
            throw new IllegalArgumentException("INVALID_RESULT_SCOPE");
    }

    private static void require(boolean c, String m) {
        if (!c) throw new ConflictException(m);
    }
}
