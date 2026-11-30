package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.dto.request.*;
import com.sporthub.entity.*;
import com.sporthub.enums.*;
import com.sporthub.exception.*;
import com.sporthub.repository.*;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;

@DataJpaTest(properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.show-sql=false", "logging.level.root=WARN", "logging.level.org.hibernate.SQL=OFF"}, showSql = false)
@Import({MatchLifecycleService.class, RankService.class, EloService.class, MatchHistoryService.class, UserService.class,
    AccessControlService.class, TournamentBracketGenerationService.class, TournamentQueryService.class,
    TournamentStandingsService.class, TournamentKnockoutService.class, CompetitiveScoreCodec.class,
    TournamentRegistrationService.class, com.sporthub.controller.TeamController.class,
    com.fasterxml.jackson.databind.ObjectMapper.class, ContractScope.class})
@EnableMethodSecurity
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class MatchRankIntegrationTest {
    @Autowired MatchLifecycleService service;
    @Autowired TournamentBracketGenerationService brackets;
    @Autowired TournamentQueryService tournamentQueries;
    @Autowired TournamentStandingsService standings;
    @Autowired TournamentRegistrationService registrations;
    @Autowired com.sporthub.controller.TeamController teamController;
    @Autowired RankService ranks;
    @Autowired EloService elo;
    @Autowired MatchHistoryService history;
    @Autowired MatchRepository matches;
    @Autowired MatchParticipantRepository participants;
    @Autowired UserSportRankRepository rankRows;
    @Autowired UserRepository users;
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager manager;
    @MockBean TournamentRosterGateway rosters;
    @MockBean RankSeasonLifecycleService seasons;
    @org.springframework.boot.test.mock.mockito.SpyBean ContractScope contracts;
    @MockBean AzureBlobStorageService storage;
    @MockBean org.springframework.security.crypto.password.PasswordEncoder encoder;
    @Autowired UserService userService;
    @Autowired AccessControlService accessControl;
    @Autowired javax.sql.DataSource dataSource;
    User a, b, substitute, recorder;
    Sport sport, secondSport;
    Tournament tournament;
    TournamentTeam teamA, teamB;
    Match match, next;
    Long courtId, roundId;

    void auth(String... permissions) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("admin", "",
            java.util.stream.Stream.concat(Arrays.stream(permissions), java.util.stream.Stream.of("ROLE_ADMIN"))
                .map(SimpleGrantedAuthority::new).toList()));
    }

    @Test
    void staffCannotMoveMatchToCourtOutsideScope() {
        var actor = new UsernamePasswordAuthenticationToken("staff", "", List.of(
            new SimpleGrantedAuthority("ROLE_STAFF"), new SimpleGrantedAuthority("MANAGE_MATCHES")));
        SecurityContextHolder.getContext().setAuthentication(actor);
        org.mockito.Mockito.doReturn(true).when(contracts).matchAllowed(actor, match.getId());
        org.mockito.Mockito.doReturn(false).when(contracts).courtAllowed(actor, courtId);
        var start = LocalDateTime.now().plusDays(1);
        assertThrows(com.sporthub.exception.ForbiddenException.class,
            () -> service.schedule(match.getId(), new MatchScheduleRequest(courtId, start, start.plusHours(1))));
        assertNotEquals(start, tx(() -> matches.findById(match.getId()).orElseThrow().getScheduledStartAt()));
    }
    <T> T tx(java.util.function.Supplier<T> action) { return new TransactionTemplate(manager).execute(s -> action.get()); }
    <T> T save(T value) { em.persist(value); return value; }
    User user() {
        User u = new User(); u.setUsername("u" + UUID.randomUUID().toString().replace("-", "")); u.setEmail(u.getUsername() + "@test.invalid"); return save(u);
    }
    Sport sport() { Sport s = new Sport(); s.setName("sport-" + UUID.randomUUID()); s.setDefaultMatchDurationMinutes(15); return save(s); }
    TournamentTeam team(User owner) {
        Team t = new Team(); t.setName(owner.getUsername()); t.setSport(sport); t.setOwnerUser(owner); save(t);
        TournamentTeam tt = new TournamentTeam(); tt.setTeam(t); tt.setTournament(tournament); tt.setRegistrationStatus("APPROVED"); return save(tt);
    }
    TournamentRound round(int number) {
        TournamentRound r = new TournamentRound(); r.setTournament(tournament); r.setName("Round " + number); r.setRoundNumber(number); return save(r);
    }
    Match match(TournamentRound round) {
        Match m = new Match(); m.setTournament(tournament); m.setRound(round); m.setMatchNumber(1); m.setStatus("CREATED"); return save(m);
    }
    @BeforeEach void setup() {
        when(seasons.admission(anyLong())).thenReturn(null);
        auth("MANAGE_MATCHES", "MANAGE_TOURNAMENTS", "VIEW_MATCHES");
        tx(() -> {
            a = user(); b = user(); substitute = user(); recorder = user(); sport = sport(); secondSport = sport();
            tournament = new Tournament(); tournament.setName("Cup"); tournament.setSport(sport); tournament.setCreatedBy(recorder);
            tournament.setStartDate(LocalDate.now()); tournament.setEndDate(LocalDate.now()); tournament.setMinPlayersPerTeam(1); tournament.setMaxPlayersPerTeam(2); save(tournament);
            teamA = team(a); teamB = team(b);
            Venue venue = new Venue(); venue.setName("Test venue"); venue.setAddress("Test address"); venue.setOwner(recorder); save(venue);
            Court court = new Court(); court.setName("Test court"); court.setVenue(venue); court.setSport(sport); save(court); courtId = court.getId();
            var round = round(1); roundId = round.getId(); next = match(round(2)); match = match(round);
            match.setTeam1TournamentTeam(teamA); match.setTeam2TournamentTeam(teamB); match.setNextMatch(next); match.setNextMatchSlot("TEAM1");
            match.setCourt(court); match.setStatus("SCHEDULED"); match.setScheduledStartAt(LocalDateTime.now().minusHours(2)); match.setScheduledEndAt(LocalDateTime.now().minusHours(1));
            return null;
        });
        when(rosters.rosterUserIds(teamA.getId())).thenReturn(List.of(a.getId(), substitute.getId()));
        when(rosters.rosterUserIds(teamB.getId())).thenReturn(List.of(b.getId()));
    }
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }
    MatchResultRequest result() { return new MatchResultRequest(11, 7, List.of(a.getId()), List.of(b.getId())); }
    void seedRank(User u, int points) {
        tx(() -> { var r = new UserSportRank(); r.setUser(em.getReference(User.class,u.getId())); r.setSport(em.getReference(Sport.class,sport.getId())); r.setRatingPoints(points); r.setRankTier(elo.tier(points)); save(r); return null; });
    }

    @Test void generatesEachPairOnceForThreeApprovedTeamsAndRejectsRetry() {
        long tournamentId = cupWithApprovedTeams(3, null);

        assertTrue(brackets.generate(tournamentId));
        assertFalse(brackets.generate(tournamentId));
        var rounds = tournamentQueries.bracket(tournamentId);
        assertEquals(1, rounds.size());
        var group = rounds.getFirst();
        assertEquals("Group A", group.groupName());
        assertEquals(3, group.matches().size());
        var pairs = new HashSet<Set<Object>>();
        for (var game : group.matches()) {
            assertEquals("SCHEDULED", game.get("status"));
            pairs.add(Set.of(game.get("team1Id"), game.get("team2Id")));
        }
        assertEquals(3, pairs.size());
        long gameId = ((Number) group.matches().getFirst().get("id")).longValue();
        long homeId = ((Number) group.matches().getFirst().get("team1Id")).longValue();
        tx(() -> {
            Match game = em.find(Match.class, gameId);
            game.setStatus("COMPLETED");
            game.setTeam1Score(2);
            game.setTeam2Score(1);
            game.setCompetitiveScore("{\"homeCards\":{\"yellow\":1,\"indirectRed\":1,\"directRed\":1}}");
            return null;
        });
        var ranking = standings.standings(tournamentId);
        assertEquals(3, ranking.size());
        assertEquals(homeId, ranking.getFirst().teamId());
        assertEquals(3, ranking.getFirst().points());
        assertEquals(1, ranking.getFirst().goalDifference());
        assertEquals(-8, ranking.getFirst().fairPlay());
        assertEquals(0, ranking.get(1).played());
        assertEquals(1, ranking.getLast().losses());
    }

    @Test void routesSemifinalWinnerToFinalAndLoserToThirdPlace() {
        long tournamentId = cupWithApprovedTeams(4, "{\"fourTeams\":1}");
        assertTrue(brackets.generate(tournamentId));
        var rounds = tournamentQueries.bracket(tournamentId);
        assertEquals(2, rounds.size());
        var semifinal = rounds.getFirst().matches().getFirst();
        long semifinalId = ((Number) semifinal.get("id")).longValue();
        long winnerId = ((Number) semifinal.get("team1Id")).longValue();
        long loserId = ((Number) semifinal.get("team2Id")).longValue();
        var players = tx(() -> {
            Match game = em.find(Match.class, semifinalId);
            game.setStatus("IN_PROGRESS");
            return List.of(game.getTeam1TournamentTeam().getTeam().getOwnerUser().getId(),
                game.getTeam2TournamentTeam().getTeam().getOwnerUser().getId());
        });
        when(rosters.rosterUserIds(winnerId)).thenReturn(List.of(players.getFirst()));
        when(rosters.rosterUserIds(loserId)).thenReturn(List.of(players.getLast()));
        service.complete(semifinalId, new MatchResultRequest(1, 1, List.of(players.getFirst()),
            List.of(players.getLast()), 5, 4, null, null), recorder.getUsername());
        assertEquals(1, ranks.getRank(players.getFirst(), sport.getId()).draws());
        var updatedBracket = tournamentQueries.bracket(tournamentId);
        var competitive = (com.sporthub.dto.response.CompetitiveMatchScore)
            updatedBracket.getFirst().matches().getFirst().get("competitiveScore");
        assertEquals(5, competitive.penaltiesHome());
        var finals = updatedBracket.getLast().matches();
        assertEquals(winnerId, ((Number) finals.getFirst().get("team1Id")).longValue());
        assertEquals(loserId, ((Number) finals.getLast().get("team1Id")).longValue());
        assertEquals(true, finals.getLast().get("isThirdPlace"));
    }

    @Test void resultUsesPlayersSelectedAtMatchStart() {
        new org.springframework.jdbc.core.JdbcTemplate(dataSource).execute("""
            CREATE TABLE IF NOT EXISTS match_start_roster(match_id BIGINT,user_id BIGINT,tournament_team_id BIGINT,
            PRIMARY KEY(match_id,user_id))
            """);
        tx(() -> {
            var cup = em.find(Tournament.class, tournament.getId());
            cup.setStatus("ONGOING");
            cup.setRanked(false);
            return null;
        });
        service.startWithRoster(match.getId(), List.of(a.getId(), b.getId()));
        assertEquals(List.of(a.getId(), b.getId()), service.startRoster(match.getId()).selectedUserIds().stream().sorted().toList());
        assertThrows(ConflictException.class, () -> service.complete(match.getId(),
            new MatchResultRequest(2, 0, List.of(substitute.getId()), List.of(b.getId())), recorder.getUsername()));
        assertEquals("COMPLETED", service.completeWithStartRoster(match.getId(), 2, 0, null, null,
            null, null, null, recorder.getUsername()).status());
    }

    @Test void walkoverAdvancesWinnerWithoutChangingRank() {
        tx(() -> {
            em.find(Tournament.class, tournament.getId()).setStatus("ONGOING");
            return null;
        });
        seedRank(a, 200);
        service.recordAdministrativeResult(match.getId(), "WALKOVER", teamB.getId(), "Đội xin rút",
            teamA.getId(), recorder.getUsername());
        service.recordAdministrativeResult(match.getId(), "WALKOVER", teamB.getId(), "Đội xin rút",
            teamA.getId(), recorder.getUsername());
        assertEquals(200, ranks.getRank(a.getId(), sport.getId()).ratingPoints());
        assertEquals(0, ranks.getRank(a.getId(), sport.getId()).rankedMatches());
        tx(() -> {
            var game = em.find(Match.class, match.getId());
            assertEquals("WALKOVER", game.getResultKind());
            assertNull(game.getTeam1Score());
            assertEquals(teamA.getId(), game.getNextMatch().getTeam1TournamentTeam().getId());
            return null;
        });
    }

    private long cupWithApprovedTeams(int count, String options) {
        return tx(() -> {
            Tournament cup = new Tournament();
            cup.setName("Group cup");
            cup.setSport(em.getReference(Sport.class, sport.getId()));
            cup.setCreatedBy(em.getReference(User.class, recorder.getId()));
            cup.setStartDate(LocalDate.now());
            cup.setEndDate(LocalDate.now());
            cup.setStatus("REGISTRATION_CLOSED");
            cup.setMaxTeams(count);
            cup.setFormatOptions(options);
            save(cup);
            for (int seed = 1; seed <= count; seed++) {
                User owner = user();
                Team team = new Team();
                team.setName(owner.getUsername());
                team.setSport(cup.getSport());
                team.setOwnerUser(owner);
                save(team);
                var entry = new TournamentTeam();
                entry.setTeam(team);
                entry.setTournament(cup);
                entry.setRegistrationStatus("APPROVED");
                entry.setSeedNumber(seed);
                save(entry);
            }
            return cup.getId();
        });
    }

    @Test void approvesRegistrationAndFreezesRatingForActiveMember() {
        var registration = new org.springframework.core.io.ClassPathResource("db/migration/V8__tournament_registration.sql");
        var encoding = java.nio.charset.StandardCharsets.UTF_8;
        String sql;
        try {
            sql = registration.getContentAsString(encoding);
        } catch (java.io.IOException exception) {
            throw new java.io.UncheckedIOException(exception);
        }
        // H2 supports one ADD clause per ALTER TABLE statement.
        String h2Sql = java.util.regex.Pattern.compile("ALTER TABLE tournament_teams\\s+(ADD COLUMN nominated_by[^;]+);")
            .matcher(sql).replaceFirst(match -> java.util.regex.Matcher.quoteReplacement(
                java.util.Arrays.stream(match.group(1).split(","))
                    .map(clause -> "ALTER TABLE tournament_teams " + clause.strip() + ";")
                    .collect(java.util.stream.Collectors.joining("\n"))));
        new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
            new org.springframework.core.io.ByteArrayResource(h2Sql.getBytes(encoding)),
            new org.springframework.core.io.ClassPathResource("db/migration/V9__team_invitations.sql"))
            .execute(dataSource);
        new org.springframework.jdbc.core.JdbcTemplate(dataSource)
            .execute("ALTER TABLE tournament_team_members ADD COLUMN rank_season_id BIGINT");
        seedRank(a, 220);
        var owner = new UsernamePasswordAuthenticationToken(a.getUsername(), "", List.of(
            new SimpleGrantedAuthority("CREATE_TEAM"), new SimpleGrantedAuthority("VIEW_TEAMS")));
        var invitee = new UsernamePasswordAuthenticationToken(b.getUsername(), "", List.of());
        SecurityContextHolder.getContext().setAuthentication(owner);
        long teamId = teamController.create(new com.sporthub.controller.TeamController.CreateTeam(
            sport.getId(), "Real registration team", null), owner).id();
        teamController.invite(teamId, new com.sporthub.controller.TeamController.Invite(b.getEmail()), owner);
        var invitation = teamController.invitations(invitee).getFirst();
        teamController.accept(invitation.id(), invitee);
        assertEquals(2, teamController.members(teamId, owner).size());
        teamController.invite(teamId, new com.sporthub.controller.TeamController.Invite(substitute.getEmail()), owner);
        assertEquals(substitute.getId().longValue(), teamController.pending(teamId, owner).getFirst().userId());
        teamController.revoke(teamController.pending(teamId, owner).getFirst().id(), owner);
        assertTrue(teamController.pending(teamId, owner).isEmpty());
        assertEquals(teamId, teamController.list("Real registration", sport.getId(), "ACTIVE", 1, 20, owner)
            .items().getFirst().id());
        var manager = new UsernamePasswordAuthenticationToken(recorder.getUsername(), "", List.of(
            new SimpleGrantedAuthority("MANAGE_TEAMS"), new SimpleGrantedAuthority("VIEW_TEAMS")));
        SecurityContextHolder.getContext().setAuthentication(manager);
        assertEquals("INACTIVE", teamController.status(teamId,
            new com.sporthub.controller.TeamController.Status("INACTIVE"), manager).status());
        assertTrue(teamController.list("Real registration", sport.getId(), "ACTIVE", 1, 20, manager).items().isEmpty());
        teamController.status(teamId, new com.sporthub.controller.TeamController.Status("ACTIVE"), manager);
        long cupId = tx(() -> {
            Tournament cup = new Tournament();
            LocalDate today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
            cup.setName("Registration cup");
            cup.setSport(em.getReference(Sport.class, sport.getId()));
            cup.setCreatedBy(em.getReference(User.class, recorder.getId()));
            cup.setStartDate(today);
            cup.setEndDate(today);
            cup.setRegistrationStart(today);
            cup.setRegistrationEnd(today);
            cup.setStatus("REGISTRATION_OPEN");
            cup.setMaxTeams(8);
            return save(cup).getId();
        });
        var pending = registrations.register(cupId, teamId, List.of(a.getId(), b.getId()), a.getUsername(), false);
        assertEquals("PENDING", pending.status());
        var approved = registrations.review(cupId, pending.id(), true, recorder.getUsername());
        assertEquals("APPROVED", approved.status());
        assertEquals(2, approved.frozenRoster().size());
        assertEquals(220, approved.frozenRoster().getFirst().ratingPointsSnapshot());
        assertEquals(64, approved.rosterHash().length());
        assertThrows(ConflictException.class,
            () -> registrations.amend(cupId, pending.id(), List.of(a.getId()), a.getUsername(), false));
    }
    @Test void rankedCompletionIsAtomicAndHistoryIsPrivateFilteredAndPaginated() {
        seedRank(a, 200); seedRank(b, 420);
        var started = service.start(match.getId());
        assertEquals("IN_PROGRESS", started.status()); assertEquals(courtId, started.courtId()); assertEquals(1, started.matchNumber());
        var done = service.complete(match.getId(), result(), recorder.getUsername());
        assertEquals("COMPLETED", done.status()); assertNotNull(done.ratingProcessedAt()); assertEquals(recorder.getId(), done.resultEnteredBy());
        assertEquals(225, ranks.getRank(a.getId(), sport.getId()).ratingPoints());
        assertEquals(395, ranks.getRank(b.getId(), sport.getId()).ratingPoints());
        assertEquals(1, ranks.getRank(a.getId(), sport.getId()).wins());
        assertEquals(1, ranks.getRank(b.getId(), sport.getId()).losses());
        assertEquals(0, ranks.getRank(substitute.getId(), sport.getId()).rankedMatches());
        assertEquals(teamA.getId(), tx(() -> matches.findById(next.getId()).orElseThrow().getTeam1TournamentTeam().getId()));
        var mine = history.getMyMatchHistory(a.getUsername(), 0, 1, sport.getId(), MatchResult.WIN);
        assertEquals(1, mine.getTotalElements()); assertEquals(200, mine.getContent().getFirst().getRatingBefore());
        assertEquals(25, mine.getContent().getFirst().getRatingChange()); assertEquals("11 - 7", mine.getContent().getFirst().getScore());
        assertEquals("7 - 11", history.getMyMatchHistory(b.getUsername(), 0, 10).getContent().getFirst().getScore());
        assertEquals(0, history.getMyMatchHistory(substitute.getUsername(), 0, 10).getTotalElements());
        assertEquals(0, history.getMyMatchHistory(a.getUsername(), 0, 10, secondSport.getId(), null).getTotalElements());
        assertEquals(0, history.getMyMatchHistory(a.getUsername(), 0, 10, null, MatchResult.LOSS).getTotalElements());
        assertEquals(0, history.getMyMatchHistory(a.getUsername(), 1, 1).getNumberOfElements());
        assertThrows(ConflictException.class, () -> service.complete(match.getId(), result(), recorder.getUsername()));
        assertEquals(225, ranks.getRank(a.getId(), sport.getId()).ratingPoints());
    }
    @Test void invalidScoresAndUnstartedResultAreRejected() {
        assertThrows(ConflictException.class, () -> service.complete(match.getId(), result(), recorder.getUsername()));
        service.start(match.getId());
        assertThrows(IllegalArgumentException.class, () -> service.complete(match.getId(), new MatchResultRequest(1, 1, List.of(a.getId()), List.of(b.getId())), recorder.getUsername()));
        assertThrows(IllegalArgumentException.class, () -> service.complete(match.getId(), new MatchResultRequest(-1, 0, List.of(a.getId()), List.of(b.getId())), recorder.getUsername()));
        assertThrows(ConflictException.class, () -> service.start(match.getId()));
    }
    @Test void outsidersAndDuplicatePlayersAreRejected() {
        service.start(match.getId());
        assertThrows(IllegalArgumentException.class, () -> service.complete(match.getId(), new MatchResultRequest(11, 7, List.of(recorder.getId()), List.of(b.getId())), recorder.getUsername()));
        assertThrows(IllegalArgumentException.class, () -> service.complete(match.getId(), new MatchResultRequest(11, 7, List.of(a.getId(), a.getId()), List.of(b.getId())), recorder.getUsername()));
        assertNull(matches.findById(match.getId()).orElseThrow().getResultEnteredAt());
    }
    @Test void lateFailureRollsBackWinnerProgressionAndAllRatings() {
        seedRank(a, 200); seedRank(b, 420);
        service.start(match.getId());
        // Force a conflict after advancing the winner and updating the first player's rank.
        tx(() -> { MatchParticipant p = new MatchParticipant(); p.setMatchId(match.getId()); p.setTournamentTeamId(teamB.getId()); p.setUser(em.getReference(User.class,b.getId())); p.setResult(MatchResult.LOSS); save(p); return null; });
        assertThrows(IllegalStateException.class, () -> service.complete(match.getId(), result(), recorder.getUsername()));
        assertEquals("IN_PROGRESS", matches.findById(match.getId()).orElseThrow().getStatus());
        assertNull(tx(() -> matches.findById(next.getId()).orElseThrow().getTeam1TournamentTeam()));
        assertEquals(0, ranks.getRank(a.getId(), sport.getId()).rankedMatches());
        assertEquals(0, ranks.getRank(b.getId(), sport.getId()).rankedMatches());
        assertEquals(200, ranks.getRank(a.getId(), sport.getId()).ratingPoints());
        assertEquals(420, ranks.getRank(b.getId(), sport.getId()).ratingPoints());
        assertNull(matches.findById(match.getId()).orElseThrow().getRatingProcessedAt());
    }
    @Test void unrankedTournamentAdvancesWithoutRankOrHistory() {
        tx(() -> { em.find(Tournament.class,tournament.getId()).setRanked(false); return null; });
        service.start(match.getId());
        var done = service.complete(match.getId(), result(), recorder.getUsername());
        assertNull(done.ratingProcessedAt()); assertEquals("COMPLETED", done.status());
        assertEquals(0, ranks.getRank(a.getId(), sport.getId()).rankedMatches());
        assertEquals(0, history.getMyMatchHistory(a.getUsername(), 0, 10).getTotalElements());
        assertThrows(ConflictException.class, () -> service.complete(match.getId(), result(), recorder.getUsername()));
    }
    @Test void occupiedBracketSlotRejectsWholeResult() {
        tx(() -> { em.find(Match.class,next.getId()).setTeam1TournamentTeam(em.getReference(TournamentTeam.class,teamB.getId())); return null; });
        service.start(match.getId());
        assertThrows(ConflictException.class, () -> service.complete(match.getId(), result(), recorder.getUsername()));
        assertEquals("IN_PROGRESS", matches.findById(match.getId()).orElseThrow().getStatus());
        assertEquals(0, ranks.getRank(a.getId(), sport.getId()).wins());
    }
    @Test void permissionsProtectServiceEvenWithoutController() {
        auth("VIEW_MATCHES");
        assertThrows(org.springframework.security.access.AccessDeniedException.class, () -> service.start(match.getId()));
        assertThrows(org.springframework.security.access.AccessDeniedException.class, () -> service.complete(match.getId(), result(), recorder.getUsername()));
        assertThrows(org.springframework.security.access.AccessDeniedException.class, () -> service.create(new MatchCreationRequest(tournament.getId(), roundId, 2, null, null, null, null)));
    }
    @Test void leaderboardIsScopedStableAndBounded() {
        seedRank(a, 100); seedRank(b, 200);
        var board = ranks.leaderboard(sport.getId(), -1, 1);
        assertEquals(b.getId(), board.getContent().getFirst().userId()); assertEquals(2, board.getTotalElements());
        assertEquals(a.getId(), ranks.leaderboard(sport.getId(), 1, 1).getContent().getFirst().userId());
        assertEquals(0, ranks.leaderboard(secondSport.getId(), 0, 20).getTotalElements());
        assertEquals(100, ranks.leaderboard(sport.getId(), 0, 1000).getSize());
        assertEquals(0, ranks.getMyRank(a.getUsername(), secondSport.getId()).ratingPoints());
    }
    @Test void parallelConfirmationProcessesOnce() throws Exception {
        service.start(match.getId()); var pool = Executors.newFixedThreadPool(2); var gate = new CountDownLatch(1);
        Callable<Boolean> call = () -> { auth("MANAGE_MATCHES"); gate.await(); try { service.complete(match.getId(), result(), recorder.getUsername()); return true; } catch (ConflictException ex) { return false; } finally { SecurityContextHolder.clearContext(); } };
        try { var f = pool.submit(call); var g = pool.submit(call); gate.countDown(); assertNotEquals(f.get(10, TimeUnit.SECONDS), g.get(10, TimeUnit.SECONDS)); }
        finally { pool.shutdownNow(); }
        assertEquals(1, ranks.getRank(a.getId(), sport.getId()).wins());
        assertEquals(1, history.getMyMatchHistory(a.getUsername(), 0, 10).getTotalElements());
    }
    @Test void creationAndMissingSchedulingDependencyPreserveMatch() {
        var created = service.create(new MatchCreationRequest(tournament.getId(), roundId, 2, teamA.getId(), teamB.getId(), next.getId(), "TEAM2"));
        assertEquals("CREATED", created.status());
        assertEquals(2, created.matchNumber()); assertNull(created.courtId());
        assertThrows(ConflictException.class, () -> service.schedule(created.id(), new MatchScheduleRequest(courtId, LocalDateTime.now(), LocalDateTime.now().plusMinutes(15))));
        assertEquals("CREATED", matches.findById(created.id()).orElseThrow().getStatus());
    }
    @Test void floorUsesActualDeltaAndDoesNotCreateNegativeRating() {
        service.start(match.getId()); service.complete(match.getId(), result(), recorder.getUsername());
        var loss = history.getMyMatchHistory(b.getUsername(), 0, 10).getContent().getFirst();
        assertEquals(0, loss.getRatingAfter()); assertEquals(0, loss.getRatingChange());
    }
    @Test void adminSearchFiltersStatusRoleSortAndPagination() {
        tx(() -> {
            Role role = new Role(); role.setName("role-" + UUID.randomUUID().toString().substring(0, 20)); save(role);
            UserRole ur = new UserRole(); ur.setId(new UserRoleId(a.getId(), role.getId())); ur.setRole(role); ur.setUser(em.getReference(User.class,a.getId())); save(ur);
            assertEquals(a.getId(), userService.getUsers(a.getUsername(), 0, 1, UserStatus.ACTIVE, role.getName(), "username", "asc").getContent().getFirst().getId());
            assertEquals(0, userService.getUsers(a.getUsername(), 0, 1, UserStatus.INACTIVE, null, "id", "desc").getTotalElements());
            return null;
        });
        assertEquals(100, userService.getUsers(null, -1, 1000, null, null, "email", "asc").getSize());
        assertThrows(IllegalArgumentException.class, () -> userService.getUsers(null, 0, 10, null, null, "passwordHash", "asc"));
    }
    @Test void twoFeedersAdvanceIntoDifferentSlotsWithoutLostUpdates() throws Exception {
        Long secondId = tx(() -> {
            Match other = new Match(); other.setTournament(em.getReference(Tournament.class,tournament.getId())); other.setRound(em.getReference(TournamentRound.class,roundId)); other.setMatchNumber(2);
            other.setTeam1TournamentTeam(em.getReference(TournamentTeam.class,teamA.getId())); other.setTeam2TournamentTeam(em.getReference(TournamentTeam.class,teamB.getId()));
            other.setStatus("IN_PROGRESS"); other.setNextMatch(em.getReference(Match.class,next.getId())); other.setNextMatchSlot("TEAM2"); save(other); return other.getId();
        });
        service.start(match.getId());
        var pool = Executors.newFixedThreadPool(2); var gate = new CountDownLatch(1);
        try {
            var first = pool.submit(() -> { auth("MANAGE_MATCHES"); gate.await(); try { return service.complete(match.getId(), result(), recorder.getUsername()); } finally { SecurityContextHolder.clearContext(); } });
            var second = pool.submit(() -> { auth("MANAGE_MATCHES"); gate.await(); try { return service.complete(secondId, new MatchResultRequest(7,11,List.of(a.getId()),List.of(b.getId())),recorder.getUsername()); } finally { SecurityContextHolder.clearContext(); } });
            gate.countDown(); assertEquals("COMPLETED", first.get(10, TimeUnit.SECONDS).status()); assertEquals("COMPLETED", second.get(10, TimeUnit.SECONDS).status());
        } finally { pool.shutdownNow(); }
        tx(() -> { Match target = em.find(Match.class,next.getId()); assertEquals(teamA.getId(), target.getTeam1TournamentTeam().getId()); assertEquals(teamB.getId(), target.getTeam2TournamentTeam().getId()); return null; });
        assertEquals(2, ranks.getRank(a.getId(), sport.getId()).rankedMatches());
    }
    @Test void adminLifecycleReturnsFreshRolesAndPersistsChanges() {
        String first = "r" + UUID.randomUUID().toString().substring(0,20), second = "r" + UUID.randomUUID().toString().substring(0,20);
        tx(() -> { for (String name : List.of(first,second)) { Role role = new Role(); role.setName(name); save(role); } return null; });
        when(encoder.encode("Password123!")).thenReturn("hashed-password");
        var create = new CreateAdminUserRequest(); create.setUsername("new"+UUID.randomUUID().toString().replace("-", "")); create.setEmail(create.getUsername()+"@test.invalid");
        create.setPassword("Password123!"); create.setFullName("New User"); create.setRoles(Set.of(first));
        var created = userService.createUser(create); assertEquals(List.of(first), created.getRoles());
        var roles = new UpdateUserRolesRequest(); roles.setRoles(Set.of(first,second));
        assertEquals(2, userService.updateRoles(created.getId(), roles).getRoles().size());
        roles.setRoles(Set.of(second)); assertEquals(List.of(second), userService.updateRoles(created.getId(),roles).getRoles());
        assertEquals(List.of(second), userService.getUserById(created.getId()).getRoles());
        var update = new UpdateAdminUserRequest(); update.setFullName("Updated Name");
        assertEquals("Updated Name", userService.updateUser(created.getId(), update).getFullName());
        userService.deactivateUser(created.getId()); assertEquals(UserStatus.INACTIVE, userService.getUserById(created.getId()).getStatus());
    }
    @Test void replacingPermissionsPreservesExistingCompositeKeys() {
        Long roleId = tx(() -> {
            for (String code : List.of("VIEW_USERS", "VIEW_MATCHES")) { Permission p = new Permission(); p.setCode(code); save(p); }
            Role r = new Role(); r.setName("r"+UUID.randomUUID().toString().substring(0,20)); save(r); return r.getId();
        });
        var request = new UpdateRolePermissionsRequest(); request.setPermissionCodes(List.of("VIEW_USERS","VIEW_MATCHES"));
        assertEquals(2, accessControl.updateRolePermissions(roleId, request).getPermissions().size());
        assertEquals(2, accessControl.updateRolePermissions(roleId, request).getPermissions().size());
        request.setPermissionCodes(List.of("VIEW_MATCHES"));
        assertEquals(List.of("VIEW_MATCHES"), accessControl.updateRolePermissions(roleId, request).getPermissions());
    }

    @Test void rankLockRefreshesAnEntityReadBeforeAnotherTransactionCommitted() throws Exception {
        seedRank(a, 200);
        var pool = Executors.newSingleThreadExecutor();
        try {
            tx(() -> {
                var stale = rankRows.findByUser_IdAndSport_Id(a.getId(), sport.getId()).orElseThrow();
                assertEquals(200, stale.getRatingPoints());
                try {
                    pool.submit(() -> tx(() -> {
                        var updated = ranks.lockOrCreate(a.getId(), sport.getId());
                        updated.setRatingPoints(225);
                        updated.setRankedMatches(1);
                        updated.setWins(1);
                        return null;
                    })).get(10, TimeUnit.SECONDS);
                } catch (Exception ex) { throw new RuntimeException(ex); }
                var locked = ranks.lockOrCreate(a.getId(), sport.getId());
                assertEquals(225, locked.getRatingPoints());
                assertEquals(1, locked.getRankedMatches());
                return null;
            });
        } finally { pool.shutdownNow(); }
    }

    @Test void separateFinalMatchesWithSharedPlayersUseLatestRatingAndHistory() throws Exception {
        seedRank(a, 200); seedRank(b, 420);
        Long secondId = tx(() -> {
            var first = em.find(Match.class, match.getId()); first.setNextMatch(null); first.setNextMatchSlot(null);
            Match other = new Match(); other.setTournament(first.getTournament()); other.setRound(first.getRound()); other.setMatchNumber(2);
            other.setTeam1TournamentTeam(first.getTeam1TournamentTeam()); other.setTeam2TournamentTeam(first.getTeam2TournamentTeam());
            other.setStatus("IN_PROGRESS"); save(other); return other.getId();
        });
        service.start(match.getId());
        var pool = Executors.newFixedThreadPool(2); var gate = new CountDownLatch(1);
        try {
            var calls = new ArrayList<Future<String>>();
            for (Long id : List.of(match.getId(), secondId)) calls.add(pool.submit(() -> {
                auth("MANAGE_MATCHES"); gate.await();
                try { return service.complete(id, result(), recorder.getUsername()).status(); }
                finally { SecurityContextHolder.clearContext(); }
            }));
            gate.countDown();
            for (var call : calls) assertEquals("COMPLETED", call.get(10, TimeUnit.SECONDS));
        } finally { pool.shutdownNow(); }
        assertEquals(248, ranks.getRank(a.getId(), sport.getId()).ratingPoints());
        assertEquals(372, ranks.getRank(b.getId(), sport.getId()).ratingPoints());
        assertEquals(2, ranks.getRank(a.getId(), sport.getId()).wins());
        var entries = history.getMyMatchHistory(a.getUsername(), 0, 10).getContent();
        assertEquals(List.of(200, 225), entries.stream().map(e -> e.getRatingBefore()).sorted().toList());
        assertEquals(List.of(225, 248), entries.stream().map(e -> e.getRatingAfter()).sorted().toList());
    }

    @Test void concurrentFirstRankCreationUsesOneRow() throws Exception {
        var pool = Executors.newFixedThreadPool(2); var gate = new CountDownLatch(1);
        Callable<Integer> call = () -> { gate.await(); return ranks.getOrCreateRank(a.getId(), sport.getId()).ratingPoints(); };
        try {
            var first = pool.submit(call); var second = pool.submit(call); gate.countDown();
            assertEquals(0, first.get(10, TimeUnit.SECONDS)); assertEquals(0, second.get(10, TimeUnit.SECONDS));
        } finally { pool.shutdownNow(); }
        assertEquals(1, ranks.leaderboard(sport.getId(), 0, 20).getTotalElements());
    }

    @Test void rankCreatedAfterAnEarlierEmptySnapshotIsFoundByLockingRead() throws Exception {
        var pool = Executors.newSingleThreadExecutor();
        try {
            tx(() -> {
                assertTrue(rankRows.findByUser_IdAndSport_Id(a.getId(), sport.getId()).isEmpty());
                try { pool.submit(() -> ranks.getOrCreateRank(a.getId(), sport.getId())).get(10, TimeUnit.SECONDS); }
                catch (Exception ex) { throw new RuntimeException(ex); }
                assertNotNull(ranks.lockOrCreate(a.getId(), sport.getId()).getId());
                return null;
            });
        } finally { pool.shutdownNow(); }
        assertEquals(1, ranks.leaderboard(sport.getId(), 0, 20).getTotalElements());
    }

    @Test void finalResultWithoutNextMatchIsRecordedOnce() {
        tx(() -> { var m = em.find(Match.class, match.getId()); m.setNextMatch(null); m.setNextMatchSlot(null); return null; });
        service.start(match.getId());
        var done = service.complete(match.getId(), result(), recorder.getUsername());
        assertNull(done.nextMatchId()); assertEquals(teamA.getId(), done.winnerTournamentTeamId());
        assertNotNull(done.ratingProcessedAt());
        assertThrows(ConflictException.class, () -> service.complete(match.getId(), result(), recorder.getUsername()));
    }

    @Test void invalidBracketOrStartedTargetCannotPartiallyCompleteResult() {
        service.start(match.getId());
        for (String state : List.of("IN_PROGRESS", "COMPLETED", "CANCELLED")) {
            tx(() -> { em.find(Match.class, next.getId()).setStatus(state); return null; });
            assertThrows(ConflictException.class, () -> service.complete(match.getId(), result(), recorder.getUsername()));
        }
        tx(() -> { em.find(Match.class, next.getId()).setStatus("CREATED"); em.find(Match.class, match.getId()).setNextMatchSlot("INVALID"); return null; });
        assertThrows(ConflictException.class, () -> service.complete(match.getId(), result(), recorder.getUsername()));
        tx(() -> { var m = em.find(Match.class, match.getId()); m.setNextMatchSlot("TEAM1"); m.setNextMatch(m); return null; });
        assertThrows(ConflictException.class, () -> service.complete(match.getId(), result(), recorder.getUsername()));
        assertEquals("IN_PROGRESS", matches.findById(match.getId()).orElseThrow().getStatus());
        assertNull(matches.findById(match.getId()).orElseThrow().getResultEnteredAt());
        assertEquals(0, history.getMyMatchHistory(a.getUsername(), 0, 10).getTotalElements());
    }

    @Test void processingMarkersBlockResultsEvenWithInProgressStatus() {
        service.start(match.getId());
        tx(() -> { em.find(Match.class, match.getId()).setRatingProcessedAt(LocalDateTime.now()); return null; });
        assertThrows(ConflictException.class, () -> service.complete(match.getId(), result(), recorder.getUsername()));
        tx(() -> { var m = em.find(Match.class, match.getId()); m.setRatingProcessedAt(null); m.setResultEnteredAt(LocalDateTime.now()); return null; });
        assertThrows(ConflictException.class, () -> service.complete(match.getId(), result(), recorder.getUsername()));
        assertEquals(0, history.getMyMatchHistory(a.getUsername(), 0, 10).getTotalElements());
    }

    @Test void crossTeamPlayerAndUnchangedActualPlayerLimitsAreEnforced() {
        service.start(match.getId());
        when(rosters.rosterUserIds(teamB.getId())).thenReturn(List.of(a.getId(), b.getId()));
        assertThrows(IllegalArgumentException.class, () -> service.complete(match.getId(), new MatchResultRequest(11, 7, List.of(a.getId()), List.of(a.getId())), recorder.getUsername()));
        tx(() -> { em.find(Tournament.class, tournament.getId()).setMinPlayersPerTeam(2); return null; });
        assertThrows(IllegalArgumentException.class, () -> service.complete(match.getId(), result(), recorder.getUsername()));
        tx(() -> { em.find(Tournament.class, tournament.getId()).setMinPlayersPerTeam(1); return null; });
        when(rosters.rosterUserIds(teamA.getId())).thenReturn(List.of(a.getId(), substitute.getId(), recorder.getId()));
        assertThrows(IllegalArgumentException.class, () -> service.complete(match.getId(),
            new MatchResultRequest(11,7,List.of(a.getId(),substitute.getId(),recorder.getId()),List.of(b.getId())), recorder.getUsername()));
        assertEquals(0, ranks.getRank(a.getId(), sport.getId()).rankedMatches());
    }

    @Test void configuredDatabaseAndIsolationAreActuallyUsed() throws Exception {
        try (var connection = dataSource.getConnection()) {
            String product = connection.getMetaData().getDatabaseProductName();
            assertEquals(System.getProperty("audit.expectedDatabase", "H2"), product);
            if ("MySQL".equals(product)) assertEquals(java.sql.Connection.TRANSACTION_REPEATABLE_READ, connection.getTransactionIsolation());
            System.out.println("AUDIT_DATABASE=" + product + " ISOLATION=" + connection.getTransactionIsolation());
        }
    }

    @Test void twoFeedersRacingForOneSlotCannotCommitTwoResults() throws Exception {
        Long secondId = tx(() -> {
            var first = em.find(Match.class, match.getId());
            Match other = new Match(); other.setTournament(first.getTournament()); other.setRound(first.getRound()); other.setMatchNumber(2);
            other.setTeam1TournamentTeam(first.getTeam1TournamentTeam()); other.setTeam2TournamentTeam(first.getTeam2TournamentTeam());
            other.setNextMatch(first.getNextMatch()); other.setNextMatchSlot("TEAM1"); other.setStatus("IN_PROGRESS"); save(other); return other.getId();
        });
        service.start(match.getId());
        var pool = Executors.newFixedThreadPool(2); var gate = new CountDownLatch(1);
        try {
            var calls = new ArrayList<Future<Boolean>>();
            for (Long id : List.of(match.getId(), secondId)) calls.add(pool.submit(() -> {
                auth("MANAGE_MATCHES"); gate.await();
                try { service.complete(id, result(), recorder.getUsername()); return true; }
                catch (ConflictException ex) { return false; }
                finally { SecurityContextHolder.clearContext(); }
            }));
            gate.countDown(); assertNotEquals(calls.get(0).get(10, TimeUnit.SECONDS), calls.get(1).get(10, TimeUnit.SECONDS));
        } finally { pool.shutdownNow(); }
        assertEquals(1, ranks.getRank(a.getId(), sport.getId()).wins());
        assertEquals(1, history.getMyMatchHistory(a.getUsername(), 0, 10).getTotalElements());
        assertEquals(teamA.getId(), tx(() -> em.find(Match.class, next.getId()).getTeam1TournamentTeam().getId()));
        for (Long id : List.of(match.getId(), secondId)) {
            var m = matches.findById(id).orElseThrow();
            if ("IN_PROGRESS".equals(m.getStatus())) { assertNull(m.getResultEnteredAt()); assertNull(m.getRatingProcessedAt()); }
        }
    }
}
