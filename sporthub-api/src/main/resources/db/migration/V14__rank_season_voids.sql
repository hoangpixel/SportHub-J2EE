CREATE TABLE rank_season_voids (
    season_id BIGINT NOT NULL PRIMARY KEY,
    actor_id BIGINT NOT NULL,
    reason VARCHAR(500) NOT NULL,
    previous_status VARCHAR(30) NOT NULL,
    voided_at DATETIME(6) NOT NULL,
    FOREIGN KEY (season_id) REFERENCES rank_seasons(id),
    FOREIGN KEY (actor_id) REFERENCES users(id)
);
