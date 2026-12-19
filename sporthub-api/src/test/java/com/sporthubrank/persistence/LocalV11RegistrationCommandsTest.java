package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.domain.ranking.RankCreationPolicy.*;
import com.sporthub.domain.tournament.SeasonRegistrationProtocol.Command;
import com.sporthub.entity.*;
import com.sporthub.enums.*;
import com.sporthub.exception.*;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import java.util.function.Function;
import org.junit.jupiter.api.*;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;

class LocalV11RegistrationCommandsTest {
    EntityManager em;
    JpaTransactionManager manager;
    RegistrationWorkflowV2 writer;
    Tournament tournament;
    boolean grant = true, missingBinding = false, recovery = false, found = true;
    Map<String, Object> request, accepted;
    List<Map<String, Object>> history = List.of();
    List<Map<String, Object>> receipts = List.of();
    final List<String> writes = new ArrayList<>();
    final Map<String, Object> parameters = new HashMap<>();
    final Instant now = Instant.parse("2026-11-30T12:00:00Z");
    final String uuid = "66c895b4-ea30-4ef4-8019-27ac86c6f98d";

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        em = mock(EntityManager.class);
        var emf = mock(EntityManagerFactory.class);
        when(em.getEntityManagerFactory()).thenReturn(emf);
        when(emf.getProperties()).thenReturn(Map.of("hibernate.jdbc.time_zone", "UTC"));
        when(em.isJoinedToTransaction()).thenReturn(true);
        when(em.isOpen()).thenReturn(true);
        manager = mock(JpaTransactionManager.class);
        when(manager.getEntityManagerFactory()).thenReturn(emf);
        when(manager.getDataSource()).thenReturn(mock(javax.sql.DataSource.class));
        when(manager.getTransaction(any()))
                .thenAnswer(
                        i -> {
                            TransactionSynchronizationManager.setActualTransactionActive(true);
                            TransactionSynchronizationManager.initSynchronization();
                            TransactionSynchronizationManager.bindResource(
                                    emf, new org.springframework.orm.jpa.EntityManagerHolder(em));
                            return new SimpleTransactionStatus(true);
                        });
        doAnswer(
                        i -> {
                            TransactionSynchronizationManager.setActualTransactionActive(false);
                            TransactionSynchronizationManager.unbindResourceIfPossible(emf);
                            TransactionSynchronizationManager.clearSynchronization();
                            return null;
                        })
                .when(manager)
                .commit(any());
        doAnswer(
                        i -> {
                            TransactionSynchronizationManager.setActualTransactionActive(false);
                            TransactionSynchronizationManager.unbindResourceIfPossible(emf);
                            TransactionSynchronizationManager.clearSynchronization();
                            return null;
                        })
                .when(manager)
                .rollback(any());
        var sport = new Sport();
        sport.setId(6L);
        sport.setStatus(SportStatus.ACTIVE);
        when(em.find(Sport.class, 6L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(sport);
        var user = new User();
        user.setId(21L);
        user.setStatus(UserStatus.ACTIVE);
        when(em.find(User.class, 21L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(user);
        var owner = new User();
        owner.setId(22L);
        owner.setStatus(UserStatus.ACTIVE);
        when(em.find(User.class, 22L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(owner);
        tournament = new Tournament();
        tournament.setId(2L);
        tournament.setSport(sport);
        tournament.setCreatedBy(user);
        tournament.setRanked(false);
        tournament.setMaxTeams(3);
        tournament.setStatus("UPCOMING");
        tournament.setRegistrationStart(LocalDate.of(2026, 11, 30));
        tournament.setRegistrationEnd(LocalDate.of(2026, 12, 1));
        tournament.setStartDate(LocalDate.of(2026, 12, 2));
        tournament.setEndDate(LocalDate.of(2026, 12, 3));
        when(em.find(Tournament.class, 2L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(tournament);
        var team = new Team();
        team.setId(3L);
        team.setSport(sport);
        team.setOwnerUser(owner);
        team.setStatus("ACTIVE");
        when(em.find(Team.class, 3L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(team);
        var season = mock(RankSeasonEntity.class);
        when(season.getId()).thenReturn(9L);
        when(season.snapshot())
                .thenReturn(
                        new Season(
                                9,
                                6,
                                SeasonStatus.ACTIVE,
                                2,
                                now.minusSeconds(86400),
                                now.plusSeconds(86400 * 5),
                                now.minusSeconds(86400)));
        when(em.createQuery(anyString(), any(Class.class)))
                .thenAnswer(
                        i -> {
                            String sql = i.getArgument(0);
                            var q = mock(TypedQuery.class, RETURNS_SELF);
                            when(q.getResultList())
                                    .thenReturn(
                                            sql.startsWith("select s from RankSeasonEntity")
                                                    ? List.of(season)
                                                    : List.of());
                            return q;
                        });
        when(em.createNativeQuery(anyString(), eq(Tuple.class)))
                .thenAnswer(
                        i -> {
                            String sql = i.getArgument(0);
                            var q = mock(Query.class, RETURNS_SELF);
                            when(q.getResultList())
                                    .thenAnswer(j -> rows(sql).stream().map(this::tuple).toList());
                            return q;
                        });
        when(em.createNativeQuery(anyString()))
                .thenAnswer(
                        i -> {
                            String sql = i.getArgument(0);
                            var p = new HashMap<String, Object>();
                            var q = mock(Query.class, RETURNS_SELF);
                            when(q.setParameter(anyString(), any()))
                                    .thenAnswer(
                                            j -> {
                                                p.put(j.getArgument(0), j.getArgument(1));
                                                return q;
                                            });
                            when(q.getResultList())
                                    .thenAnswer(
                                            j ->
                                                    sql.contains("FROM users")
                                                                    || sql.contains(
                                                                                    "FROM permissions")
                                                                            && grant
                                                            ? List.of(21L)
                                                            : List.of());
                            when(q.executeUpdate())
                                    .thenAnswer(
                                            j -> {
                                                writes.add(sql);
                                                parameters.putAll(p);
                                                return 1;
                                            });
                            return q;
                        });
        writer =
                new RegistrationWorkflowV2(
                        em, new WorkflowTransaction(em, manager), Clock.fixed(now, ZoneOffset.UTC));
    }

    @AfterEach
    void cleanup() {
        TransactionSynchronizationManager.unbindResourceIfPossible(em.getEntityManagerFactory());
        if (TransactionSynchronizationManager.isSynchronizationActive())
            TransactionSynchronizationManager.clearSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    Map<String, Object> row(Object... pairs) {
        var r = new HashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) r.put((String) pairs[i], pairs[i + 1]);
        return r;
    }

    List<Map<String, Object>> rows(String sql) {
        if (recovery) {
            if (sql.startsWith("SELECT * FROM tournament_registration_requests"))
                return List.of(request);
            if (sql.contains("FROM registration_workflow_commands WHERE command_id"))
                return found ? List.of(accepted) : List.of();
            if (sql.contains("FROM registration_workflow_commands WHERE request_id"))
                return history;
            if (sql.startsWith("SELECT n.user_id")) return List.of(row("user_id", 21L));
            if (sql.startsWith("SELECT nominated_by"))
                return List.of(
                        row("nominated_by", 22L, "nominated_at", java.sql.Timestamp.from(now)));
        }
        if (sql.equals("SELECT t.sport_id FROM tournaments t WHERE t.id=:id")
                || sql.equals("SELECT sport_id FROM tournaments WHERE id=:id"))
            return List.of(row("sport_id", 6L));
        if (sql.contains("SELECT owner_user_id")) return List.of(row("owner_user_id", 22L));
        if (sql.contains("FROM tournament_season_bindings"))
            return missingBinding
                    ? List.of()
                    : List.of(
                            row(
                                    "season_id",
                                    9L,
                                    "close_version",
                                    1L,
                                    "registration_closed_at",
                                    null));
        if (sql.contains("FROM tournament_registration_closures")) return receipts;
        if (sql.startsWith("SELECT max_teams")) return List.of(row("max_teams", 3L));
        if (sql.startsWith("SELECT COUNT(*)")) return List.of(row("value", 0L));
        if (sql.contains("FROM permissions")) return grant ? List.of(row("id", 1L)) : List.of();
        return List.of();
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    Tuple tuple(Map<String, Object> values) {
        var t = mock(Tuple.class);
        var elements = new ArrayList<TupleElement<?>>();
        for (var e : values.entrySet()) {
            var c = mock(TupleElement.class);
            when(c.getAlias()).thenReturn(e.getKey());
            elements.add(c);
            when(t.get(c)).thenReturn(e.getValue());
        }
        when(t.getElements()).thenReturn(elements);
        return t;
    }

    Command close(long version) {
        return new Command(uuid, "CLOSE_REGISTRATION", 2, 0, version, List.of(), null);
    }

    @Test
    void preparationReturnsAuthoritativeRosterBoundsWithoutInventingOwnerMembershipOrWriting() {
        tournament.setMinPlayersPerTeam(2);
        tournament.setMaxPlayersPerTeam(4);
        var result = writer.prepare(22, 2, 3);
        assertEquals("9", result.seasonId());
        assertEquals(2, result.minimum());
        assertEquals(4, result.maximum());
        assertTrue(result.players().isEmpty());
        assertEquals(now, result.observedAt());
        assertTrue(writes.isEmpty());
        verify(em, never()).persist(any());
        verify(manager).commit(any());
    }

    @Test
    void preparationRejectsWrongOwnerRevokedGrantAndClosedWindowWithoutMutations() {
        assertThrows(SecurityException.class, () -> writer.prepare(21, 2, 3));
        grant = false;
        assertThrows(SecurityException.class, () -> writer.prepare(22, 2, 3));
        grant = true;
        tournament.setRegistrationEnd(LocalDate.of(2026, 11, 29));
        assertThrows(ConflictException.class, () -> writer.prepare(22, 2, 3));
        assertTrue(writes.isEmpty());
    }

    @Test
    void preparationRejectsMissingBindingAndWrongSport() {
        missingBinding = true;
        assertThrows(ResourceNotFoundException.class, () -> writer.prepare(22, 2, 3));
        missingBinding = false;
        var other = new Sport();
        other.setId(8L);
        tournament.setSport(other);
        assertThrows(ConflictException.class, () -> writer.prepare(22, 2, 3));
        assertTrue(writes.isEmpty());
    }

    @Test
    void rankedPreparationOnVietnameseOpeningDayStillRequiresTheUtcOpeningInstant() {
        Instant requestTime = Instant.parse("2026-12-03T21:37:48Z");
        LocalDate registrationDate = LocalDate.of(2026, 12, 4);
        tournament.setRanked(true);
        tournament.setRegistrationStart(registrationDate);
        tournament.setRegistrationEnd(registrationDate);
        tournament.setStartDate(registrationDate);
        tournament.setEndDate(registrationDate);
        var transaction = new WorkflowTransaction(em, manager);
        var before =
                new RegistrationWorkflowV2(
                        em, transaction, Clock.fixed(requestTime, ZoneOffset.UTC));
        assertEquals(
                "REGISTRATION_NOT_OPEN_YET",
                assertThrows(ConflictException.class, () -> before.prepare(22, 2, 3)).getMessage());
        var opens =
                new RegistrationWorkflowV2(
                        em,
                        transaction,
                        Clock.fixed(Instant.parse("2026-12-04T00:00:00Z"), ZoneOffset.UTC));
        assertEquals("9", opens.prepare(22, 2, 3).seasonId());
        assertTrue(writes.isEmpty());
    }

    @Test
    @SuppressWarnings("unchecked")
    void preparationRejectsActiveLabelWithoutTrustedMembershipAudits() {
        TypedQuery<Long> ids = mock(TypedQuery.class, RETURNS_SELF);
        when(ids.getResultList()).thenReturn(List.of(21L));
        when(em.createQuery(startsWith("select m.userId"), eq(Long.class))).thenReturn(ids);
        var m = mock(TeamMembershipEntity.class);
        when(m.getUserId()).thenReturn(21L);
        when(m.getId()).thenReturn(5L);
        when(m.getInvitationGeneration()).thenReturn(1L);
        when(m.getStatus()).thenReturn(com.sporthub.domain.team.TeamMembershipPolicy.Status.ACTIVE);
        TypedQuery<TeamMembershipEntity> members = mock(TypedQuery.class, RETURNS_SELF);
        when(members.getResultList()).thenReturn(List.of(m));
        when(em.createQuery(
                        startsWith("select m from TeamMembershipEntity"),
                        eq(TeamMembershipEntity.class)))
                .thenReturn(members);
        assertEquals(
                "TRUSTED_MEMBERSHIP_AUDITS_REQUIRED",
                assertThrows(ConflictException.class, () -> writer.prepare(22, 2, 3)).getMessage());
        assertTrue(writes.isEmpty());
        verify(manager).rollback(any());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    @SuppressWarnings("unchecked")
    void preparationVerifiesRealConsentDigestAndGenerationWithoutCreatingRank(boolean ranked) {
        tournament.setRanked(ranked);
        var team = new com.sporthub.domain.team.TeamMembershipPolicy.Team(3, 22, true);
        var owner = new com.sporthub.domain.team.TeamMembershipPolicy.Account(22, true);
        var user = new com.sporthub.domain.team.TeamMembershipPolicy.Account(21, true);
        var invite =
                com.sporthub.domain.team.TeamMembershipPolicy.decide(
                        com.sporthub.domain.team.TeamMembershipPolicy.Operation.INVITE,
                        team,
                        owner,
                        user,
                        null,
                        0,
                        0);
        var time = now.minusSeconds(60);
        var m = TeamMembershipEntity.initial(invite, 22, time);
        org.springframework.test.util.ReflectionTestUtils.setField(m, "id", 121L);
        var ic =
                new JpaTeamMembershipWriter.Command(
                        "00000000-0000-4000-8000-000000000001",
                        com.sporthub.domain.team.TeamMembershipPolicy.Operation.INVITE,
                        3,
                        21,
                        0,
                        0,
                        null);
        var ia =
                TeamMembershipAuditEntity.capture(
                        m,
                        invite,
                        22,
                        ic.commandId(),
                        JpaTeamMembershipWriter.fingerprint(ic, 22),
                        null,
                        time);
        org.springframework.test.util.ReflectionTestUtils.setField(ia, "id", 101L);
        var accept =
                com.sporthub.domain.team.TeamMembershipPolicy.decide(
                        com.sporthub.domain.team.TeamMembershipPolicy.Operation.ACCEPT,
                        team,
                        user,
                        user,
                        m.snapshot(),
                        1,
                        1);
        m.apply(accept, 21, time.plusSeconds(1));
        var ac =
                new JpaTeamMembershipWriter.Command(
                        "00000000-0000-4000-8000-000000000002",
                        com.sporthub.domain.team.TeamMembershipPolicy.Operation.ACCEPT,
                        3,
                        21,
                        1,
                        1,
                        null);
        var aa =
                TeamMembershipAuditEntity.capture(
                        m,
                        accept,
                        21,
                        ac.commandId(),
                        JpaTeamMembershipWriter.fingerprint(ac, 21),
                        null,
                        time.plusSeconds(1));
        org.springframework.test.util.ReflectionTestUtils.setField(aa, "id", 102L);
        TypedQuery<Long> ids = mock(TypedQuery.class, RETURNS_SELF);
        when(ids.getResultList()).thenReturn(List.of(21L));
        when(em.createQuery(startsWith("select m.userId"), eq(Long.class))).thenReturn(ids);
        TypedQuery<TeamMembershipEntity> members = mock(TypedQuery.class, RETURNS_SELF);
        when(members.getResultList()).thenReturn(List.of(m));
        when(em.createQuery(
                        startsWith("select m from TeamMembershipEntity"),
                        eq(TeamMembershipEntity.class)))
                .thenReturn(members);
        TypedQuery<TeamMembershipAuditEntity> audits = mock(TypedQuery.class, RETURNS_SELF);
        when(audits.getResultList()).thenReturn(List.of(ia, aa));
        when(em.createQuery(anyString(), eq(TeamMembershipAuditEntity.class))).thenReturn(audits);
        var result = writer.prepare(22, 2, 3);
        assertEquals(
                List.of(new RegistrationWorkflowV2.EligiblePlayer("21", "121", "1")),
                result.players());
        assertTrue(writes.isEmpty());
        verify(em, never()).persist(any());
        em.find(User.class, 21L, LockModeType.PESSIMISTIC_WRITE).setStatus(UserStatus.INACTIVE);
        assertTrue(writer.prepare(22, 2, 3).players().isEmpty());
        em.find(User.class, 21L, LockModeType.PESSIMISTIC_WRITE).setStatus(UserStatus.ACTIVE);
        org.springframework.test.util.ReflectionTestUtils.setField(
                aa, "commandFingerprint", "F".repeat(64));
        assertEquals(
                "INVALID_MEMBERSHIP_DIGEST",
                assertThrows(ConflictException.class, () -> writer.prepare(22, 2, 3)).getMessage());
    }

    @Test
    void closePersistsScopedCommandAndVersionBeforeOwningCommit() {
        var receipt = writer.closeRegistration(21, 2, close(1));
        assertEquals("2", receipt.version());
        assertEquals("9", receipt.seasonId());
        assertEquals(uuid, receipt.commandId());
        assertEquals(2, writes.size());
        assertTrue(writes.get(0).startsWith("UPDATE tournament_season_bindings"));
        assertTrue(writes.get(1).startsWith("INSERT INTO tournament_registration_closures"));
        assertEquals(uuid, parameters.get("command"));
        assertEquals(21L, parameters.get("actor"));
        var order = inOrder(em, manager);
        order.verify(em).flush();
        order.verify(manager).commit(any());
        verify(em, never()).persist(any());
    }

    @Test
    void revokedGrantAndMissingBindingRejectWithoutWriting() {
        grant = false;
        assertThrows(SecurityException.class, () -> writer.closeRegistration(21, 2, close(1)));
        assertTrue(writes.isEmpty());
        grant = true;
        missingBinding = true;
        assertThrows(
                ResourceNotFoundException.class, () -> writer.closeRegistration(21, 2, close(1)));
        assertTrue(writes.isEmpty());
        verify(manager, times(2)).rollback(any());
    }

    @Test
    void staleCloseAndNonUpcomingTournamentReject() {
        assertThrows(ConflictException.class, () -> writer.closeRegistration(21, 2, close(2)));
        tournament.setStatus("ONGOING");
        assertThrows(ConflictException.class, () -> writer.closeRegistration(21, 2, close(1)));
        assertTrue(writes.isEmpty());
    }

    @Test
    void conflictingOriginalCommandRejectsWithoutChangingBinding() {
        receipts =
                List.of(
                        row(
                                "tournament_id",
                                2L,
                                "actor_user_id",
                                21L,
                                "command_fingerprint",
                                "F".repeat(64),
                                "expected_version",
                                1L));
        assertThrows(ConflictException.class, () -> writer.closeRegistration(21, 2, close(1)));
        assertTrue(writes.isEmpty());
        verify(manager).rollback(any());
    }

    @Test
    void commitFailureNeverReturnsSuccessOrRetries() {
        doThrow(new TransactionSystemException("synthetic uncertain commit"))
                .when(manager)
                .commit(any());
        assertThrows(
                TransactionSystemException.class, () -> writer.closeRegistration(21, 2, close(1)));
        verify(manager, times(1)).getTransaction(any());
        verify(manager, times(1)).commit(any());
        assertEquals(2, writes.size());
    }

    Map<String, Object> nominationEvent(String id, String operation, long previous, long version)
            throws Exception {
        var command =
                new Command(
                        id,
                        operation,
                        operation.equals("SUBMIT") ? 2 : 90,
                        operation.equals("SUBMIT") ? 3 : 0,
                        previous,
                        List.of(21L),
                        null);
        String digest = command.fingerprint(22, 2, 6, 9);
        var receipt =
                new com.sporthub.domain.tournament.SeasonRegistrationProtocol.Receipt(
                        "SEASON_REGISTRATION_V2",
                        id,
                        operation,
                        digest,
                        id,
                        "90",
                        "2",
                        "3",
                        "9",
                        previous == 0 ? null : "PENDING",
                        "PENDING",
                        previous,
                        version,
                        version,
                        now,
                        null,
                        null,
                        List.of());
        return row(
                "command_id",
                id,
                "operation",
                operation,
                "command_fingerprint",
                digest,
                "actor_user_id",
                22L,
                "request_id",
                90L,
                "expected_version",
                previous,
                "resulting_version",
                version,
                "receipt_json",
                new com.fasterxml.jackson.databind.ObjectMapper()
                        .findAndRegisterModules()
                        .writeValueAsString(receipt),
                "occurred_at",
                java.sql.Timestamp.from(now));
    }

    void recoveryFixture() throws Exception {
        recovery = true;
        accepted = nominationEvent(uuid, "SUBMIT", 0, 1);
        history = List.of(accepted);
        request =
                row(
                        "id",
                        90L,
                        "tournament_id",
                        2L,
                        "team_id",
                        3L,
                        "sport_id",
                        6L,
                        "season_id",
                        9L,
                        "is_ranked",
                        false,
                        "version",
                        1L,
                        "nomination_version",
                        1L,
                        "status",
                        "PENDING",
                        "submitted_by",
                        22L,
                        "submitted_at",
                        java.sql.Timestamp.from(now));
    }

    @Test
    void recoveryReturnsOnlyOriginalCommittedReceiptAndNominationsWithoutMutation()
            throws Exception {
        recoveryFixture();
        var result = writer.recoverNomination(22, 2, 3, uuid);
        assertEquals(uuid, result.receipt().commandId());
        assertEquals(List.of("21"), result.memberUserIds());
        assertEquals(1, result.receipt().version());
        assertTrue(writes.isEmpty());
        verify(em, never()).persist(any());
        verify(em, never()).merge(any());
        verify(manager).commit(any());
    }

    @Test
    void recoveryPreservesHistoricalSubmitAndAmendVersions() throws Exception {
        recoveryFixture();
        var first = accepted;
        String amend = "66c895b4-ea30-4ef4-8019-27ac86c6f98e";
        var second = nominationEvent(amend, "AMEND", 1, 2);
        history = List.of(first, second);
        request.put("version", 2L);
        request.put("nomination_version", 2L);
        assertEquals(1, writer.recoverNomination(22, 2, 3, uuid).receipt().version());
        accepted = second;
        assertEquals(2, writer.recoverNomination(22, 2, 3, amend).receipt().nominationVersion());
        assertTrue(writes.isEmpty());
    }

    @Test
    void recoveryRejectsOtherOwnerRevocationAndInactiveActor() throws Exception {
        recoveryFixture();
        assertThrows(SecurityException.class, () -> writer.recoverNomination(21, 2, 3, uuid));
        grant = false;
        assertThrows(SecurityException.class, () -> writer.recoverNomination(22, 2, 3, uuid));
        grant = true;
        em.find(User.class, 22L, LockModeType.PESSIMISTIC_WRITE).setStatus(UserStatus.INACTIVE);
        assertThrows(SecurityException.class, () -> writer.recoverNomination(22, 2, 3, uuid));
        assertTrue(writes.isEmpty());
    }

    @Test
    void recoveryRejectsUnknownCommandAndIncompleteHistory() throws Exception {
        recoveryFixture();
        found = false;
        assertThrows(
                ResourceNotFoundException.class, () -> writer.recoverNomination(22, 2, 3, uuid));
        found = true;
        history = List.of();
        assertThrows(ConflictException.class, () -> writer.recoverNomination(22, 2, 3, uuid));
        assertTrue(writes.isEmpty());
    }

    @Test
    void recoveryRejectsForgedRoutingAndCommandIdentity() throws Exception {
        for (String field : List.of("tournament_id", "team_id", "sport_id", "season_id")) {
            recoveryFixture();
            request.put(field, 999L);
            assertThrows(
                    ConflictException.class, () -> writer.recoverNomination(22, 2, 3, uuid), field);
        }
        for (String field : List.of("actor_user_id", "request_id")) {
            recoveryFixture();
            accepted.put(field, 999L);
            assertThrows(
                    ConflictException.class, () -> writer.recoverNomination(22, 2, 3, uuid), field);
        }
        recoveryFixture();
        assertThrows(
                ConflictException.class,
                () -> writer.recoverNomination(22, 2, 3, "66c895b4-ea30-4ef4-8019-27ac86c6f98f"));
        assertTrue(writes.isEmpty());
    }

    @Test
    void recoveryRejectsCorruptReceiptFingerprintAuditAndHistoricalIntent() throws Exception {
        for (String bad : List.of("null", "{}", "not-json")) {
            recoveryFixture();
            accepted.put("receipt_json", bad);
            assertThrows(ConflictException.class, () -> writer.recoverNomination(22, 2, 3, uuid));
        }
        recoveryFixture();
        accepted.put("command_fingerprint", "F".repeat(64));
        assertThrows(ConflictException.class, () -> writer.recoverNomination(22, 2, 3, uuid));
        recoveryFixture();
        accepted.put(
                "receipt_json",
                accepted.get("receipt_json")
                        .toString()
                        .replace(
                                "\"auditId\":\"" + uuid,
                                "\"auditId\":\"66c895b4-ea30-4ef4-8019-27ac86c6f98f"));
        assertThrows(ConflictException.class, () -> writer.recoverNomination(22, 2, 3, uuid));
        recoveryFixture();
        accepted.put("expected_version", 1L);
        assertThrows(ConflictException.class, () -> writer.recoverNomination(22, 2, 3, uuid));
        assertTrue(writes.isEmpty());
    }

    @Test
    void recoveryRejectsNonNominationAndMalformedUuidWithoutExecutingCommands() throws Exception {
        recoveryFixture();
        accepted.put("operation", "APPROVE");
        assertThrows(ConflictException.class, () -> writer.recoverNomination(22, 2, 3, uuid));
        assertThrows(
                IllegalArgumentException.class, () -> writer.recoverNomination(22, 2, 3, "../bad"));
        assertTrue(writes.isEmpty());
    }

    @Test
    void recoveryPropagatesCommitFailureWithoutRetryOrReceipt() throws Exception {
        recoveryFixture();
        doThrow(new TransactionSystemException("uncertain read completion"))
                .when(manager)
                .commit(any());
        assertThrows(
                TransactionSystemException.class, () -> writer.recoverNomination(22, 2, 3, uuid));
        verify(manager, times(1)).getTransaction(any());
        assertTrue(writes.isEmpty());
    }

    @Test
    void administratorCannotSubmitAsAnotherTeamOwner() {
        var command = new Command(uuid, "SUBMIT", 2, 3, 0, List.of(22L), null);
        assertThrows(SecurityException.class, () -> writer.execute(21, 2, command));
        assertTrue(writes.isEmpty());
        verify(manager).rollback(any());
    }
}
