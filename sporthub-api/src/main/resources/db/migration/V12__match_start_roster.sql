CREATE TABLE match_start_roster (
    match_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    tournament_team_id BIGINT NOT NULL,
    PRIMARY KEY (match_id,user_id),
    FOREIGN KEY (match_id) REFERENCES matches(id),
    FOREIGN KEY (user_id) REFERENCES users(id),
    FOREIGN KEY (tournament_team_id) REFERENCES tournament_teams(id)
);
ALTER TABLE matches ADD COLUMN start_roster_locked BOOLEAN NOT NULL DEFAULT FALSE;
