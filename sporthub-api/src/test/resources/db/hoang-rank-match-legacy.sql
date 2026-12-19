-- Synthetic, isolated MySQL fixture. Never import into an application database.
CREATE TABLE users (id __USER_ID_TYPE__ NOT NULL PRIMARY KEY, username VARCHAR(50) NOT NULL) ENGINE=InnoDB;
CREATE TABLE sports (id BIGINT NOT NULL PRIMARY KEY, name VARCHAR(100) NOT NULL) ENGINE=InnoDB;
CREATE TABLE tournaments (id BIGINT NOT NULL PRIMARY KEY) ENGINE=InnoDB;
CREATE TABLE tournament_rounds (id BIGINT NOT NULL PRIMARY KEY) ENGINE=InnoDB;
CREATE TABLE courts (id BIGINT NOT NULL PRIMARY KEY) ENGINE=InnoDB;
CREATE TABLE tournament_teams (id BIGINT NOT NULL PRIMARY KEY) ENGINE=InnoDB;
CREATE TABLE matches (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 tournament_id BIGINT NOT NULL, round_id BIGINT NOT NULL, court_id BIGINT,
 team1_tournament_team_id BIGINT, team2_tournament_team_id BIGINT,
 match_number INT NOT NULL, scheduled_start_at DATETIME(6), scheduled_end_at DATETIME(6),
 actual_start_at DATETIME(6), actual_end_at DATETIME(6),
 team1_score INT DEFAULT 0, team2_score INT DEFAULT 0,
 winner_tournament_team_id BIGINT, next_match_id BIGINT, next_match_slot VARCHAR(20),
 status VARCHAR(30) DEFAULT 'SCHEDULED', result_entered_by __USER_ID_TYPE__,
 result_entered_at DATETIME(6), rating_processed_at DATETIME(6), created_at DATETIME(6), updated_at DATETIME(6),
 UNIQUE KEY uk_matches_round_match_number(round_id, match_number),
 KEY idx_matches_court_schedule(court_id, scheduled_start_at, scheduled_end_at),
 KEY idx_matches_tournament(tournament_id), KEY idx_matches_round(round_id), KEY idx_matches_next_match(next_match_id),
 CONSTRAINT fk_match_tournament FOREIGN KEY(tournament_id) REFERENCES tournaments(id),
 CONSTRAINT fk_match_round FOREIGN KEY(round_id) REFERENCES tournament_rounds(id),
 CONSTRAINT fk_match_court FOREIGN KEY(court_id) REFERENCES courts(id),
 CONSTRAINT fk_match_team1 FOREIGN KEY(team1_tournament_team_id) REFERENCES tournament_teams(id),
 CONSTRAINT fk_match_team2 FOREIGN KEY(team2_tournament_team_id) REFERENCES tournament_teams(id),
 CONSTRAINT fk_match_winner FOREIGN KEY(winner_tournament_team_id) REFERENCES tournament_teams(id),
 CONSTRAINT fk_match_next FOREIGN KEY(next_match_id) REFERENCES matches(id),
 CONSTRAINT fk_match_recorder FOREIGN KEY(result_entered_by) REFERENCES users(id)
) ENGINE=InnoDB;
INSERT INTO users VALUES (1,'fixture1'),(2,'fixture2');
INSERT INTO sports VALUES (1,'Fixture sport');
INSERT INTO tournaments VALUES (10);
INSERT INTO tournament_rounds VALUES (20),(21);
INSERT INTO courts VALUES (30);
INSERT INTO tournament_teams VALUES (101),(102);
INSERT INTO matches(id,tournament_id,round_id,court_id,team1_tournament_team_id,team2_tournament_team_id,
 match_number,team1_score,team2_score,winner_tournament_team_id,status,result_entered_by,result_entered_at,rating_processed_at)
VALUES (1000,10,20,30,101,102,1,11,7,101,'COMPLETED',1,'2026-11-01 12:00:00.123456','2026-11-01 12:00:00.123456'),
 (1001,10,21,NULL,NULL,NULL,1,0,0,NULL,'CREATED',NULL,NULL,NULL);
UPDATE matches SET next_match_id=1001,next_match_slot='TEAM1' WHERE id=1000;
