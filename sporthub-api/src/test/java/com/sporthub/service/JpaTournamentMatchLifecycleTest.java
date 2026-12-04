package com.sporthub.service;

import java.time.*;
import java.util.*;
import com.sporthub.entity.*;
import com.sporthubrank.persistence.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JpaTournamentMatchLifecycleTest {
    final JpaTournamentResultStoreTest f = new JpaTournamentResultStoreTest();
    JpaTournamentMatchLifecycle writer;
    Match match;
    Instant at = Instant.parse("2026-11-30T10:00:00Z");
    static final String ID = "00000000-0000-4000-8000-000000000005";

    @BeforeEach
    void setup() {
        f.setup();
        writer = new JpaTournamentMatchLifecycle(f.em, f.lifecycle, f.rosters, null);
        match = new Match();
        var t = new Tournament();
        t.setStartDate(LocalDate.of(2026, 11, 30));
        t.setEndDate(LocalDate.of(2026, 12, 1));
        match.setTournament(t);
        var season = mock(RankSeasonEntity.class);
        when(season.getStartAt()).thenReturn(at.minusSeconds(86400));
        when(season.getEndAt()).thenReturn(at.plusSeconds(86400));
        when(f.em.find(RankSeasonEntity.class, 5L)).thenReturn(season);
    }

    JpaTournamentMatchLifecycle.Command schedule() {
        return new JpaTournamentMatchLifecycle.Command(ID, 1, 22L, at, at.plusSeconds(3600));
    }

    @Test
    void disabledSchemaStopsBeforeUsernameOrLifecycle() {
        clearInvocations(f.em);
        assertThrows(RuntimeException.class, () -> writer.execute(99, 4, 9, schedule()));
        verifyNoInteractions(f.em);
        verify(f.lifecycle, never())
                .lifecycleCommand(any(), anyString(), anyBoolean(), any(), any());
    }

    @Test
    void canonicalUuidVersionMicrosecondAndRangeRejectInvalidInput() {
        assertThrows(
                IllegalArgumentException.class,
                () -> JpaTournamentMatchLifecycle.Command.start("bad", 1));
        assertThrows(
                IllegalArgumentException.class,
                () -> JpaTournamentMatchLifecycle.Command.start(ID, Long.MAX_VALUE));
        assertThrows(
                IllegalArgumentException.class,
                () -> new JpaTournamentMatchLifecycle.Command(ID, 1, 22L, at, at));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new JpaTournamentMatchLifecycle.Command(
                                ID, 1, 22L, at.plusNanos(1), at.plusSeconds(1)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new JpaTournamentMatchLifecycle.Command(ID, 1, null, at, null));
    }

    @Test
    void scheduleIsExactUtcAndStartHasNoClientTimestamp() {
        assertEquals(
                "2026-11-30T10:00:00.000000Z", JpaTournamentMatchLifecycle.utc(schedule().start()));
        assertNull(JpaTournamentMatchLifecycle.Command.start(ID, 2).start());
        assertFalse(JpaTournamentMatchLifecycle.Command.start(ID, 2).schedule());
    }

    @Test
    void validDatesAndSeasonWindowPass() {
        ReflectionTestUtils.invokeMethod(writer, "window", match, schedule(), at, 5L);
        ReflectionTestUtils.invokeMethod(
                writer, "window", match, JpaTournamentMatchLifecycle.Command.start(ID, 2), at, 5L);
    }

    @Test
    void tournamentDateConflictRejects() {
        match.getTournament().setEndDate(LocalDate.of(2026, 11, 29));
        assertThrows(
                RuntimeException.class,
                () ->
                        ReflectionTestUtils.invokeMethod(
                                writer, "window", match, schedule(), at, 5L));
    }

    @Test
    void seasonWindowConflictAndMissingSeasonReject() {
        var c = new JpaTournamentMatchLifecycle.Command(ID, 1, 22L, at, at.plusSeconds(90000));
        assertThrows(
                RuntimeException.class,
                () -> ReflectionTestUtils.invokeMethod(writer, "window", match, c, at, 5L));
        when(f.em.find(RankSeasonEntity.class, 5L)).thenReturn(null);
        assertThrows(
                RuntimeException.class,
                () ->
                        ReflectionTestUtils.invokeMethod(
                                writer, "window", match, schedule(), at, 5L));
    }

    @Test
    void shortSameDaySeasonAdmitsScheduleAndStartOnlyAtExactInstants() {
        var season = mock(RankSeasonEntity.class);
        when(season.getStartAt()).thenReturn(at);
        when(season.getEndAt()).thenReturn(at.plusSeconds(3600));
        when(f.em.find(RankSeasonEntity.class, 5L)).thenReturn(season);
        assertDoesNotThrow(
                () ->
                        ReflectionTestUtils.invokeMethod(
                                writer, "window", match, schedule(), at, 5L));
        assertDoesNotThrow(
                () ->
                        ReflectionTestUtils.invokeMethod(
                                writer,
                                "window",
                                match,
                                JpaTournamentMatchLifecycle.Command.start(ID, 2),
                                at.plusSeconds(1),
                                5L));
        assertThrows(
                RuntimeException.class,
                () ->
                        ReflectionTestUtils.invokeMethod(
                                writer,
                                "window",
                                match,
                                JpaTournamentMatchLifecycle.Command.start(ID, 2),
                                at.minusNanos(1000),
                                5L));
        assertThrows(
                RuntimeException.class,
                () ->
                        ReflectionTestUtils.invokeMethod(
                                writer,
                                "window",
                                match,
                                JpaTournamentMatchLifecycle.Command.start(ID, 2),
                                at.plusSeconds(3600),
                                5L));
    }

    @Test
    void noRuntimeBeanOrSyntheticReceiptFactoryIsRegistered() {
        assertFalse(
                JpaTournamentMatchLifecycle.class.isAnnotationPresent(
                        org.springframework.stereotype.Component.class));
        assertFalse(
                JpaTournamentMatchLifecycle.class.isAnnotationPresent(
                        org.springframework.context.annotation.Configuration.class));
        assertTrue(JpaTournamentMatchLifecycle.Command.start(ID, 2).commandId().equals(ID));
    }

    JpaTournamentResultStore.StartProof proof() {
        var r =
                new TournamentStartWriter.Result(
                        TournamentStartWriter.PROTOCOL,
                        JpaTournamentResultStoreTest.START,
                        "4",
                        "2",
                        "B".repeat(64),
                        JpaTournamentResultStoreTest.GEN,
                        at,
                        null,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of());
        return new JpaTournamentResultStore.StartProof(
                r, null, new JpaTournamentResultStore.Row(Map.of()));
    }

    JpaTournamentMatchLifecycle.Context context(String version, String status) {
        return new JpaTournamentMatchLifecycle.Context(
                "C".repeat(64), "4", "9", version, status, null);
    }

    @Test
    void absentCommandRequiresUnchangedVersionAndLifecycleAndDoesNotWrite() {
        ReflectionTestUtils.setField(writer, "ledger", f.store);
        assertEquals(
                "NOT_APPLIED",
                writer.reconcileRead(99, 4, 9, proof(), context("1", "CREATED"), ID, "schedule", 1)
                        .outcome());
        assertEquals(
                "NOT_APPLIED",
                writer.reconcileRead(
                                99, 4, 9, proof(), context("2", "SCHEDULED"), ID, "schedule", 1)
                        .outcome());
        assertEquals(
                "UNRESOLVED",
                writer.reconcileRead(99, 4, 9, proof(), context("1", "CREATED"), ID, "start", 2)
                        .outcome());
        assertEquals(
                "UNRESOLVED",
                writer.reconcileRead(
                                99, 4, 9, proof(), context("1", "IN_PROGRESS"), ID, "schedule", 1)
                        .outcome());
        assertEquals(
                "NOT_APPLIED",
                writer.reconcileRead(99, 4, 9, proof(), context("2", "SCHEDULED"), ID, "start", 2)
                        .outcome());
        verify(f.em, never()).createNativeQuery(anyString());
        verify(f.em, never()).flush();
    }

    @Test
    void committedLookupChecksActorScopeOperationVersionFingerprintAndImmutableReceipt()
            throws Exception {
        ReflectionTestUtils.setField(writer, "ledger", f.store);
        var c = f.command("SCHEDULE", 1, null);
        String id = (String) c.get("command_id");
        var read =
                writer.reconcileRead(
                        99, 4, 9, proof(), context("2", "SCHEDULED"), id, "schedule", 1);
        assertEquals("APPLIED", read.outcome());
        assertEquals(id, read.receipt().commandId());
        assertThrows(
                RuntimeException.class,
                () ->
                        writer.reconcileRead(
                                98, 4, 9, proof(), context("2", "SCHEDULED"), id, "schedule", 1));
        assertThrows(
                RuntimeException.class,
                () ->
                        writer.reconcileRead(
                                99, 5, 9, proof(), context("2", "SCHEDULED"), id, "schedule", 1));
        assertThrows(
                RuntimeException.class,
                () ->
                        writer.reconcileRead(
                                99, 4, 10, proof(), context("2", "SCHEDULED"), id, "schedule", 1));
        assertThrows(
                RuntimeException.class,
                () ->
                        writer.reconcileRead(
                                99, 4, 9, proof(), context("2", "SCHEDULED"), id, "start", 1));
        assertThrows(
                RuntimeException.class,
                () ->
                        writer.reconcileRead(
                                99, 4, 9, proof(), context("2", "SCHEDULED"), id, "schedule", 2));
        c.put("generation_fingerprint", "D".repeat(64));
        assertThrows(
                RuntimeException.class,
                () ->
                        writer.reconcileRead(
                                99, 4, 9, proof(), context("2", "SCHEDULED"), id, "schedule", 1));
        c.put("generation_fingerprint", JpaTournamentResultStoreTest.GEN);
        c.put("court_id", 999L);
        assertThrows(
                RuntimeException.class,
                () ->
                        writer.reconcileRead(
                                99, 4, 9, proof(), context("2", "SCHEDULED"), id, "schedule", 1));
        c.put("court_id", 22L);
        f.receipts.clear();
        assertThrows(
                RuntimeException.class,
                () ->
                        writer.reconcileRead(
                                99, 4, 9, proof(), context("2", "SCHEDULED"), id, "schedule", 1));
        verify(f.em, never()).createNativeQuery(anyString());
    }

    @Test
    void contextComesFromSharedOwnerAndActualServerSchemaAndStartGeneration() {
        var ledger = spy(f.store);
        ReflectionTestUtils.setField(writer, "ledger", ledger);
        doNothing().when(ledger).requireSchema();
        doReturn(proof()).when(ledger).startProof(4);
        doReturn(new JpaTournamentResultStore.Row(Map.of("username", "manager")))
                .when(ledger)
                .one(
                        "SELECT username FROM users WHERE id=:actor AND BINARY status='ACTIVE'",
                        "actor",
                        99L);
        doReturn(List.of())
                .when(ledger)
                .rows("SELECT * FROM tournament_match_states WHERE match_id=:m", "m", 9L);
        var physical = new JpaTournamentResultStore.Row(Map.of());
        doReturn(physical)
                .when(ledger)
                .one("SELECT * FROM matches WHERE id=:m AND tournament_id=:t", "m", 9L, "t", 4L);
        doReturn(
                        new JpaTournamentResultStore.MatchRead(
                                "4", "9", "1", "CREATED", "GROUP", "901", "902", null, null))
                .when(ledger)
                .readUnadmitted(4, 9, proof(), physical);
        String sql = "SELECT DATABASE() AS schema_name,@@server_uuid AS server_uuid";
        doReturn(
                        new JpaTournamentResultStore.Row(
                                Map.of("schema_name", "test02", "server_uuid", "server-a")))
                .when(ledger)
                .one(sql);
        when(f.lifecycle.readResultEvidence(eq(9L), eq("manager"), any()))
                .thenAnswer(c -> ((java.util.function.Supplier<?>) c.getArgument(2)).get());
        var a = writer.context(99, 4, 9);
        doReturn(
                        new JpaTournamentResultStore.Row(
                                Map.of("schema_name", "test03", "server_uuid", "server-a")))
                .when(ledger)
                .one(sql);
        var b = writer.context(99, 4, 9);
        assertNotEquals(a.identity(), b.identity());
        assertThrows(
                RuntimeException.class,
                () -> writer.inspectCommand(99, 4, 9, ID, "schedule", 1, a.identity()));
        when(f.lifecycle.readResultEvidence(eq(9L), eq("manager"), any()))
                .thenThrow(new SecurityException("PERSISTED_MATCH_PERMISSION_REQUIRED"));
        assertThrows(SecurityException.class, () -> writer.context(99, 4, 9));
        verify(f.lifecycle, never())
                .lifecycleCommand(any(), anyString(), anyBoolean(), any(), any());
        verify(f.em, never()).createNativeQuery(anyString());
    }

    @Test
    void canonicalScheduleMatchesFixedVectorAndLedgerReader() throws Exception {
        var receipt =
                new TournamentStartWriter.Result(
                        TournamentStartWriter.PROTOCOL,
                        JpaTournamentResultStoreTest.START,
                        "4",
                        "2",
                        "B".repeat(64),
                        JpaTournamentResultStoreTest.GEN,
                        at.minusSeconds(30),
                        null,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of());
        var proof =
                new JpaTournamentResultStore.StartProof(
                        receipt, null, new JpaTournamentResultStore.Row(Map.of()));
        var state =
                new JpaTournamentResultStore.Row(
                        Map.of("fixture_number", 1L, "sport_id", 2L, "season_id", 5L));
        var a = new TournamentTeam();
        a.setId(901L);
        var b = new TournamentTeam();
        b.setId(902L);
        match.setTeam1TournamentTeam(a);
        match.setTeam2TournamentTeam(b);
        String canonical =
                ReflectionTestUtils.invokeMethod(
                        writer, "canonical", schedule(), 99L, 4L, 9L, proof, state, match);
        assertEquals(
                "2A58A2863E11448AFB30A0442B7434ECE7C7F1A54B710D06F0397A9DA1E019C2",
                com.sporthub.domain.tournament.TournamentMatchResultCommand.digest(canonical));
        var values = new HashMap<String, Object>();
        values.put("operation", "SCHEDULE");
        values.put("command_id", ID);
        values.put("actor_user_id", 99L);
        values.put("tournament_id", 4L);
        values.put("match_id", 9L);
        values.put("fixture_number", 1L);
        values.put("sport_id", 2L);
        values.put("season_id", 5L);
        values.put("start_command_id", JpaTournamentResultStoreTest.START);
        values.put("generation_fingerprint", JpaTournamentResultStoreTest.GEN);
        values.put("expected_version", 1L);
        values.put("team1_entry_id", 901L);
        values.put("team2_entry_id", 902L);
        values.put("court_id", 22L);
        values.put("scheduled_start_at", LocalDateTime.ofInstant(at, ZoneOffset.UTC));
        values.put(
                "scheduled_end_at", LocalDateTime.ofInstant(at.plusSeconds(3600), ZoneOffset.UTC));
        assertEquals(
                com.sporthub.domain.tournament.TournamentMatchResultCommand.digest(canonical),
                f.store.commandFingerprint(new JpaTournamentResultStore.Row(values)));
        values.put("operation", "START");
        values.put("court_id", null);
        values.put("scheduled_start_at", null);
        values.put("scheduled_end_at", null);
        var start = JpaTournamentMatchLifecycle.Command.start(ID, 1);
        String intent =
                ReflectionTestUtils.invokeMethod(
                        writer, "canonical", start, 99L, 4L, 9L, proof, state, match);
        assertEquals(
                com.sporthub.domain.tournament.TournamentMatchResultCommand.digest(intent),
                f.store.commandFingerprint(new JpaTournamentResultStore.Row(values)));
    }
}
