CREATE TABLE rank_seasons (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    sport_id BIGINT NOT NULL,
    season_number INT NOT NULL,
    name VARCHAR(150) NOT NULL,
    start_at DATETIME(6) NOT NULL,
    end_at DATETIME(6) NOT NULL,
    status VARCHAR(30) NOT NULL,
    closed_at DATETIME(6),
    UNIQUE (sport_id, season_number),
    FOREIGN KEY (sport_id) REFERENCES sports(id)
);
ALTER TABLE matches ADD COLUMN rank_season_id BIGINT;
ALTER TABLE matches ADD FOREIGN KEY (rank_season_id) REFERENCES rank_seasons(id);
ALTER TABLE tournament_team_members ADD COLUMN rank_season_id BIGINT;
ALTER TABLE tournament_team_members ADD FOREIGN KEY (rank_season_id) REFERENCES rank_seasons(id);

CREATE TABLE user_season_rank_results (
    season_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    rating_points INT NOT NULL,
    rank_tier VARCHAR(30) NOT NULL,
    placement INT NOT NULL,
    ranked_matches INT NOT NULL,
    wins INT NOT NULL,
    losses INT NOT NULL,
    draws INT NOT NULL,
    carryover_points INT NOT NULL,
    PRIMARY KEY (season_id, user_id),
    UNIQUE (season_id, placement),
    FOREIGN KEY (season_id) REFERENCES rank_seasons(id),
    FOREIGN KEY (user_id) REFERENCES users(id)
);
