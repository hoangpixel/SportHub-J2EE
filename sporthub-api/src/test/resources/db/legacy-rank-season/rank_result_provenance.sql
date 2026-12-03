ALTER TABLE rank_seasons ADD COLUMN version INT NOT NULL DEFAULT 1;
ALTER TABLE rank_seasons ADD COLUMN result_sequence BIGINT NOT NULL DEFAULT 0;
ALTER TABLE matches ADD COLUMN rank_season_version INT;
ALTER TABLE matches ADD COLUMN result_sequence BIGINT;
ALTER TABLE matches ADD CONSTRAINT uk_rank_season_match_sequence UNIQUE (rank_season_id,result_sequence);
