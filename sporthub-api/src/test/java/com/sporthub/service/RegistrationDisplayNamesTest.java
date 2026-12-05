package com.sporthub.service;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import com.sporthubrank.persistence.RegistrationWorkflowV2;
import com.sporthub.domain.tournament.SeasonRegistrationPolicy.FrozenPlayer;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RegistrationDisplayNamesTest {
    @Test
    void enrichesOnlyVerifiedInventoryAndPreservesStringIdsAndRosterEvidence() throws Exception {
        var jdbc =
                new JdbcTemplate(
                        new DriverManagerDataSource(
                                "jdbc:h2:mem:names_" + UUID.randomUUID(), "sa", ""));

        jdbc =
                new JdbcTemplate(
                        new DriverManagerDataSource(
                                "jdbc:h2:mem:names_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1",
                                "sa",
                                ""));
        jdbc.execute("CREATE TABLE teams(id BIGINT PRIMARY KEY,name VARCHAR(100))");
        jdbc.execute("CREATE TABLE users(id BIGINT PRIMARY KEY,username VARCHAR(100),email VARCHAR(100))");
        jdbc.execute("CREATE TABLE user_profiles(user_id BIGINT,full_name VARCHAR(100),avatar_url VARCHAR(200))");
        jdbc.execute("CREATE TABLE tournaments(id BIGINT PRIMARY KEY,sport_id BIGINT)");
        jdbc.execute("CREATE TABLE user_sport_ranks(user_id BIGINT,sport_id BIGINT,rank_tier VARCHAR(30),rating_points INT)");
        jdbc.update("INSERT INTO teams VALUES(15,'Đội Bình Minh'),(16,'Đội không thuộc trang')");
        jdbc.update("INSERT INTO users VALUES(1,'minhan','an@example.invalid'),(2,'quocbao',NULL),(99,'outside','outside@example.invalid')");
        jdbc.update("INSERT INTO user_profiles VALUES(1,'Nguyễn Minh An','https://example.invalid/avatar.png'),(2,'Trần Quốc Bảo',NULL)");
        jdbc.update("INSERT INTO tournaments VALUES(6,3)");
        jdbc.update("INSERT INTO user_sport_ranks VALUES(1,3,'GOLD',1200),(1,4,'SILVER',900),(2,4,'GOLD',1300)");
        var frozen = new FrozenPlayer(1, 10, 2, true, 30L, 31L, 810, "SILVER");
        var entry =
                new RegistrationWorkflowV2.Entry(
                        "100",
                        "15",
                        "APPROVED",
                        "2",
                        "1",
                        List.of("1", "2"),
                        null,
                        List.of(frozen));
        var inventory =
                new RegistrationWorkflowV2.Inventory(
                        "6", "6", "0", "1", "0", "4", true, "2", false, List.of(entry), 0, 20, "1");
        var result = new RegistrationDisplayNames(jdbc).enrich(inventory);
        var mapper = new ObjectMapper();
        var text = mapper.writeValueAsString(result);
        var parser = mapper.getFactory().createParser(text);
        parser.enable(com.fasterxml.jackson.core.JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
        com.fasterxml.jackson.databind.JsonNode json = mapper.readTree(parser);
        assertEquals("Đội Bình Minh", json.at("/content/0/teamName").asText());
        assertEquals("Nguyễn Minh An", json.at("/content/0/frozenPlayers/0/fullName").asText());
        assertEquals("Trần Quốc Bảo", json.at("/content/0/nominatedPlayers/1/fullName").asText());
        assertEquals("minhan", json.at("/content/0/nominatedPlayers/0/username").asText());
        assertEquals("an@example.invalid", json.at("/content/0/nominatedPlayers/0/email").asText());
        assertEquals("https://example.invalid/avatar.png", json.at("/content/0/nominatedPlayers/0/avatarUrl").asText());
        assertEquals("GOLD", json.at("/content/0/nominatedPlayers/0/currentRankTier").asText());
        assertEquals(1200, json.at("/content/0/nominatedPlayers/0/currentElo").asInt());
        assertTrue(json.at("/content/0/nominatedPlayers/1/currentElo").isNull());
        assertEquals(810, json.at("/content/0/frozenPlayers/0/rating").asInt());
        assertEquals("1", json.at("/content/0/frozenPlayers/0/userId").asText());
        assertEquals("10", json.at("/content/0/frozenPlayers/0/membershipId").asText());
        assertEquals("2", json.at("/content/0/version").asText());
        assertEquals(1, json.path("content").size());
        assertFalse(text.contains("outside"));
    }
}
