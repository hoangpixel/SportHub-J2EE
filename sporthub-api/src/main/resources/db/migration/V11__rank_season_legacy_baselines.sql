CREATE TABLE rank_season_legacy_baselines (
    season_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    rating_points INT NOT NULL,
    rank_tier VARCHAR(30) NOT NULL,
    ranked_matches INT NOT NULL,
    wins INT NOT NULL,
    losses INT NOT NULL,
    draws INT NOT NULL,
    PRIMARY KEY (season_id,user_id),
    FOREIGN KEY (season_id) REFERENCES rank_seasons(id),
    FOREIGN KEY (user_id) REFERENCES users(id)
);
