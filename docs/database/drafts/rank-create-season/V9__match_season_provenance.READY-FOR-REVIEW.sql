-- READY-FOR-REVIEW ONLY. Requires approved V1-V8; never a runtime Flyway resource.
-- Existing Match rows remain NULL (legacy/unknown), never fabricated/backfilled provenance.
-- Enable the same-unit JpaMatchSeasonCoordinator for ALL Match START/COMPLETE writers before
-- enabling coordinated Season evidence. No direct SQL result writes or uncoordinated writers.
ALTER TABLE matches
    ADD COLUMN rank_season_id BIGINT NULL,
    ADD COLUMN result_sequence BIGINT NULL,
    ADD COLUMN start_version INT NULL,
    ADD COLUMN policy_id VARCHAR(50) NULL,
    ADD CONSTRAINT fk_match_rank_season FOREIGN KEY (rank_season_id) REFERENCES rank_seasons(id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    ADD CONSTRAINT uk_match_season_sequence UNIQUE (rank_season_id, result_sequence),
    ADD INDEX idx_match_season_status (rank_season_id, status),
    ADD CONSTRAINT ck_match_season_provenance CHECK (
        (rank_season_id IS NULL AND start_version IS NULL AND policy_id IS NULL AND result_sequence IS NULL)
        OR (rank_season_id IS NOT NULL AND start_version IS NOT NULL AND start_version > 1
            AND policy_id IS NOT NULL AND BINARY policy_id = 'RANK_SEASON_MATCH_V1'
            AND (result_sequence IS NULL OR result_sequence > 0))),
    ADD CONSTRAINT ck_match_season_result CHECK (result_sequence IS NULL OR
        (status IS NOT NULL AND status = 'COMPLETED' AND rating_processed_at IS NOT NULL AND result_recorded_at IS NOT NULL));
-- FK Sport correspondence is checked under the Sport lock against tournaments.sport_id by the writer/evidence.
-- DDL implicitly commits. On failure preserve schema/history/evidence; no clean/repair/retry.
