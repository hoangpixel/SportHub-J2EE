package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import com.sporthub.domain.tournament.*;
import com.sporthub.domain.tournament.TournamentPlanner.*;
import com.sporthub.domain.tournament.TournamentResultEngine.*;
import com.sporthub.exception.ConflictException;

class TournamentCompetitionReadTest {
    static final long T = 9007199254740993L, SPORT = 3;

    static TournamentResultWorkflow.Frame frame(
            int count, boolean knockout, boolean bronze, boolean complete) {
        var options =
                new Options(
                        knockout ? FourTeams.Knockout : FourTeams.RoundRobin,
                        TwelveTeams.FourGroups,
                        true,
                        bronze,
                        TieBreaker.H2hFirst);
        var plan =
                TournamentStartPlan.create(
                        java.util.stream.IntStream.rangeClosed(1, count)
                                .mapToObj(
                                        i ->
                                                new TournamentStartPlan.Entry(
                                                        T + i,
                                                        i,
                                                        i,
                                                        "A".repeat(64),
                                                        new UUID(0, i).toString()))
                                .toList(),
                        options);
        var ids = new LinkedHashMap<Integer, Long>();
        var occupied = new LinkedHashMap<Integer, Pair>();
        var versions = new HashMap<Integer, Long>();
        var statuses = new HashMap<Integer, String>();
        var last = new HashMap<Integer, String>();
        var results = new ArrayList<Completed>();
        for (var f : plan.fixtures()) {
            ids.put(f.number(), T + 1000 + f.number());
            occupied.put(
                    f.number(),
                    new Pair(
                            f.home().kind().equals("Entrant") ? f.home().reference() : null,
                            f.away().kind().equals("Entrant") ? f.away().reference() : null));
            versions.put(f.number(), 1L);
            statuses.put(f.number(), "CREATED");
        }
        if (complete)
            for (var f :
                    plan.fixtures().stream()
                            .sorted(
                                    Comparator.comparingInt(TournamentStartPlan.Fixture::round)
                                            .thenComparingInt(TournamentStartPlan.Fixture::number))
                            .toList()) {
                var p = TournamentResultEngine.evaluate(plan, ids, results, occupied);
                p.fixtures().forEach(m -> occupied.put(m.fixture(), m.participants()));
                var pair = occupied.get(f.number());
                results.add(
                        new Completed(
                                f.number(),
                                ids.get(f.number()),
                                pair.home(),
                                pair.away(),
                                new Score(21 + f.number() % 3, 10, 0, -1)));
                versions.put(f.number(), 2L);
                statuses.put(f.number(), "COMPLETED");
                last.put(f.number(), new UUID(1, f.number()).toString());
            }
        return new TournamentResultWorkflow.Frame(
                T,
                new UUID(0, 99).toString(),
                TournamentResultEngine.generationFingerprint(plan),
                plan,
                ids,
                results,
                occupied,
                versions,
                statuses,
                last,
                Set.of());
    }

    static List<TournamentCompetitionView.EntryFact> entries(TournamentResultWorkflow.Frame f) {
        return f.plan().entrants().stream()
                .map(
                        e ->
                                new TournamentCompetitionView.EntryFact(
                                        e.id(), T, e.id() + 2000, SPORT, "Team " + e.id(), null))
                .toList();
    }

    static List<TournamentCompetitionView.RoundFact> rounds(TournamentResultWorkflow.Frame f) {
        return f.plan().fixtures().stream()
                .map(TournamentStartPlan.Fixture::round)
                .distinct()
                .map(n -> new TournamentCompetitionView.RoundFact(T + 3000 + n, T, n, "Round " + n))
                .toList();
    }

    static TournamentCompetitionView view(TournamentResultWorkflow.Frame f, String status) {
        return TournamentCompetitionView.project(
                T, SPORT, status, f, entries(f), rounds(f), Map.of());
    }

    @Test
    void fourTeamKnockoutPreservesBigintAndEntryTeamDistinction() {
        var v = view(frame(4, true, false, false), "ONGOING");
        assertEquals("KNOCKOUT", v.format());
        assertEquals(Long.toString(T), v.tournamentId());
        assertNotEquals(v.entries().getFirst().entryId(), v.entries().getFirst().teamId());
        assertEquals(3, v.rounds().stream().mapToInt(r -> r.matches().size()).sum());
        assertNotNull(v.finalMatchId());
        assertEquals(
                2,
                v.rounds().getFirst().matches().stream()
                        .filter(m -> m.nextMatchId().equals(v.finalMatchId()))
                        .count());
        assertEquals("PENDING", v.championshipStatus());
    }

    @ParameterizedTest
    @ValueSource(ints = {6, 8, 12, 16, 32})
    void groupToKnockoutUsesActualPersistedPlan(int count) {
        var v = view(frame(count, true, true, false), "ONGOING");
        assertEquals("GROUPS_THEN_KNOCKOUT", v.format());
        assertFalse(v.groups().isEmpty());
        assertTrue(v.rounds().stream().anyMatch(r -> r.kind().equals("GROUP")));
        assertTrue(v.rounds().stream().anyMatch(r -> r.kind().equals("KNOCKOUT")));
        assertNotNull(v.finalMatchId());
    }

    @Test
    void roundRobinDoesNotManufactureFinalFromFourTeams() {
        var v = view(frame(4, false, false, false), "ONGOING");
        assertEquals("ROUND_ROBIN", v.format());
        assertNull(v.finalMatchId());
        assertEquals("NOT_APPLICABLE", v.championshipStatus());
        assertTrue(v.rounds().stream().allMatch(r -> r.kind().equals("GROUP")));
    }

    @Test
    void bronzeNeverBecomesTheFinalAndCompletionWaitsForOfficialLifecycle() {
        var f = frame(4, true, true, true);
        var ongoing = view(f, "ONGOING");
        assertEquals("AWAITING_OFFICIAL_COMPLETION", ongoing.championshipStatus());
        var done = view(f, "COMPLETED");
        assertEquals("CONFIRMED", done.championshipStatus());
        var matches = done.rounds().stream().flatMap(r -> r.matches().stream()).toList();
        assertEquals(
                1, matches.stream().filter(TournamentCompetitionView.Match::thirdPlace).count());
        assertTrue(
                matches.stream()
                        .filter(TournamentCompetitionView.Match::isFinal)
                        .noneMatch(TournamentCompetitionView.Match::thirdPlace));
        assertEquals("CANCELLED", view(f, "CANCELLED").championshipStatus());
    }

    @Test
    void completedFlagWithoutCommittedResultsFailsClosed() {
        assertThrows(
                ConflictException.class, () -> view(frame(4, true, false, false), "COMPLETED"));
    }

    @Test
    void crossTournamentTeamRoundAndMissingInventoryReject() {
        var f = frame(4, true, false, false);
        var bad = new ArrayList<>(entries(f));
        var e = bad.getFirst();
        bad.set(
                0,
                new TournamentCompetitionView.EntryFact(
                        e.id(), T + 1, e.team(), SPORT, e.name(), null));
        assertThrows(
                ConflictException.class,
                () ->
                        TournamentCompetitionView.project(
                                T, SPORT, "ONGOING", f, bad, rounds(f), Map.of()));
        assertThrows(
                ConflictException.class,
                () ->
                        TournamentCompetitionView.project(
                                T + 1, SPORT, "ONGOING", f, entries(f), rounds(f), Map.of()));
        assertThrows(
                ConflictException.class,
                () ->
                        TournamentCompetitionView.project(
                                T, SPORT, "ONGOING", f, List.of(), rounds(f), Map.of()));
        assertThrows(
                ConflictException.class,
                () ->
                        TournamentCompetitionView.project(
                                T,
                                SPORT,
                                "ONGOING",
                                f,
                                entries(f),
                                List.of(
                                        new TournamentCompetitionView.RoundFact(
                                                1, T + 1, 1, "Foreign")),
                                Map.of()));
    }

    @Test
    void missingOrCorruptGenerationAndStateCannotBecomePublicScore() {
        var f = frame(4, true, false, true);
        var bad =
                new TournamentResultWorkflow.Frame(
                        T,
                        f.startCommandId(),
                        "B".repeat(64),
                        f.plan(),
                        f.matchIds(),
                        f.results(),
                        f.occupied(),
                        f.versions(),
                        f.statuses(),
                        f.lastCommands(),
                        Set.of());
        var corrupt = bad;
        assertThrows(ConflictException.class, () -> view(corrupt, "COMPLETED"));
        var statuses = new HashMap<>(f.statuses());
        statuses.put(1, "CREATED");
        bad =
                new TournamentResultWorkflow.Frame(
                        T,
                        f.startCommandId(),
                        f.generationFingerprint(),
                        f.plan(),
                        f.matchIds(),
                        f.results(),
                        f.occupied(),
                        f.versions(),
                        statuses,
                        f.lastCommands(),
                        Set.of());
        var changed = bad;
        assertThrows(ConflictException.class, () -> view(changed, "COMPLETED"));
    }

    @Test
    void pendingReadNeverMutatesOrInventsFixturesAndRejectsOrphans() {
        var ledger = mock(JpaTournamentResultStore.class);
        when(ledger.rows(anyString(), any(Object[].class))).thenReturn(List.of());
        var metadata =
                new TournamentDiscoveryService.View(
                        "7",
                        "Pending",
                        "3",
                        "Sport",
                        "UPCOMING",
                        false,
                        null,
                        null,
                        null,
                        null,
                        4,
                        0,
                        null,
                        false,
                        null,
                        null,
                        null,
                        1,
                        2,
                        null);
        var result = TournamentCompetitionReadService.project(ledger, metadata);
        assertEquals("PENDING", result.dataStatus());
        assertTrue(result.rounds().isEmpty());
        verify(ledger, never()).update(anyString(), any(Object[].class));
        verify(ledger, never()).competitionSnapshot(anyLong());
        when(ledger.rows(startsWith("SELECT id FROM matches"), any(Object[].class)))
                .thenReturn(List.of(new JpaTournamentResultStore.Row(Map.of("id", 8L))));
        assertThrows(
                ConflictException.class,
                () -> TournamentCompetitionReadService.project(ledger, metadata));
    }

    @Test
    void publicJsonDoesNotExposeInternalFrameOrEvidence() throws Exception {
        var json =
                new com.fasterxml.jackson.databind.ObjectMapper()
                        .writeValueAsString(view(frame(4, true, false, true), "COMPLETED"));
        for (String key :
                List.of(
                        "commandId",
                        "fingerprint",
                        "fairPlay",
                        "roster",
                        "actor",
                        "audit",
                        "canRecord")) assertFalse(json.contains(key), key);
        assertTrue(json.contains("winnerEntryId"));
    }
}
