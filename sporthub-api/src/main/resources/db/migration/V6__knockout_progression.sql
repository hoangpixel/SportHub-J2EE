ALTER TABLE matches
    ADD COLUMN loser_next_match_id BIGINT,
    ADD COLUMN loser_next_match_slot VARCHAR(20),
    ADD COLUMN is_third_place BOOLEAN NOT NULL DEFAULT FALSE,
    ADD CONSTRAINT fk_matches_loser_next FOREIGN KEY (loser_next_match_id) REFERENCES matches (id);
