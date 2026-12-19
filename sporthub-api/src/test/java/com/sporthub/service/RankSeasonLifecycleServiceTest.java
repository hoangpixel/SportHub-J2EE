package com.sporthub.service;

import com.sporthub.exception.ConflictException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class RankSeasonLifecycleServiceTest {
    @Test
    void closesSeasonAfterMatchesFinishAndCarriesRatingOnlyOnce() {
        var database =
                new EmbeddedDatabaseBuilder()
                        .setType(EmbeddedDatabaseType.H2)
                        .generateUniqueName(true)
                        .build();
        try {
            var jdbc = new JdbcTemplate(database);
            jdbc.execute("CREATE TABLE sports(id BIGINT PRIMARY KEY,name VARCHAR(150),status VARCHAR(8) NOT NULL DEFAULT 'ACTIVE')");
            jdbc.execute(
                    "CREATE TABLE users(id BIGINT PRIMARY KEY,username VARCHAR(50),status VARCHAR(20))");
            jdbc.execute(
                    "CREATE TABLE user_profiles(user_id BIGINT PRIMARY KEY,full_name VARCHAR(150))");
            jdbc.execute(
                    "CREATE TABLE tournaments(id BIGINT PRIMARY KEY,sport_id BIGINT,is_ranked BOOLEAN)");
            jdbc.execute(
                    """
                CREATE TABLE matches(id BIGINT PRIMARY KEY,tournament_id BIGINT,status VARCHAR(30),result_kind VARCHAR(30),
                rating_policy VARCHAR(50),rating_processed_at TIMESTAMP,result_recorded_at TIMESTAMP,start_roster_locked BOOLEAN,
                tournament_team1_id BIGINT,tournament_team2_id BIGINT,winner_tournament_team_id BIGINT)
                """);
            jdbc.execute(
                    """
                CREATE TABLE match_participants(match_id BIGINT,user_id BIGINT,tournament_team_id BIGINT,result VARCHAR(30),
                rating_before INT,rating_change INT,rating_after INT,rank_tier_before VARCHAR(30),rank_tier_after VARCHAR(30))
                """);
            jdbc.execute(
                    "CREATE TABLE match_start_roster(match_id BIGINT,user_id BIGINT,tournament_team_id BIGINT)");
            jdbc.execute("CREATE TABLE tournament_team_members(user_id BIGINT)");
            jdbc.execute(
                    """
                CREATE TABLE user_sport_ranks(id BIGINT PRIMARY KEY,user_id BIGINT,sport_id BIGINT,rating_points INT,
                rank_tier VARCHAR(30),ranked_matches INT,wins INT,losses INT,draws INT,updated_at TIMESTAMP)
                """);
            new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
                            new org.springframework.core.io.ClassPathResource(
                                    "db/legacy-rank-season/rank_seasons.sql"),
                            new org.springframework.core.io.ClassPathResource(
                                    "db/legacy-rank-season/rank_season_legacy_baselines.sql"),
                            new org.springframework.core.io.ClassPathResource(
                                    "db/legacy-rank-season/rank_season_voids.sql"),
                            new org.springframework.core.io.ClassPathResource(
                                    "db/legacy-rank-season/rank_result_provenance.sql"))
                    .execute(database);
            jdbc.update("INSERT INTO sports(id,name) VALUES (1,'Tennis')");
            jdbc.update("INSERT INTO users VALUES (1,'player','ACTIVE'),(2,'other','ACTIVE')");
            jdbc.update("INSERT INTO tournaments VALUES (1,1,true)");
            var seasons = new RankSeasonLifecycleService(jdbc, new EloService());
            var reader = new SeasonRankingReader(seasons, jdbc);
            var now = Instant.now();
            var season =
                    seasons.create(1, 1, "Season 1", now.minusSeconds(60), now.plusSeconds(60));
            assertEquals(season.id(), seasons.dueTransitions(10).getFirst().id());
            jdbc.update("INSERT INTO user_sport_ranks VALUES (1,1,1,200,'SILVER',1,1,0,0,null)");
            assertThrows(ConflictException.class, () -> seasons.activate(season.id()));
            assertEquals("ACTIVE", seasons.activate(season.id(), true).status());
            assertEquals(0, reader.current(1, 1, 20).items().getFirst().rankedMatches());
            assertEquals(200, reader.current(1, 1, 20).items().getFirst().ratingPoints());
            assertEquals(season.id(), seasons.admission(1));
            jdbc.update(
                    "INSERT INTO matches(id,tournament_id,status,rank_season_id) VALUES (1,1,'IN_PROGRESS',?)",
                    season.id());
            jdbc.update(
                    "UPDATE rank_seasons SET end_at=? WHERE id=?",
                    LocalDateTime.ofInstant(now.minusSeconds(1), ZoneOffset.UTC),
                    season.id());
            assertEquals("ACTIVE", seasons.dueTransitions(10).getFirst().status());
            assertEquals("CLOSING", seasons.close(season.id()).status());
            assertThrows(
                    ConflictException.class,
                    () -> seasons.voidSeason(season.id(), "player", "Mùa đã có trận"));
            assertEquals("PROVISIONAL_CLOSING", reader.current(1, 1, 20).dataStatus());
            assertEquals("player", reader.current(1, 1, 20).items().getFirst().playerName());
            assertEquals(
                    200,
                    reader.mine("player", 1L, 1, 20).items().getFirst().current().ratingPoints());
            assertTrue(reader.mine("other", null, 1, 20).items().isEmpty());
            assertThrows(ConflictException.class, () -> seasons.admission(1));
            seasons.validateResult(1, season.id());
            assertThrows(ConflictException.class, () -> seasons.finalizeSeason(season.id()));
            assertThrows(
                    ConflictException.class,
                    () -> seasons.allocateResultSequence(1, season.id(), 1));
            long sequence = seasons.allocateResultSequence(1, season.id(), 2);
            jdbc.update(
                    """
                UPDATE matches SET status='COMPLETED',result_kind='NORMAL_WIN_LOSS',rating_policy='TEAM_ELO_V1',
                rating_processed_at=CURRENT_TIMESTAMP,result_recorded_at=CURRENT_TIMESTAMP,start_roster_locked=true,
                tournament_team1_id=11,tournament_team2_id=12,winner_tournament_team_id=11,
                rank_season_version=2,result_sequence=? WHERE id=1
                """,
                    sequence);
            jdbc.update("INSERT INTO match_start_roster VALUES(1,1,11),(1,2,12)");
            jdbc.update(
                    "INSERT INTO match_participants VALUES(1,1,11,'WIN',200,8,208,'SILVER','SILVER'),(1,2,12,'LOSS',0,0,0,'IRON','IRON')");
            jdbc.update("INSERT INTO user_sport_ranks VALUES (2,2,1,0,'IRON',1,0,1,0,null)");
            jdbc.update(
                    "UPDATE user_sport_ranks SET rating_points=210,ranked_matches=2,wins=2 WHERE id=1");
            assertFalse(seasons.readiness(season.id()).ready());
            assertThrows(ConflictException.class, () -> seasons.finalizeSeason(season.id()));
            jdbc.update("UPDATE user_sport_ranks SET rating_points=208 WHERE id=1");
            assertTrue(seasons.readiness(season.id()).ready());
            assertEquals("CLOSED", seasons.finalizeSeason(season.id()).status());
            assertEquals("CLOSED", seasons.finalizeSeason(season.id()).status());
            assertEquals(
                    208,
                    jdbc.queryForObject(
                            "SELECT rating_points FROM user_season_rank_results WHERE user_id=1",
                            Integer.class));
            assertEquals(
                    104,
                    jdbc.queryForObject(
                            "SELECT rating_points FROM user_sport_ranks WHERE user_id=1",
                            Integer.class));
            assertEquals(
                    104,
                    reader.leaderboard(season.id(), 1, 20)
                            .items()
                            .getFirst()
                            .nextSeasonInitialRating());
            assertEquals(
                    208, reader.leaderboard(season.id(), 1, 20).items().getFirst().ratingPoints());
            assertEquals(
                    1, reader.leaderboard(season.id(), 1, 20).items().getFirst().rankedMatches());
            assertEquals(
                    208,
                    reader.mine("player", null, 1, 20)
                            .items()
                            .getFirst()
                            .finalRank()
                            .ratingPoints());
            var skipped =
                    seasons.create(
                            1, 2, "Skipped season", now.plusSeconds(120), now.plusSeconds(180));
            jdbc.update(
                    "UPDATE rank_seasons SET start_at=?,end_at=? WHERE id=?",
                    LocalDateTime.ofInstant(now.minusSeconds(30), ZoneOffset.UTC),
                    LocalDateTime.ofInstant(now.minusSeconds(10), ZoneOffset.UTC),
                    skipped.id());
            assertTrue(seasons.dueTransitions(10).isEmpty());
            assertEquals(
                    "Voided", seasons.voidSeason(skipped.id(), "player", "Không diễn ra").code());
            assertEquals(
                    "AlreadyVoided",
                    seasons.voidSeason(skipped.id(), "player", "Không diễn ra").code());
            assertEquals(
                    "VOIDED_NO_ACHIEVEMENT", reader.leaderboard(skipped.id(), 1, 20).dataStatus());
        } finally {
            database.shutdown();
        }
    }
}
