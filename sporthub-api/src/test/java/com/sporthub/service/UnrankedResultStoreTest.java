package com.sporthub.service;

import com.sporthub.config.TournamentUnrankedSchemaVerifier;
import com.sporthub.domain.tournament.*;
import com.sporthub.domain.tournament.SeasonRegistrationPolicy.FrozenPlayer;
import com.sporthubrank.persistence.*;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.sporthub.domain.tournament.TournamentMatchResultCommand.*;

class UnrankedResultStoreTest {
    final JpaTournamentResultStoreTest f = new JpaTournamentResultStoreTest();
    JpaTournamentResultStore store;
    boolean ratingHistory, links, badSelection;
    int mode;
    String proof;
    final TournamentMatchResultCommand request =
            new TournamentMatchResultCommand(
                    JpaTournamentResultStoreTest.ID, 3, 2, 1, List.of(7L), List.of(8L));
    final Scope scope =
            new Scope(
                    99,
                    4,
                    9,
                    1,
                    2,
                    5,
                    JpaTournamentResultStoreTest.START,
                    JpaTournamentResultStoreTest.GEN,
                    null,
                    901,
                    902);

    @BeforeEach
    void setup() {
        f.setup();
        mode = 0;
        var ready = mock(TournamentUnrankedSchemaVerifier.Ready.class);
        store = new JpaTournamentResultStore(f.em, f.lifecycle, f.rosters, ready, null);
        proof =
                json(
                        List.of(
                                "RESULT_EVIDENCE_V2",
                                request.canonical(scope, 0, -1),
                                List.of(),
                                List.of("fair-play-fixture"),
                                List.of("projection-fixture")));
        for (long entry : List.of(901L, 902L)) {
            long user = entry == 901 ? 7 : 8;
            var receipt =
                    new OfficialEntryMaterializer.MaterializationReceipt(
                            OfficialEntryMaterializer.PROTOCOL,
                            "material",
                            "approval",
                            "A".repeat(64),
                            Long.toString(user + 10),
                            Long.toString(entry),
                            "4",
                            Long.toString(user),
                            "2",
                            "5",
                            2,
                            "B".repeat(64),
                            Instant.parse("2026-11-29T00:00:00Z"),
                            "C".repeat(64));
            when(f.rosters.entry(entry))
                    .thenReturn(
                            new OfficialEntryMaterializer.Verified(
                                    receipt,
                                    List.of(
                                            new FrozenPlayer(
                                                    user, user + 60, 2, false, null, null, null,
                                                    null))));
        }
        when(f.em.createNativeQuery(anyString(), eq(Tuple.class)))
                .thenAnswer(
                        call -> {
                            String sql = call.getArgument(0);
                            Map<String, Object> params = new HashMap<>();
                            Query q = mock(Query.class);
                            when(q.setParameter(anyString(), any()))
                                    .thenAnswer(
                                            c -> {
                                                params.put(c.getArgument(0), c.getArgument(1));
                                                return q;
                                            });
                            when(q.getResultList())
                                    .thenAnswer(
                                            c -> {
                                                List<Map<String, Object>> rows;
                                                if (sql.startsWith("SELECT is_ranked"))
                                                    rows = List.of(Map.of("is_ranked", mode));
                                                else if (sql.contains("FROM match_participants"))
                                                    rows =
                                                            ratingHistory
                                                                    ? List.of(Map.of("id", 1L))
                                                                    : List.of();
                                                else if (sql.contains(
                                                        "FROM tournament_match_participant_links"))
                                                    rows =
                                                            links
                                                                    ? List.of(Map.of("user_id", 7L))
                                                                    : List.of();
                                                else if (sql.contains(
                                                        "FROM tournament_match_actual_players")) {
                                                    boolean first = "TEAM1".equals(params.get("s"));
                                                    rows =
                                                            List.of(
                                                                    Map.of(
                                                                            "user_id",
                                                                            first ? 7L : 8L,
                                                                            "entry_id",
                                                                            badSelection
                                                                                    ? 999L
                                                                                    : first
                                                                                            ? 901L
                                                                                            : 902L,
                                                                            "request_id",
                                                                            first ? 17L : 18L));
                                                } else throw new AssertionError(sql);
                                                return rows.stream().map(f::tuple).toList();
                                            });
                            return q;
                        });
    }

    JpaTournamentResultStore.Row command() {
        var data = new HashMap<String, Object>();
        data.put("command_id", request.commandId());
        data.put("actor_user_id", 99L);
        data.put("tournament_id", 4L);
        data.put("match_id", 9L);
        data.put("fixture_number", 1L);
        data.put("sport_id", 2L);
        data.put("season_id", 5L);
        data.put("start_command_id", scope.startCommand());
        data.put("generation_fingerprint", scope.generation());
        data.put("team1_entry_id", 901L);
        data.put("team2_entry_id", 902L);
        data.put("home_fair_play", 0L);
        data.put("away_fair_play", -1L);
        data.put("evidence_json", proof);
        return new JpaTournamentResultStore.Row(data);
    }

    void readback() {
        ReflectionTestUtils.invokeMethod(
                store, "verifyUnrankedHistory", command(), request, List.of(7L), List.of(8L));
    }

    @Test
    void typedPolicyRequiresConcreteV12ReadinessAndPreservesRankedPolicy() {
        assertEquals(JpaMatchSeasonCoordinator.UNRANKED_POLICY, store.policy(4));
        mode = 1;
        assertEquals(JpaMatchSeasonCoordinator.POLICY, store.policy(4));
        mode = 2;
        assertThrows(RuntimeException.class, () -> store.policy(4));
    }

    @Test
    void v11OrBooleanStyleStorageCannotAuthorizeUnranked() {
        var old = new JpaTournamentResultStore(f.em, f.lifecycle, f.rosters, (e, m) -> {}, null);
        assertThrows(RuntimeException.class, () -> old.policy(4));
    }

    @Test
    void authenticUnrankedReadbackUsesExplicitOriginalSelectionsWithEmptyRatingFacts() {
        readback();
        verify(f.em, never()).createNativeQuery(anyString());
    }

    @Test
    void fakeZeroRatingFactsAndChangedCanonicalCommandReject() {
        proof =
                json(
                        List.of(
                                "RESULT_EVIDENCE_V2",
                                request.canonical(scope, 0, -1),
                                List.of(List.of("7", "0", "0", "IRON", "0", "0", "0", "0")),
                                List.of(),
                                List.of()));
        assertThrows(RuntimeException.class, this::readback);
        proof = json(List.of("RESULT_EVIDENCE_V2", "changed", List.of(), List.of(), List.of()));
        assertThrows(RuntimeException.class, this::readback);
    }

    @Test
    void unexpectedRankHistoryOrLinkCannotPassAsUnranked() {
        ratingHistory = true;
        assertThrows(RuntimeException.class, this::readback);
        ratingHistory = false;
        links = true;
        assertThrows(RuntimeException.class, this::readback);
    }

    @Test
    void forgedOriginalSelectionAndRankedSnapshotReject() {
        badSelection = true;
        assertThrows(RuntimeException.class, this::readback);
        badSelection = false;
        var original = f.rosters.entry(901);
        when(f.rosters.entry(901))
                .thenReturn(
                        new OfficialEntryMaterializer.Verified(
                                original.receipt(),
                                List.of(new FrozenPlayer(7, 67, 2, true, 17L, 27L, 0, "IRON"))));
        assertThrows(RuntimeException.class, this::readback);
    }
}
