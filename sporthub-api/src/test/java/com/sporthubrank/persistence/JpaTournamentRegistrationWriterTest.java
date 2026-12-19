package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.domain.team.TeamMembershipPolicy;
import com.sporthub.domain.team.TeamMembershipPolicy.Account;
import com.sporthub.domain.team.TeamMembershipPolicy.Operation;
import com.sporthub.dto.request.RankedRegistrationCommandRequest;
import com.sporthub.entity.*;
import com.sporthub.enums.*;
import com.sporthub.exception.ConflictException;
import com.sporthub.repository.*;
import com.sporthub.security.CustomUserDetails;
import com.sporthub.service.JdbcTournamentRosterGateway;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;

class JpaTournamentRegistrationWriterTest {
    static final Instant NOW = Instant.parse("2026-11-28T08:00:00.123456Z");
    static final String ID = "00000000-0000-4000-8000-000000000001";
    boolean previous;
    F f;

    @BeforeEach
    void setup() {
        previous = TransactionSynchronizationManager.isActualTransactionActive();
        f = new F();
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
        TransactionSynchronizationManager.setActualTransactionActive(previous);
    }

    static RankedRegistrationCommandRequest command() {
        return new RankedRegistrationCommandRequest(ID, 2, List.of(8L, 5L));
    }

    static void login(long id) {
        var principal =
                new CustomUserDetails(
                        id,
                        "operator",
                        "offline@test.invalid",
                        "",
                        true,
                        List.of(
                                new org.springframework.security.core.authority
                                        .SimpleGrantedAuthority("ROLE_ADMIN")));
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new UsernamePasswordAuthenticationToken(
                                principal, null, principal.getAuthorities()));
    }

    class F {
        EntityManager em = mock(EntityManager.class);
        PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
        TransactionStatus status = new SimpleTransactionStatus(true);
        SportRepository sports = mock(SportRepository.class);
        RankSeasonJpaRepository seasons = mock(RankSeasonJpaRepository.class);
        UserRepository users = mock(UserRepository.class);
        UserSportRankRepository ranks = mock(UserSportRankRepository.class);
        Sport sport = new Sport();
        Team team = new Team();
        Tournament tournament = new Tournament();
        Map<Long, User> accounts = new HashMap<>();
        Map<Long, UserSportRank> rankRows = new HashMap<>();
        List<TeamMembershipEntity> memberships = new ArrayList<>();
        List<TeamMembershipAuditEntity> consent = new ArrayList<>();
        List<RankedRegistrationEntryEntity> entries = new ArrayList<>();
        Map<Long, TournamentRosterCaptureEntity> headers = new HashMap<>();
        List<TournamentRosterMemberEntity> members = new ArrayList<>();
        List<TournamentRegistrationAuditEntity> audits = new ArrayList<>();
        List<String> checkedGrants = new ArrayList<>();
        AtomicLong ids = new AtomicLong(1000);
        boolean admin = true,
                grant = false,
                dropSnapshot = false,
                auditFailure = false,
                commitFailure = false,
                committed = false;
        JpaTournamentRegistrationWriter writer;

        F() {
            login(1);
            sport.setId(3L);
            sport.setStatus(SportStatus.ACTIVE);
            for (long id : List.of(1L, 5L, 8L)) {
                var u = new User();
                u.setId(id);
                u.setStatus(UserStatus.ACTIVE);
                accounts.put(id, u);
            }
            team.setId(2L);
            team.setSport(sport);
            team.setOwnerUser(accounts.get(1L));
            team.setStatus("ACTIVE");
            tournament.setId(4L);
            tournament.setSport(sport);
            tournament.setCreatedBy(accounts.get(1L));
            tournament.setRanked(true);
            tournament.setStatus("UPCOMING");
            tournament.setMaxTeams(4);
            tournament.setEntryFee(BigDecimal.ZERO);
            tournament.setMinPlayersPerTeam(1);
            tournament.setMaxPlayersPerTeam(4);
            tournament.setRegistrationStart(LocalDate.of(2026, 11, 28));
            tournament.setRegistrationEnd(LocalDate.of(2026, 11, 28));
            for (long id : List.of(5L, 8L)) {
                var r = new UserSportRank();
                r.setId(200 + id);
                r.setUser(accounts.get(id));
                r.setSport(sport);
                r.setRatingPoints(id == 5 ? 120 : -17);
                r.setRankTier(id == 5 ? "BRONZE" : "IRON");
                rankRows.put(id, r);
                seedConsent(id);
            }
            when(em.getEntityManagerFactory()).thenReturn(mock(EntityManagerFactory.class));
            when(tx.getTransaction(any()))
                    .thenAnswer(
                            c -> {
                                TransactionSynchronizationManager.setActualTransactionActive(true);
                                return status;
                            });
            doAnswer(
                            c -> {
                                if (commitFailure)
                                    throw new TransactionSystemException(
                                            "Injected commit uncertainty");
                                committed = true;
                                TransactionSynchronizationManager.setActualTransactionActive(false);
                                return null;
                            })
                    .when(tx)
                    .commit(any());
            doAnswer(
                            c -> {
                                TransactionSynchronizationManager.setActualTransactionActive(false);
                                return null;
                            })
                    .when(tx)
                    .rollback(any());
            when(sports.findLockedById(3L)).thenReturn(Optional.of(sport));
            when(seasons.lockLive(eq(3L), anyCollection())).thenReturn(List.of());
            when(seasons.findBySportIdOrderByIdAsc(3L)).thenReturn(List.of());
            when(users.findLockedById(anyLong()))
                    .thenAnswer(c -> Optional.ofNullable(accounts.get((Long) c.getArgument(0))));
            when(ranks.findLockedByUserAndSport(anyLong(), eq(3L)))
                    .thenAnswer(c -> Optional.ofNullable(rankRows.get((Long) c.getArgument(0))));
            when(em.find(eq(Tournament.class), any(), any(LockModeType.class)))
                    .thenReturn(tournament);
            when(em.find(eq(Team.class), any(), any(LockModeType.class))).thenReturn(team);
            when(em.find(eq(RankedRegistrationEntryEntity.class), any(), any(LockModeType.class)))
                    .thenAnswer(
                            c ->
                                    entries.stream()
                                            .filter(e -> e.getId().equals(c.getArgument(1)))
                                            .findFirst()
                                            .orElse(null));
            when(em.find(eq(TournamentRosterCaptureEntity.class), any(), any(LockModeType.class)))
                    .thenAnswer(c -> headers.get(((Number) c.getArgument(1)).longValue()));
            when(em.createQuery(anyString(), any(Class.class)))
                    .thenAnswer(c -> typed(c.getArgument(0), c.getArgument(1)));
            when(em.createNativeQuery(anyString())).thenAnswer(c -> nativeQuery(c.getArgument(0)));
            doAnswer(
                            c -> {
                                Object row = c.getArgument(0);
                                if (row instanceof TournamentRegistrationAuditEntity
                                        && auditFailure)
                                    throw new IllegalStateException(
                                            "Injected audit insertion failure");
                                if (row instanceof TournamentRosterCaptureEntity h)
                                    headers.put(h.getEntryId(), h);
                                else {
                                    ReflectionTestUtils.setField(row, "id", ids.incrementAndGet());
                                    if (row instanceof RankedRegistrationEntryEntity e)
                                        entries.add(e);
                                    else if (row instanceof TournamentRosterMemberEntity m)
                                        members.add(m);
                                    else if (row instanceof TournamentRegistrationAuditEntity a)
                                        audits.add(a);
                                    else fail("Writer must never create Rank/User/membership");
                                }
                                return null;
                            })
                    .when(em)
                    .persist(any());
            writer =
                    new JpaTournamentRegistrationWriter(
                            new JpaSportTransactionRunner(em, tx, sports, seasons, users, ranks),
                            em,
                            Clock.fixed(NOW, ZoneOffset.UTC));
        }

        void seedConsent(long user) {
            var t = new TeamMembershipPolicy.Team(2, 1, true);
            var a = new Account(1, true);
            var u = new Account(user, true);
            var invite = TeamMembershipPolicy.decide(Operation.INVITE, t, a, u, null, 0, 0);
            Instant time = NOW.minusSeconds(86400);
            var m = TeamMembershipEntity.initial(invite, 1, time);
            ReflectionTestUtils.setField(m, "id", 100 + user);
            var c =
                    new JpaTeamMembershipWriter.Command(
                            new UUID(0, user * 10).toString(),
                            Operation.INVITE,
                            2,
                            user,
                            0,
                            0,
                            null);
            var ia =
                    TeamMembershipAuditEntity.capture(
                            m,
                            invite,
                            1,
                            c.commandId(),
                            JpaTeamMembershipWriter.fingerprint(c, 1),
                            null,
                            time);
            ReflectionTestUtils.setField(ia, "id", user * 10);
            var accept = TeamMembershipPolicy.decide(Operation.ACCEPT, t, u, u, m.snapshot(), 1, 1);
            m.apply(accept, user, time.plusSeconds(1));
            var ac =
                    new JpaTeamMembershipWriter.Command(
                            new UUID(0, user * 10 + 1).toString(),
                            Operation.ACCEPT,
                            2,
                            user,
                            1,
                            1,
                            null);
            var aa =
                    TeamMembershipAuditEntity.capture(
                            m,
                            accept,
                            user,
                            ac.commandId(),
                            JpaTeamMembershipWriter.fingerprint(ac, user),
                            null,
                            time.plusSeconds(1));
            ReflectionTestUtils.setField(aa, "id", user * 10 + 1);
            memberships.add(m);
            consent.add(ia);
            consent.add(aa);
        }

        @SuppressWarnings({"rawtypes", "unchecked"})
        TypedQuery typed(String sql, Class<?> type) {
            var params = new HashMap<String, Object>();
            var q = mock(TypedQuery.class, RETURNS_SELF);
            when(q.setParameter(anyString(), any()))
                    .thenAnswer(
                            c -> {
                                params.put(c.getArgument(0), c.getArgument(1));
                                return q;
                            });
            java.util.function.Supplier<List> result =
                    () -> {
                        if (type == Long.class) {
                            if (sql.startsWith("select e.teamId"))
                                return entries.stream()
                                        .filter(
                                                e ->
                                                        e.getId().equals(params.get("entry"))
                                                                && e.getTournamentId()
                                                                        == ((Number)
                                                                                        params.get(
                                                                                                "tournament"))
                                                                                .longValue())
                                        .map(RankedRegistrationEntryEntity::getTeamId)
                                        .toList();
                            return List.of(3L);
                        }
                        if (type == RankedRegistrationEntryEntity.class)
                            return entries.stream()
                                    .filter(
                                            e ->
                                                    !params.containsKey("team")
                                                            || e.getTeamId()
                                                                    == ((Number) params.get("team"))
                                                                            .longValue())
                                    .toList();
                        if (type == TeamMembershipEntity.class)
                            return memberships.stream()
                                    .sorted(Comparator.comparing(TeamMembershipEntity::getId))
                                    .toList();
                        if (type == TeamMembershipAuditEntity.class)
                            return consent.stream()
                                    .filter(
                                            a ->
                                                    a.getTeamMemberId()
                                                                    == ((Number)
                                                                                    params.get(
                                                                                            "member"))
                                                                            .longValue()
                                                            && (a.getNewVersion()
                                                                            == ((Number)
                                                                                            params
                                                                                                    .get(
                                                                                                            "version"))
                                                                                    .longValue()
                                                                    || a.getNewVersion()
                                                                            == ((Number)
                                                                                            params
                                                                                                    .get(
                                                                                                            "previous"))
                                                                                    .longValue()))
                                    .sorted(
                                            Comparator.comparingLong(
                                                    TeamMembershipAuditEntity::getNewVersion))
                                    .toList();
                        if (type == TournamentRegistrationAuditEntity.class)
                            return audits.stream()
                                    .filter(
                                            a ->
                                                    params.containsKey("command")
                                                            ? a.getCommandId()
                                                                    .equals(params.get("command"))
                                                            : a.getEntryId()
                                                                    == ((Number)
                                                                                    params.get(
                                                                                            "entry"))
                                                                            .longValue())
                                    .sorted(
                                            Comparator.comparingLong(
                                                    TournamentRegistrationAuditEntity
                                                            ::getNewVersion))
                                    .toList();
                        throw new AssertionError("Unexpected query " + sql);
                    };
            when(q.getResultList()).thenAnswer(c -> result.get());
            when(q.getResultStream()).thenAnswer(c -> result.get().stream());
            return q;
        }

        Query nativeQuery(String sql) {
            var params = new HashMap<String, Object>();
            var q = mock(Query.class, RETURNS_SELF);
            when(q.setParameter(anyString(), any()))
                    .thenAnswer(
                            c -> {
                                params.put(c.getArgument(0), c.getArgument(1));
                                if ("grant".equals(c.getArgument(0)))
                                    checkedGrants.add(c.getArgument(1));
                                return q;
                            });
            when(q.getSingleResult())
                    .thenAnswer(
                            c -> {
                                if (sql.startsWith("SELECT COUNT(*) FROM tournament_teams"))
                                    return (long) entries.size();
                                throw new AssertionError(sql);
                            });
            when(q.getResultList())
                    .thenAnswer(
                            c -> {
                                if (sql.startsWith("SELECT r.id FROM roles"))
                                    return admin ? List.of(1L) : List.of();
                                if (sql.startsWith("SELECT p.id FROM permissions"))
                                    return grant ? List.of(9L) : List.of();
                                if (sql.startsWith("SELECT user_id FROM tournament_team_members"))
                                    return members.stream()
                                            .map(TournamentRosterMemberEntity::getUserId)
                                            .toList();
                                if (sql.startsWith("SELECT id,tournament_team_id")) {
                                    if (dropSnapshot) return List.of();
                                    return members.stream()
                                            .filter(
                                                    m ->
                                                            m.getEntryId()
                                                                    == ((Number)
                                                                                    params.get(
                                                                                            "entry"))
                                                                            .longValue())
                                            .sorted(
                                                    Comparator.comparingLong(
                                                            TournamentRosterMemberEntity
                                                                    ::getUserId))
                                            .map(
                                                    m ->
                                                            new Object[] {
                                                                m.getId(),
                                                                m.getEntryId(),
                                                                m.getTournamentId(),
                                                                m.getTeamId(),
                                                                m.getUserId(),
                                                                m.getMembershipId(),
                                                                m.getMembershipGeneration(),
                                                                m.getRating(),
                                                                m.getTier(),
                                                                DateTimeFormatter.ofPattern(
                                                                                "yyyy-MM-dd HH:mm:ss.SSSSSS")
                                                                        .format(
                                                                                LocalDateTime
                                                                                        .ofInstant(
                                                                                                m
                                                                                                        .getRegisteredAt(),
                                                                                                ZoneOffset
                                                                                                        .UTC))
                                                            })
                                            .toList();
                                }
                                throw new AssertionError(sql);
                            });
            return q;
        }

        JpaTournamentRegistrationWriter.Receipt execute() {
            return writer.execute(4, command());
        }
    }

    @Test
    void canonicalVectorAndStrictJsonRejectAmbiguousOrAuthorityFields() throws Exception {
        assertEquals(
                "5F338F900CD7C5B510141F686D22F2C33FFC8F0F046500B6BC2CDA2BC517F054",
                JpaTournamentRegistrationWriter.fingerprint(command(), 4, 1, 3));
        var mapper = new ObjectMapper();
        String valid = "{\"commandId\":\"" + ID + "\",\"teamId\":2,\"memberUserIds\":[8,5]}";
        assertEquals(command(), mapper.readValue(valid, RankedRegistrationCommandRequest.class));
        for (String bad :
                List.of(
                        valid.replace(":2,", ":2.0,"),
                        valid.replace(":2,", ":2e0,"),
                        valid.replace(":2,", ":\"2\","),
                        valid.replace("[8,5]", "[5,5]"),
                        valid.replace("[8,5]", "[9223372036854775808]"),
                        valid.replace("\"teamId\":2", "\"teamId\":2,\"actorUserId\":1"),
                        valid.replace("\"teamId\":2", "\"teamId\":2,\"teamId\":2"),
                        valid.replace(ID, ID.toUpperCase().replace("4000", "5000"))))
            assertThrows(
                    com.fasterxml.jackson.core.JsonProcessingException.class,
                    () -> mapper.readValue(bad, RankedRegistrationCommandRequest.class));
    }

    @Test
    void freshSubmissionPersistsRealIdentityFrozenRowsAndAuditThenCommits() {
        var result = f.execute();
        assertTrue(f.committed);
        assertEquals("FROZEN", result.captureState());
        assertEquals("PENDING", result.registrationStatusAtSubmission());
        assertEquals(
                List.of("5", "8"),
                result.members().stream()
                        .map(JpaTournamentRegistrationWriter.MemberReceipt::userId)
                        .toList());
        assertEquals(-17, result.members().get(1).ratingPointsSnapshot());
        assertEquals(2, f.members.size());
        assertEquals(1, f.audits.size());
        assertEquals(Long.toString(f.entries.getFirst().getId()), result.entryId());
        assertEquals(
                f.headers.get(f.entries.getFirst().getId()).getEntryId(),
                f.audits.getFirst().getEntryId());
        assertEquals("2026-11-28T08:00:00.123456Z", result.capturedAt());
        var order = inOrder(f.users, f.em, f.tx);
        order.verify(f.users).findLockedById(1L);
        order.verify(f.users).findLockedById(5L);
        order.verify(f.users).findLockedById(8L);
        order.verify(f.em).persist(any(RankedRegistrationEntryEntity.class));
        order.verify(f.em).persist(any(TournamentRosterCaptureEntity.class));
        order.verify(f.em).flush();
        order.verify(f.em, times(2)).persist(any(TournamentRosterMemberEntity.class));
        order.verify(f.em).persist(any(TournamentRegistrationAuditEntity.class));
        order.verify(f.tx).commit(f.status);
        assertThrows(UnsupportedOperationException.class, () -> result.members().clear());
    }

    @Test
    void exactRetryReturnsOriginalReceiptWithoutCurrentMemberRankOrWindowAdmission() {
        var original = f.execute();
        f.tournament.setStatus("ONGOING");
        f.team.setStatus("INACTIVE");
        f.tournament.setEntryFee(BigDecimal.TEN);
        f.tournament.setMaxTeams(0);
        f.rankRows.clear();
        f.memberships.clear();
        f.consent.clear();
        clearInvocations(f.em);
        assertEquals(original, f.execute());
        assertEquals(1, f.entries.size());
        assertEquals(1, f.audits.size());
        verify(f.em, never()).persist(any());
        verify(f.em, never())
                .createQuery(contains("TeamMembershipEntity"), eq(TeamMembershipEntity.class));
    }

    @Test
    void reusedUuidChangedIntentAndNewUuidForExistingEntryConflictWithoutRecapture() {
        f.execute();
        clearInvocations(f.em);
        assertThrows(
                ConflictException.class,
                () ->
                        f.writer.execute(
                                4, new RankedRegistrationCommandRequest(ID, 2, List.of(5L))));
        assertThrows(
                ConflictException.class,
                () ->
                        f.writer.execute(
                                4,
                                new RankedRegistrationCommandRequest(
                                        "00000000-0000-4000-8000-000000000002",
                                        2,
                                        List.of(5L, 8L))));
        verify(f.em, never()).persist(any());
        assertEquals(1, f.audits.size());
    }

    @Test
    void missingRankAndCorruptedConsentAreRejectedBeforeRegistrationWrites() {
        f.rankRows.remove(8L);
        assertThrows(ConflictException.class, () -> f.execute());
        verify(f.em, never()).persist(any());
        f = new F();
        ReflectionTestUtils.setField(f.consent.getLast(), "commandFingerprint", "0".repeat(64));
        assertThrows(ConflictException.class, () -> f.execute());
        verify(f.em, never()).persist(any());
    }

    @Test
    void closedAndFullTournamentRejectFreshCapture() {
        f.tournament.setStatus("ONGOING");
        assertEquals(
                "TOURNAMENT_NOT_ACCEPTING_REGISTRATION",
                assertThrows(ConflictException.class, () -> f.execute()).getMessage());
        f = new F();
        f.execute();
        login(8);
        f.team.setOwnerUser(f.accounts.get(8L));
        f.team.setId(9L);
        f.tournament.setMaxTeams(1);
        assertEquals(
                "TOURNAMENT_FULL",
                assertThrows(
                                ConflictException.class,
                                () ->
                                        f.writer.execute(
                                                4,
                                                new RankedRegistrationCommandRequest(
                                                        "00000000-0000-4000-8000-000000000002",
                                                        9,
                                                        List.of(5L, 8L))))
                        .getMessage());
        assertEquals(1, f.entries.size());
    }

    @Test
    void snapshotAndAuditFailuresAfterPartialWorkNeverReturnReceipt() {
        f.dropSnapshot = true;
        assertThrows(ConflictException.class, () -> f.execute());
        assertEquals(2, f.members.size());
        assertTrue(f.audits.isEmpty());
        verify(f.tx).rollback(f.status);
        verify(f.tx, never()).commit(any());
        f = new F();
        f.auditFailure = true;
        assertThrows(IllegalStateException.class, () -> f.execute());
        assertEquals("FROZEN", f.headers.values().iterator().next().getCaptureState());
        assertEquals(2, f.members.size());
        assertTrue(f.audits.isEmpty());
        verify(f.tx).rollback(f.status);
        assertFalse(f.committed);
    }

    @Test
    void failedCommitCannotReturnSuccessfulReceipt() {
        f.commitFailure = true;
        assertThrows(RankPersistenceException.class, () -> f.execute());
        assertEquals(1, f.audits.size());
        assertFalse(f.committed);
    }

    @Test
    void forgedAdminRevokedAuthorityAndNonOwnerAreDenied() {
        f.admin = false;
        assertThrows(SecurityException.class, () -> f.execute());
        verify(f.em, never()).persist(any());
        f.grant = true;
        assertNotNull(f.execute());
        f = new F();
        login(8);
        assertThrows(SecurityException.class, () -> f.execute());
        verify(f.em, never()).persist(any());
    }

    @Test
    void gatewayStillBlocksAndUnrankedNeverSucceeds() {
        f.tournament.setRanked(false);
        assertThrows(ConflictException.class, () -> f.execute());
        verify(f.em, never()).persist(any());
        var jdbc = mock(JdbcTemplate.class);
        assertThrows(
                ConflictException.class,
                () -> new JdbcTournamentRosterGateway(jdbc).rosterUserIds(2L));
        verifyNoInteractions(jdbc);
    }
}
