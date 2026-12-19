package com.sporthub.service;

import java.util.*;
import com.sporthub.domain.tournament.*;
import com.sporthub.exception.ConflictException;

public record TournamentCompetitionView(
        String protocol,
        String tournamentId,
        String status,
        String format,
        String dataStatus,
        String championshipStatus,
        String finalMatchId,
        List<Entry> entries,
        List<Group> groups,
        List<Round> rounds) {
    public TournamentCompetitionView {
        entries = List.copyOf(entries);
        groups = List.copyOf(groups);
        rounds = List.copyOf(rounds);
    }

    public record Entry(String entryId, String teamId, String name, String logoUrl) {}

    public record Group(int number, String name, List<String> entryIds) {}

    public record Match(
            String id,
            int fixture,
            int order,
            Integer group,
            String homeEntryId,
            String awayEntryId,
            String status,
            Integer homeScore,
            Integer awayScore,
            String winnerEntryId,
            boolean thirdPlace,
            boolean isFinal,
            String nextMatchId,
            String nextMatchSlot,
            String courtId,
            String courtName,
            String scheduledStartAt,
            String scheduledEndAt) {}

    public record Round(String id, int number, String name, String kind, List<Match> matches) {}

    record RoundFact(long id, long tournament, int number, String name) {}

    record EntryFact(long id, long tournament, long team, long sport, String name, String logo) {}

    record Schedule(String courtId, String courtName, String start, String end) {}

    static TournamentCompetitionView pending(long id, String status) {
        return new TournamentCompetitionView(
                "TOURNAMENT_COMPETITION_V1",
                Long.toString(id),
                status,
                "UNGENERATED",
                "PENDING",
                "CANCELLED".equals(status) ? "CANCELLED" : "NOT_APPLICABLE",
                null,
                List.of(),
                List.of(),
                List.of());
    }

    static TournamentCompetitionView project(
            long tournament,
            long sport,
            String status,
            TournamentResultWorkflow.Frame frame,
            List<EntryFact> facts,
            List<RoundFact> physicalRounds,
            Map<Integer, Schedule> schedules) {
        need(frame.tournament() == tournament, "COMPETITION_SCOPE_MISMATCH");
        var verified = TournamentResultWorkflow.view(frame);
        var plan = frame.plan();
        var entryIds = new HashSet<Long>();
        var teams = new HashSet<Long>();
        var entries = new ArrayList<Entry>();
        for (var e : facts) {
            need(
                    e.tournament() == tournament
                            && e.sport() == sport
                            && e.id() > 0
                            && e.team() > 0
                            && e.name() != null
                            && !e.name().isBlank()
                            && entryIds.add(e.id())
                            && teams.add(e.team()),
                    "COMPETITION_ENTRY_SCOPE_MISMATCH");
            entries.add(
                    new Entry(Long.toString(e.id()), Long.toString(e.team()), e.name(), e.logo()));
        }
        need(
                entryIds.equals(
                        new HashSet<>(
                                plan.entrants().stream()
                                        .map(TournamentStartPlan.Entry::id)
                                        .toList())),
                "COMPETITION_ENTRY_INVENTORY_MISMATCH");
        var physical = new HashMap<Integer, RoundFact>();
        var roundIds = new HashSet<Long>();
        for (var r : physicalRounds)
            need(
                    r.tournament() == tournament
                            && r.id() > 0
                            && roundIds.add(r.id())
                            && physical.put(r.number(), r) == null,
                    "COMPETITION_ROUND_SCOPE_MISMATCH");
        need(
                physical.keySet()
                        .equals(
                                new HashSet<>(
                                        plan.fixtures().stream()
                                                .map(TournamentStartPlan.Fixture::round)
                                                .toList())),
                "COMPETITION_ROUND_INVENTORY_MISMATCH");
        var main =
                plan.fixtures().stream().filter(f -> f.group() == null && !f.thirdPlace()).toList();
        var finals =
                main.stream()
                        .filter(
                                f ->
                                        main.stream()
                                                .noneMatch(
                                                        child ->
                                                                List.of(child.home(), child.away())
                                                                        .stream()
                                                                        .anyMatch(
                                                                                s ->
                                                                                        s.kind()
                                                                                                        .equals(
                                                                                                                "Winner")
                                                                                                && s
                                                                                                                .reference()
                                                                                                        == f
                                                                                                                .number())))
                        .toList();
        need(main.isEmpty() || finals.size() == 1, "COMPETITION_FINAL_IDENTITY_UNAVAILABLE");
        Integer finalFixture = finals.isEmpty() ? null : finals.getFirst().number();
        var rounds = new ArrayList<Round>();
        for (var r :
                physical.values().stream()
                        .sorted(Comparator.comparingInt(RoundFact::number))
                        .toList()) {
            var fixtures =
                    verified.matches().stream()
                            .filter(m -> m.round() == r.number())
                            .sorted(
                                    Comparator.comparingInt(
                                            TournamentResultWorkflow.MatchRow::fixture))
                            .toList();
            need(
                    fixtures.stream()
                                    .map(m -> m.group() == null ? "KNOCKOUT" : "GROUP")
                                    .distinct()
                                    .count()
                            == 1,
                    "COMPETITION_ROUND_KIND_MISMATCH");
            var matches = new ArrayList<Match>();
            for (var m : fixtures) {
                need(
                        (m.homeEntryId() == null
                                        || entryIds.contains(Long.parseLong(m.homeEntryId())))
                                && (m.awayEntryId() == null
                                        || entryIds.contains(Long.parseLong(m.awayEntryId()))),
                        "COMPETITION_SIDE_SCOPE_MISMATCH");
                var original =
                        plan.fixtures().stream()
                                .filter(f -> f.number() == m.fixture())
                                .findFirst()
                                .orElseThrow();
                var links =
                        plan.fixtures().stream()
                                .flatMap(
                                        f ->
                                                java.util.stream.Stream.of(
                                                        Map.entry(f, f.home()),
                                                        Map.entry(f, f.away())))
                                .filter(
                                        x ->
                                                x.getValue().kind().equals("Winner")
                                                        && x.getValue().reference() == m.fixture())
                                .toList();
                need(links.size() <= 1, "COMPETITION_LINKAGE_UNAVAILABLE");
                String next = null, slot = null;
                if (!links.isEmpty()) {
                    var link = links.getFirst();
                    next = Long.toString(frame.matchIds().get(link.getKey().number()));
                    slot = link.getKey().home().equals(link.getValue()) ? "TEAM1" : "TEAM2";
                }
                var schedule = schedules.get(m.fixture());
                matches.add(
                        new Match(
                                m.matchId(),
                                m.fixture(),
                                original.matchNumber(),
                                m.group(),
                                m.homeEntryId(),
                                m.awayEntryId(),
                                m.matchStatus(),
                                m.homeScore(),
                                m.awayScore(),
                                m.winnerEntryId(),
                                m.bronze(),
                                Objects.equals(finalFixture, m.fixture()),
                                next,
                                slot,
                                schedule == null ? null : schedule.courtId(),
                                schedule == null ? null : schedule.courtName(),
                                schedule == null ? null : schedule.start(),
                                schedule == null ? null : schedule.end()));
            }
            rounds.add(
                    new Round(
                            Long.toString(r.id()),
                            r.number(),
                            r.name(),
                            fixtures.getFirst().group() == null ? "KNOCKOUT" : "GROUP",
                            List.copyOf(matches)));
        }
        String format =
                main.isEmpty()
                        ? "ROUND_ROBIN"
                        : plan.groups().isEmpty()
                                ? "KNOCKOUT"
                                : plan.groups().size() == 1
                                        ? "ROUND_ROBIN_WITH_PLAYOFFS"
                                        : "GROUPS_THEN_KNOCKOUT";
        String finalId =
                finalFixture == null ? null : Long.toString(frame.matchIds().get(finalFixture));
        var finalMatch =
                verified.matches().stream()
                        .filter(m -> Objects.equals(finalFixture, m.fixture()))
                        .findFirst()
                        .orElse(null);
        boolean complete =
                verified.matches().stream().allMatch(m -> "COMPLETED".equals(m.matchStatus()))
                        && verified.groups().stream()
                                .allMatch(TournamentResultWorkflow.GroupRow::complete);
        need(!"COMPLETED".equals(status) || complete, "OFFICIAL_COMPLETION_EVIDENCE_MISSING");
        String championship =
                "CANCELLED".equals(status)
                        ? "CANCELLED"
                        : finalMatch == null
                                ? "NOT_APPLICABLE"
                                : !complete
                                        ? "PENDING"
                                        : !"COMPLETED".equals(status)
                                                ? "AWAITING_OFFICIAL_COMPLETION"
                                                : "CONFIRMED";
        if ("CONFIRMED".equals(championship))
            need(finalMatch.winnerEntryId() != null, "CHAMPION_EVIDENCE_MISSING");
        return new TournamentCompetitionView(
                "TOURNAMENT_COMPETITION_V1",
                Long.toString(tournament),
                status,
                format,
                "VERIFIED",
                championship,
                finalId,
                List.copyOf(entries),
                plan.groups().stream()
                        .map(
                                g ->
                                        new Group(
                                                g.number(),
                                                g.name(),
                                                g.entries().stream()
                                                        .map(Object::toString)
                                                        .toList()))
                        .toList(),
                List.copyOf(rounds));
    }

    private static void need(boolean c, String code) {
        if (!c) throw new ConflictException(code);
    }
}
