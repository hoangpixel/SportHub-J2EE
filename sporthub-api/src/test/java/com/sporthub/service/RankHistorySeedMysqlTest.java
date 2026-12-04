package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.sporthub.seeder.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.DriverManager;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@EnabledIfSystemProperty(named = "sporthub.seed.mysql", matches = "true")
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "spring.jpa.hibernate.ddl-auto=create", "spring.jpa.show-sql=false",
                    "logging.level.root=WARN",
            "logging.level.org.hibernate.SQL=OFF", "azure.storage.connection-string=",
                    "google.client-id=",
            "jwt.secret=c3BvcnRodWItdGVzdC1zaWduaW5nLWtleS0wMTIzNDU2Nzg5MDEyMzQ1Njc4OQ==",
                    "jwt.expiration=600000"
        })
class RankHistorySeedMysqlTest {
    static final String DB = "sporthub_hoang_rank_history_dev";
    static final String URL = "jdbc:mysql://127.0.0.1:23316/" + DB;
    @Autowired JdbcTemplate jdbc;
    @Autowired TestRestTemplate http;
    @Autowired EloService elo;
    @MockBean DatabaseSeeder databaseSeeder;
    @MockBean DemoAccountSeeder demoAccountSeeder;
    @MockBean TimeSlotSeeder timeSlotSeeder;
    @MockBean AzureBlobStorageService storage;

    @DynamicPropertySource
    static void isolatedDatabase(DynamicPropertyRegistry registry) throws Exception {
        Path expected =
                Path.of(
                                System.getProperty(
                                        "sporthub.seed.test.datadir", "target/ui-seed/mysql-data"))
                        .toAbsolutePath()
                        .normalize();
        assertTrue(
                expected.startsWith(Path.of("target/ui-seed").toAbsolutePath().normalize()),
                "Test data must stay under target/ui-seed");
        try (var c = DriverManager.getConnection("jdbc:mysql://127.0.0.1:23316/mysql", "root", "");
                var statement = c.createStatement()) {
            try (var rs = statement.executeQuery("SELECT @@datadir")) {
                assertTrue(rs.next());
                assertEquals(
                        expected.toString().replace('\\', '/').toLowerCase(Locale.ROOT),
                        rs.getString(1)
                                .replace('\\', '/')
                                .replaceAll("/+$", "")
                                .toLowerCase(Locale.ROOT),
                        "Refusing a different MySQL instance");
            }
            try (var rs =
                    statement.executeQuery(
                            "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='"
                                    + DB
                                    + "'")) {
                rs.next();
                assertEquals(
                        0,
                        rs.getInt(1),
                        "Refusing schema reset: this test requires an EMPTY dedicated database");
            }
            statement.execute("CREATE DATABASE IF NOT EXISTS " + DB);
        }
        registry.add("spring.datasource.url", () -> URL);
        registry.add("spring.datasource.username", () -> "root");
        registry.add("spring.datasource.password", () -> "");
        registry.add("spring.datasource.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
    }

    record SqlResult(int exit, String output, String error) {}

    SqlResult sql(String database, String statements) throws Exception {
        String mysql =
                System.getProperty(
                        "sporthub.mysql.bin",
                        "C:/Program Files/MySQL/MySQL Server 8.0/bin/mysql.exe");

        Path output = Files.createTempFile(Path.of("target/ui-seed"), "mysql-fk-", ".out");
        Path error = Files.createTempFile(Path.of("target/ui-seed"), "mysql-fk-", ".err");
        var process =
                new ProcessBuilder(
                                mysql,
                                "--no-defaults",
                                "--protocol=TCP",
                                "--host=127.0.0.1",
                                "--port=23316",
                                "--user=root",
                                "--batch",
                                "--raw",
                                database)
                        .redirectOutput(output.toFile())
                        .redirectError(error.toFile())
                        .start();
        try (var input = process.getOutputStream()) {
            input.write(statements.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
        }
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            fail("MySQL script timed out");
        }
        return new SqlResult(
                process.exitValue(), Files.readString(output), Files.readString(error));
    }

    SqlResult script(String file, String passwordHash, boolean confirmed) throws Exception {
        String prefix =
                "SET SESSION SQL_SAFE_UPDATES=1; SET @sporthub_fixture_confirm="
                        + (confirmed ? "'SHFIXRH1_DEV_ONLY'" : "NULL")
                        + "; SET @sporthub_fixture_password_hash='"
                        + passwordHash
                        + "';\n";
        return sql(DB, prefix + Files.readString(Path.of("../docs/database/dev-seeds", file)));
    }

    SqlResult migrate(String database) throws Exception {
        return sql(
                database,
                "SET @sporthub_history_fk_database='"
                        + database
                        + "'; SET @sporthub_history_fk_confirm='MATCH_HISTORY_FK_BACKUP_VERIFIED';\n"
                        + Files.readString(
                                Path.of(
                                        "../docs/database/migrations/20261110_hoang_match_participant_fks.sql")));
    }

    long count(String sql) {
        return Objects.requireNonNull(jdbc.queryForObject(sql, Long.class));
    }

    void success(SqlResult result) {
        assertEquals(0, result.exit(), result.error());
    }

    String token(String username, String password) {
        var response =
                http.postForEntity(
                        "/api/auth/login",
                        Map.of("username", username, "password", password),
                        JsonNode.class);
        assertEquals(HttpStatus.OK, response.getStatusCode());
        return Objects.requireNonNull(response.getBody()).get("accessToken").asText();
    }

    JsonNode get(String path, String token) {
        var headers = new HttpHeaders();
        headers.setBearerAuth(token);
        var response =
                http.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);
        assertEquals(HttpStatus.OK, response.getStatusCode());
        return Objects.requireNonNull(response.getBody());
    }

    @Test
    void seedReadApisIdempotencyAndCleanupPreserveUnrelatedData() throws Exception {
        jdbc.update("INSERT INTO roles(name) VALUES('USER'),('STAFF')");
        jdbc.update(
                "INSERT INTO users(username,email,status) VALUES('unrelatedcontrol','control@example.invalid','ACTIVE')");
        long control = count("SELECT id FROM users WHERE username='unrelatedcontrol'");
        jdbc.update(
                "INSERT INTO sports(name,status,created_at,default_match_duration_minutes) VALUES('Unrelated control sport','ACTIVE',UTC_TIMESTAMP(6),15)");
        long controlSport = count("SELECT id FROM sports WHERE name='Unrelated control sport'");
        String controlBefore =
                jdbc.queryForObject(
                        "SELECT CONCAT(id,':',username,':',email,':',status) FROM users WHERE id=?",
                        String.class,
                        control);
        String password = UUID.randomUUID() + "Fixture!";
        String hash = new BCryptPasswordEncoder().encode(password);
        String seed = "sporthub-rank-history-seed.sql",
                cleanup = "sporthub-rank-history-cleanup.sql";

        assertEquals(
                2,
                count(
                        "SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema=DATABASE() AND table_name='match_participants' AND column_name IN('match_id','tournament_team_id') AND referenced_table_name IS NOT NULL"));
        assertEquals(0, count("SELECT COUNT(*) FROM match_participants"));
        jdbc.execute(
                "ALTER TABLE match_participants DROP FOREIGN KEY fk_match_participants_match, DROP FOREIGN KEY fk_match_participants_tournament_team");

        var rankOnly = script(seed, hash, true);
        success(rankOnly);
        assertTrue(rankOnly.output().contains("APPLIED_RANK_ONLY_HISTORY_BLOCKED_OR_DISABLED"));
        assertEquals(4, count("SELECT COUNT(*) FROM users WHERE username LIKE 'shfixrh1%'"));
        assertEquals(5, count("SELECT COUNT(*) FROM user_sport_ranks"));
        assertEquals(0, count("SELECT COUNT(*) FROM match_participants"));
        success(script(seed, hash, true));
        success(script(cleanup, hash, true));
        assertEquals(0, count("SELECT COUNT(*) FROM users WHERE username LIKE 'shfixrh1%'"));

        success(migrate(DB));
        assertEquals(
                2,
                count(
                        "SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema=DATABASE() AND table_name='match_participants' AND column_name IN('match_id','tournament_team_id') AND referenced_table_name IS NOT NULL"));
        var rerun = migrate(DB);
        success(rerun);
        assertTrue(rerun.output().contains("ALREADY_PRESENT_MATCH_HISTORY_FKS"));
        var applied = script(seed, hash, true);
        success(applied);
        assertTrue(applied.output().contains("APPLIED_HISTORY_READ_FIXTURE"));
        assertEquals(5, count("SELECT COUNT(*) FROM users WHERE username LIKE 'shfixrh1%'"));
        assertEquals(14, count("SELECT COUNT(*) FROM matches"));
        assertEquals(28, count("SELECT COUNT(*) FROM match_participants"));
        assertEquals(125, count("SELECT COUNT(*) FROM sh_dev_seed_rows WHERE seed_key='SHFIXRH1'"));
        var repeated = script(seed, hash, true);
        success(repeated);
        assertTrue(repeated.output().contains("ALREADY_APPLIED"));
        assertEquals(14, count("SELECT COUNT(*) FROM matches"));
        success(migrate(DB));
        assertNotEquals(
                0,
                script(seed, hash, false).exit(),
                "Missing confirmation must be rejected before helper DDL");
        assertEquals(125, count("SELECT COUNT(*) FROM sh_dev_seed_rows WHERE seed_key='SHFIXRH1'"));

        long sportA = count("SELECT id FROM sports WHERE name='SHFIXRH1 Badminton'");
        long sportB = count("SELECT id FROM sports WHERE name='SHFIXRH1 Tennis'");
        long alice = count("SELECT id FROM users WHERE username='shfixrh1alice'");
        String aliceToken = token("shfixrh1alice", password);
        assertEquals(
                HttpStatus.UNAUTHORIZED,
                http.getForEntity("/api/ranks/me?sportId=" + sportA, JsonNode.class)
                        .getStatusCode());
        assertEquals(
                14,
                get("/api/users/me/match-history?page=0&size=10", aliceToken)
                        .get("totalElements")
                        .asInt());
        assertEquals(
                10,
                get("/api/users/me/match-history?page=0&size=10", aliceToken)
                        .get("content")
                        .size());
        assertEquals(
                4,
                get("/api/users/me/match-history?page=1&size=10", aliceToken)
                        .get("content")
                        .size());
        assertEquals(
                6,
                get("/api/users/me/match-history?sportId=" + sportA + "&result=WIN", aliceToken)
                        .get("totalElements")
                        .asInt());
        assertEquals(
                6,
                get("/api/users/me/match-history?sportId=" + sportA + "&result=LOSS", aliceToken)
                        .get("totalElements")
                        .asInt());
        assertEquals(
                2,
                get("/api/users/me/match-history?sportId=" + sportB, aliceToken)
                        .get("totalElements")
                        .asInt());
        assertEquals(
                3,
                get("/api/ranks/leaderboard?sportId=" + sportA, aliceToken)
                        .get("totalElements")
                        .asInt());
        assertEquals(
                2,
                get("/api/ranks/leaderboard?sportId=" + sportB, aliceToken)
                        .get("totalElements")
                        .asInt());
        assertEquals(
                12,
                get("/api/ranks/me?sportId=" + sportA, aliceToken).get("rankedMatches").asInt());
        assertEquals(
                0,
                get("/api/ranks/me?sportId=" + sportA, token("shfixrh1new", password))
                        .get("ratingPoints")
                        .asInt());
        assertEquals(
                0,
                count(
                        "SELECT COUNT(*) FROM user_sport_ranks r JOIN users u ON u.id=r.user_id WHERE u.username='shfixrh1new'"));
        assertEquals(
                "IRON",
                get("/api/ranks/me?sportId=" + sportA, token("shfixrh1zero", password))
                        .get("rankTier")
                        .asText());

        for (var row :
                jdbc.queryForList(
                        "SELECT p.rating_before,p.rating_after,p.rating_change,p.rank_tier_after,p.result,q.rating_before opponent FROM match_participants p JOIN match_participants q ON p.match_id=q.match_id AND p.user_id<>q.user_id")) {
            int before = ((Number) row.get("rating_before")).intValue(),
                    after = ((Number) row.get("rating_after")).intValue();
            int delta =
                    elo.delta(
                            before,
                            ((Number) row.get("opponent")).intValue(),
                            "WIN".equals(row.get("result")));
            assertEquals(Math.max(0, before + delta), after);
            assertEquals(after - before, ((Number) row.get("rating_change")).intValue());
            assertEquals(elo.tier(after), row.get("rank_tier_after"));
        }
        assertEquals(
                0,
                count(
                        "SELECT COUNT(*) FROM match_participants p LEFT JOIN matches m ON m.id=p.match_id LEFT JOIN tournament_teams tt ON tt.id=p.tournament_team_id WHERE m.id IS NULL OR tt.id IS NULL"));
        assertEquals(
                0,
                count(
                        "SELECT COUNT(*) FROM user_sport_ranks r WHERE r.ranked_matches <> (SELECT COUNT(*) FROM match_participants p JOIN matches m ON m.id=p.match_id JOIN tournaments t ON t.id=m.tournament_id WHERE p.user_id=r.user_id AND t.sport_id=r.sport_id)"));

        jdbc.update("UPDATE user_profiles SET full_name='Changed fixture' WHERE user_id=?", alice);
        assertNotEquals(0, script(cleanup, hash, true).exit());
        assertEquals(14, count("SELECT COUNT(*) FROM matches"));
        jdbc.update(
                "UPDATE user_profiles SET full_name='SHFIXRH1 Alice Player' WHERE user_id=?",
                alice);
        jdbc.update(
                "INSERT INTO teams(owner_user_id,sport_id,name,status,created_at) VALUES(?,?,'Unrelated reference','ACTIVE',UTC_TIMESTAMP(6))",
                alice,
                controlSport);
        long reference = count("SELECT id FROM teams WHERE name='Unrelated reference'");
        assertNotEquals(0, script(cleanup, hash, true).exit());
        assertEquals(1, count("SELECT COUNT(*) FROM teams WHERE id=" + reference));
        jdbc.update("DELETE FROM teams WHERE id=?", reference);
        success(script(cleanup, hash, true));
        success(script(cleanup, hash, true));
        assertEquals(0, count("SELECT COUNT(*) FROM users WHERE username LIKE 'shfixrh1%'"));
        assertEquals(0, count("SELECT COUNT(*) FROM matches"));
        assertEquals(0, count("SELECT COUNT(*) FROM user_sport_ranks"));
        assertEquals(
                controlBefore,
                jdbc.queryForObject(
                        "SELECT CONCAT(id,':',username,':',email,':',status) FROM users WHERE id=?",
                        String.class,
                        control));
        assertEquals(1, count("SELECT COUNT(*) FROM sports WHERE id=" + controlSport));
        assertEquals(2, count("SELECT COUNT(*) FROM roles"));
        System.out.println(
                "MYSQL_SEED_READ_APIS_VERIFIED: rank-only fallback, 14 matches/28 history rows, idempotence, real JWT REST, guarded cleanup, unrelated data preserved");
    }

    String scratch(String alteration) throws Exception {
        String database = "hoang_fk_test_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.execute("CREATE DATABASE " + database);
        success(
                sql(
                        database,
                        "CREATE TABLE matches(id BIGINT NOT NULL PRIMARY KEY) ENGINE=InnoDB;"
                                + "CREATE TABLE tournament_teams(id BIGINT NOT NULL PRIMARY KEY) ENGINE=InnoDB;"
                                + "CREATE TABLE match_participants(id BIGINT NOT NULL PRIMARY KEY,match_id BIGINT NOT NULL,tournament_team_id BIGINT NOT NULL) ENGINE=InnoDB;"
                                + "INSERT INTO matches VALUES(1); INSERT INTO tournament_teams VALUES(1);"
                                + "INSERT INTO match_participants VALUES(7,1,1);"
                                + alteration));
        return database;
    }

    String businessSnapshot(String database) throws Exception {
        return sql(
                        database,
                        "SELECT * FROM matches; SELECT * FROM tournament_teams; SELECT * FROM match_participants; SHOW CREATE TABLE matches; SHOW CREATE TABLE tournament_teams; SHOW CREATE TABLE match_participants;")
                .output();
    }

    void rejectedUnchanged(String alteration, String diagnostic) throws Exception {
        String database = scratch(alteration), before = businessSnapshot(database);
        var result = migrate(database);
        assertNotEquals(0, result.exit(), alteration);
        assertTrue(result.error().contains(diagnostic), result.error());
        assertEquals(
                before,
                businessSnapshot(database),
                "Preflight rejection must preserve business schema/data");
    }

    @Test
    void migrationChecksAllRelationsBeforeDdlAndPreservesPopulatedData() throws Exception {
        String database = scratch("");
        String before = sql(database, "SELECT * FROM match_participants;").output();
        success(migrate(database));
        assertEquals(before, sql(database, "SELECT * FROM match_participants;").output());
        String after = businessSnapshot(database);
        success(migrate(database));
        assertEquals(after, businessSnapshot(database));
        assertNotEquals(
                0, sql(database, "UPDATE match_participants SET match_id=99 WHERE id=7;").exit());
        assertNotEquals(
                0,
                sql(database, "UPDATE match_participants SET tournament_team_id=99 WHERE id=7;")
                        .exit());
        assertNotEquals(0, sql(database, "DELETE FROM matches WHERE id=1;").exit());
        assertNotEquals(0, sql(database, "DELETE FROM tournament_teams WHERE id=1;").exit());
        assertEquals(after, businessSnapshot(database));
        String partial =
                scratch(
                        "ALTER TABLE match_participants ADD CONSTRAINT custom_existing_match FOREIGN KEY(match_id) REFERENCES matches(id);");
        success(migrate(partial));
        assertTrue(
                sql(partial, "SHOW CREATE TABLE match_participants;")
                        .output()
                        .contains("custom_existing_match"));
        assertFalse(
                sql(partial, "SHOW CREATE TABLE match_participants;")
                        .output()
                        .contains("CONSTRAINT `fk_match_participants_match`"));
        String existing =
                scratch(
                        "ALTER TABLE match_participants ADD CONSTRAINT custom_match FOREIGN KEY(match_id) REFERENCES matches(id), ADD CONSTRAINT custom_team FOREIGN KEY(tournament_team_id) REFERENCES tournament_teams(id);");
        String existingBefore = businessSnapshot(existing);
        success(migrate(existing));
        assertEquals(existingBefore, businessSnapshot(existing));
        rejectedUnchanged("DROP TABLE tournament_teams;", "InnoDB BASE TABLEs");
        rejectedUnchanged(
                "ALTER TABLE match_participants DROP COLUMN tournament_team_id;", "signed BIGINT");
        rejectedUnchanged(
                "ALTER TABLE match_participants MODIFY tournament_team_id BIGINT UNSIGNED NOT NULL;",
                "signed BIGINT");
        rejectedUnchanged("ALTER TABLE tournament_teams MODIFY id INT NOT NULL;", "signed BIGINT");
        rejectedUnchanged("ALTER TABLE match_participants ENGINE=MyISAM;", "InnoDB BASE TABLEs");
        rejectedUnchanged(
                "UPDATE match_participants SET match_id=999 WHERE id=7;",
                "Orphan data on match_id");
        rejectedUnchanged(
                "UPDATE match_participants SET tournament_team_id=999 WHERE id=7;",
                "Orphan data on tournament_team_id");
        rejectedUnchanged(
                "ALTER TABLE matches DROP PRIMARY KEY;", "single-column full unique index");
        rejectedUnchanged(
                "ALTER TABLE match_participants ADD INDEX idx_match_participant_team(match_id);",
                "Index name collision");
        rejectedUnchanged(
                "CREATE TABLE other_children(id BIGINT, CONSTRAINT fk_match_participants_tournament_team FOREIGN KEY(id) REFERENCES matches(id)) ENGINE=InnoDB;",
                "Constraint name collision");
        rejectedUnchanged(
                "ALTER TABLE match_participants ADD CONSTRAINT wrong_parent FOREIGN KEY(match_id) REFERENCES tournament_teams(id);",
                "Conflicting/composite/duplicate FK");
        rejectedUnchanged(
                "ALTER TABLE matches ADD COLUMN id2 BIGINT NOT NULL DEFAULT 1, ADD UNIQUE KEY composite_parent(id,id2); ALTER TABLE match_participants ADD CONSTRAINT composite_fk FOREIGN KEY(match_id,tournament_team_id) REFERENCES matches(id,id2);",
                "Conflicting/composite/duplicate FK");
        rejectedUnchanged(
                "ALTER TABLE match_participants MODIFY tournament_team_id BIGINT NULL;",
                "signed BIGINT");
        var noConfirmation =
                sql(
                        database,
                        Files.readString(
                                Path.of(
                                        "../docs/database/migrations/20261110_hoang_match_participant_fks.sql")));
        assertNotEquals(0, noConfirmation.exit());
        assertEquals(after, businessSnapshot(database));
        System.out.println(
                "MYSQL_FK_MIGRATION_VERIFIED: populated data/indexes, rerun/custom names, orphan/type/engine/schema/index/FK collision rejection, RESTRICT enforcement");
    }
}
