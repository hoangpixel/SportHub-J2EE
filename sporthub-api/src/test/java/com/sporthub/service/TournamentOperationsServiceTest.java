package com.sporthub.service;

import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.sporthub.entity.*;
import com.sporthub.exception.ConflictException;
import com.sporthubrank.persistence.RankSeasonEntity;
import com.sporthub.domain.ranking.RankCreationPolicy.Season;
import com.sporthub.domain.ranking.RankCreationPolicy.SeasonStatus;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

class TournamentOperationsServiceTest {
    JdbcTemplate jdbc;
    EntityManager em;
    TournamentManagementService management;
    TournamentOperationsService service;
    Tournament tournament;
    RankSeasonEntity season;
    LocalDate today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));

    @BeforeEach
    void setup() {
        jdbc =
                new JdbcTemplate(
                        new DriverManagerDataSource(
                                "jdbc:h2:mem:operations_"
                                        + UUID.randomUUID()
                                        + ";MODE=MySQL;DB_CLOSE_DELAY=-1",
                                "sa",
                                ""));
        jdbc.execute("CREATE TABLE users(id BIGINT PRIMARY KEY,username VARCHAR(100))");
        jdbc.update("INSERT INTO users VALUES(1,'admin01')");
        jdbc.execute(
                "CREATE TABLE matches(id BIGINT PRIMARY KEY,tournament_id BIGINT,status VARCHAR(30),team1_score INT)");
        jdbc.update("INSERT INTO matches VALUES(1,7,'CREATED',NULL),(2,7,'COMPLETED',5)");
        jdbc.execute(
                "CREATE TABLE rank_seasons(id BIGINT PRIMARY KEY,sport_id BIGINT,name VARCHAR(150),status VARCHAR(30),start_at TIMESTAMP(6),end_at TIMESTAMP(6))");
        jdbc.update(
                "INSERT INTO rank_seasons VALUES(10,6,'Mùa Pickleball thực hành','ACTIVE',?,?)",
                today.minusDays(10).atStartOfDay(),
                today.plusDays(10).atStartOfDay());
        jdbc.execute(
                "CREATE TABLE tournament_season_bindings(tournament_id BIGINT,season_id BIGINT,sport_id BIGINT)");
        jdbc.update("INSERT INTO tournament_season_bindings VALUES(7,10,6)");
        jdbc.execute(
                "CREATE TABLE tournament_operation_events(command_id CHAR(36) PRIMARY KEY,tournament_id BIGINT,revision BIGINT,operation VARCHAR(10),actor_user_id BIGINT,reason VARCHAR(500),previous_end_date DATE,resulting_end_date DATE,occurred_at TIMESTAMP(6),UNIQUE(tournament_id,revision))");
        em = mock(EntityManager.class);
        management = mock(TournamentManagementService.class);
        service = spy(new TournamentOperationsService(jdbc, management, new MockEnvironment()));
        doNothing().when(service).verifyInstalled();
        ReflectionTestUtils.setField(service, "em", em);
        Sport sport = new Sport();
        sport.setId(6L);
        tournament = new Tournament();
        tournament.setId(7L);
        tournament.setSport(sport);
        tournament.setStatus("ONGOING");
        tournament.setStartDate(today.minusDays(2));
        tournament.setEndDate(today.minusDays(1));
        when(em.find(eq(Tournament.class), eq(7L), any(LockModeType.class))).thenReturn(tournament);
        when(em.find(Sport.class, 6L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(sport);
        season = mock(RankSeasonEntity.class);
        when(season.getId()).thenReturn(10L);
        Instant start = today.minusDays(10).atStartOfDay(ZoneOffset.UTC).toInstant(),
                end = today.plusDays(10).atStartOfDay(ZoneOffset.UTC).toInstant();
        when(season.getEndAt()).thenReturn(end);
        when(season.snapshot())
                .thenReturn(new Season(10, 6, SeasonStatus.ACTIVE, 2, start, end, start));
        var query = mock(TypedQuery.class);
        when(em.createQuery(anyString(), eq(RankSeasonEntity.class))).thenReturn(query);
        when(query.setParameter(anyString(), any())).thenReturn(query);
        when(query.setLockMode(any())).thenReturn(query);
        when(query.getResultList()).thenReturn(List.of(season));
        Query user = mock(Query.class);
        when(em.createNativeQuery(anyString())).thenReturn(user);
        when(user.setParameter(anyString(), any())).thenReturn(user);
        when(user.getResultList()).thenReturn(List.of(1L));
    }

    TournamentOperationsService.Command command(LocalDate end, long revision, String id) {
        return new TournamentOperationsService.Command(
                id, revision, end, "Điều chỉnh kế hoạch thi đấu");
    }

    @Test
    void extendPreservesFixturesAndUsesExistingSeason() {
        var result =
                service.execute(
                        1,
                        7,
                        "EXTEND",
                        command(today.plusDays(2), 0, UUID.randomUUID().toString()));
        assertEquals(today.plusDays(2), result.endDate());
        assertEquals("ONGOING", result.status());
        assertEquals(1, result.history().size());
        assertEquals(1, result.pendingMatches());
        assertEquals(
                5,
                jdbc.queryForObject("SELECT team1_score FROM matches WHERE id=2", Integer.class));
        verify(management).requireOperationalWrite(1);
    }

    @Test
    void stopProjectsPendingAsCancelledWithoutRewritingMatchLedgerOrScores() {
        var result = service.execute(1, 7, "STOP", command(null, 0, UUID.randomUUID().toString()));
        assertEquals("CANCELLED", result.status());
        assertEquals(
                "CREATED",
                jdbc.queryForObject("SELECT status FROM matches WHERE id=1", String.class));
        assertEquals(
                "CANCELLED",
                TournamentOperationsService.effectiveMatchStatus(result.status(), "SCHEDULED"));
        assertEquals(
                "COMPLETED",
                TournamentOperationsService.effectiveMatchStatus(result.status(), "COMPLETED"));
        assertEquals(
                5,
                jdbc.queryForObject("SELECT team1_score FROM matches WHERE id=2", Integer.class));
        assertEquals("admin01", result.history().getFirst().actorName());
    }

    @Test
    void duplicateStopDoesNotWriteSecondEventAndChangedPayloadRejects() {
        String id = UUID.randomUUID().toString();
        var c = command(null, 0, id);
        service.execute(1, 7, "STOP", c);
        assertEquals(1, service.execute(1, 7, "STOP", c).revision());
        assertEquals(
                1,
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM tournament_operation_events", Integer.class));
        assertThrows(
                ConflictException.class,
                () ->
                        service.execute(
                                1,
                                7,
                                "STOP",
                                new TournamentOperationsService.Command(
                                        id, 0, null, "Lý do khác")));
    }

    @Test
    void liveMatchBlocksBothOperations() {
        jdbc.update("UPDATE matches SET status='IN_PROGRESS' WHERE id=1");
        for (String op : List.of("STOP", "EXTEND"))
            assertThrows(
                    ConflictException.class,
                    () ->
                            service.execute(
                                    1,
                                    7,
                                    op,
                                    command(
                                            op.equals("STOP") ? null : today,
                                            0,
                                            UUID.randomUUID().toString())));
        assertEquals("ONGOING", tournament.getStatus());
        assertEquals(
                0,
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM tournament_operation_events", Integer.class));
    }

    @Test
    void deniedActorCannotMutate() {
        doThrow(new SecurityException()).when(management).requireOperationalWrite(1);
        assertThrows(
                SecurityException.class,
                () ->
                        service.execute(
                                1, 7, "STOP", command(null, 0, UUID.randomUUID().toString())));
        assertEquals("ONGOING", tournament.getStatus());
        assertEquals(
                0,
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM tournament_operation_events", Integer.class));
    }

    @Test
    void staleOperationAndTerminalTournamentCannotChange() {
        assertThrows(
                ConflictException.class,
                () ->
                        service.execute(
                                1, 7, "STOP", command(null, 2, UUID.randomUUID().toString())));
        tournament.setStatus("COMPLETED");
        assertThrows(
                ConflictException.class,
                () ->
                        service.execute(
                                1, 7, "EXTEND", command(today, 0, UUID.randomUUID().toString())));
    }

    @Test
    void extensionRejectsExpiredOrDifferentSeasonAndOutOfWindow() {
        when(season.getEndAt()).thenReturn(Instant.now().minusSeconds(1));
        assertThrows(
                ConflictException.class,
                () ->
                        service.execute(
                                1, 7, "EXTEND", command(today, 0, UUID.randomUUID().toString())));
        when(season.getEndAt()).thenReturn(Instant.now().plusSeconds(86400));
        jdbc.update("UPDATE tournament_season_bindings SET season_id=11");
        assertThrows(
                ConflictException.class,
                () ->
                        service.execute(
                                1, 7, "EXTEND", command(today, 0, UUID.randomUUID().toString())));
        jdbc.update("UPDATE tournament_season_bindings SET season_id=10");
        assertThrows(
                ConflictException.class,
                () ->
                        service.execute(
                                1,
                                7,
                                "EXTEND",
                                command(today.plusDays(11), 0, UUID.randomUUID().toString())));
        assertEquals(today.minusDays(1), tournament.getEndDate());
    }

    @Test
    void overviewReturnsBoundSeasonAndExclusiveEndDateLimit() {
        var view = service.overview(1, 7);
        assertEquals("Mùa Pickleball thực hành", view.season().name());
        assertFalse(view.season().expired());
        assertEquals(today.plusDays(9), view.season().latestTournamentEndDate());
        jdbc.update("UPDATE rank_seasons SET end_at=?", today.atTime(12, 30));
        assertEquals(today, service.overview(1, 7).season().latestTournamentEndDate());
        jdbc.update("UPDATE rank_seasons SET end_at=?", today.minusDays(1).atStartOfDay());
        assertTrue(service.overview(1, 7).season().expired());
    }

    @Test
    void missingBindingDoesNotInventSeasonDates() {
        jdbc.update("DELETE FROM tournament_season_bindings");
        assertNull(service.overview(1, 7).season());
    }

    @Test
    void dateAndReasonValidation() {
        assertThrows(IllegalArgumentException.class, () -> command(null, 0, "bad-id"));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new TournamentOperationsService.Command(
                                UUID.randomUUID().toString(), 0, null, " "));
        assertThrows(
                ConflictException.class,
                () -> TournamentOperationsService.validateExtension(today, today, today));
        assertThrows(
                ConflictException.class,
                () ->
                        TournamentOperationsService.validateExtension(
                                today.minusDays(3), today.minusDays(1), today));
    }
}
