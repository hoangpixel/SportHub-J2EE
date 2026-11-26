ALTER TABLE matches
    ADD COLUMN result_kind VARCHAR(30),
    ADD COLUMN result_reason VARCHAR(500),
    ADD COLUMN forfeiting_team_id BIGINT,
    ADD COLUMN rating_policy VARCHAR(50),
    ADD FOREIGN KEY (forfeiting_team_id) REFERENCES tournament_teams(id);

ALTER TABLE match_participants MODIFY COLUMN result ENUM('WIN','LOSS','DRAW','FORFEIT') NOT NULL;
