-- V13 forward terminal snapshots and immutable audit evidence; requires verified V1-V12.
-- No rank data changes in DDL. Application finalization is separately authorized and transactional.
CREATE TABLE user_season_rank_results (
    id BIGINT NOT NULL AUTO_INCREMENT,
    season_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    final_rating INT NOT NULL,
    final_tier VARCHAR(30) NOT NULL,
    final_position INT NOT NULL,
    ranked_matches INT NOT NULL,
    wins INT NOT NULL,
    losses INT NOT NULL,
    draws INT NOT NULL,
    next_season_initial_rating INT NOT NULL,
    archived_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_season_result_user UNIQUE (season_id, user_id),
    CONSTRAINT uk_season_result_position UNIQUE (season_id, final_position),
    INDEX idx_season_result_user (user_id),
    CONSTRAINT fk_season_result_season FOREIGN KEY (season_id) REFERENCES rank_seasons(id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_season_result_user FOREIGN KEY (user_id) REFERENCES users(id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_season_result_position CHECK (final_position > 0),
    CONSTRAINT ck_season_result_counters CHECK (ranked_matches >= 0 AND wins >= 0 AND losses >= 0 AND draws >= 0),
    CONSTRAINT ck_season_result_reset CHECK (next_season_initial_rating = FLOOR(final_rating * 0.50)),
    CONSTRAINT ck_season_result_tier CHECK
        (BINARY final_tier IN ('IRON','BRONZE','SILVER','GOLD','PLATINUM','EMERALD','DIAMOND','MASTER','GRANDMASTER','CHALLENGER'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE rank_season_finalization_audits (
    id BIGINT NOT NULL AUTO_INCREMENT,
    season_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    actor_user_id BIGINT NOT NULL,
    previous_version INT NOT NULL,
    new_version INT NOT NULL,
    policy_id VARCHAR(50) NOT NULL,
    outcome VARCHAR(20) NOT NULL,
    evidence_fingerprint VARCHAR(64) NOT NULL,
    snapshot_fingerprint VARCHAR(64) NOT NULL,
    snapshot_count INT NOT NULL,
    finalized_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_season_finalize_receipt UNIQUE (season_id),
    INDEX idx_finalize_audit_season_sport (season_id, sport_id),
    INDEX idx_finalize_audit_actor (actor_user_id),
    CONSTRAINT fk_finalize_audit_season FOREIGN KEY (season_id, sport_id) REFERENCES rank_seasons(id, sport_id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_finalize_audit_actor FOREIGN KEY (actor_user_id) REFERENCES users(id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_finalize_audit_decision CHECK (BINARY policy_id = 'RANK_SEASON_FINALIZATION_V1'
        AND BINARY outcome = 'FINALIZED' AND previous_version > 0
        AND new_version = CAST(previous_version AS SIGNED) + 1 AND snapshot_count > 0),
    CONSTRAINT ck_finalize_audit_fingerprints CHECK
        (REGEXP_LIKE(evidence_fingerprint, '^[0-9A-F]{64}$', 'c')
            AND REGEXP_LIKE(snapshot_fingerprint, '^[0-9A-F]{64}$', 'c'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE rank_season_void_audits (
    id BIGINT NOT NULL AUTO_INCREMENT,
    season_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    actor_user_id BIGINT NOT NULL,
    previous_status VARCHAR(30) NOT NULL,
    previous_version INT NOT NULL,
    policy_id VARCHAR(50) NOT NULL,
    empty_classification VARCHAR(1) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    evidence_fingerprint VARCHAR(64) NOT NULL,
    voided_at DATETIME(6) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_season_void_receipt UNIQUE (season_id),
    INDEX idx_void_audit_season_sport (season_id, sport_id),
    INDEX idx_void_audit_actor (actor_user_id),
    CONSTRAINT fk_void_audit_season FOREIGN KEY (season_id, sport_id) REFERENCES rank_seasons(id, sport_id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_void_audit_actor FOREIGN KEY (actor_user_id) REFERENCES users(id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_void_audit_decision CHECK (BINARY previous_status = 'CLOSING' AND previous_version > 0
        AND BINARY policy_id = 'EMPTY_SEASON_VOID_V1' AND BINARY empty_classification IN ('A','B','C')),
    CONSTRAINT ck_void_audit_reason CHECK (CHAR_LENGTH(TRIM(reason)) BETWEEN 1 AND 500),
    CONSTRAINT ck_void_audit_time CHECK (created_at = voided_at),
    CONSTRAINT ck_void_audit_fingerprint CHECK (REGEXP_LIKE(evidence_fingerprint, '^[0-9A-Fa-f]{64}$', 'c'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

DELIMITER $$
CREATE TRIGGER tr_season_result_immutable BEFORE UPDATE ON user_season_rank_results FOR EACH ROW
BEGIN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Season rank result is immutable';
END$$
CREATE TRIGGER tr_finalize_audit_immutable BEFORE UPDATE ON rank_season_finalization_audits FOR EACH ROW
BEGIN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Season finalization audit is immutable';
END$$
CREATE TRIGGER tr_void_audit_immutable BEFORE UPDATE ON rank_season_void_audits FOR EACH ROW
BEGIN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Season void audit is immutable';
END$$
DELIMITER ;

DELIMITER $$
CREATE TRIGGER tr_season_result_no_delete BEFORE DELETE ON user_season_rank_results FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Retained terminal evidence'; END$$
CREATE TRIGGER tr_finalize_audit_no_delete BEFORE DELETE ON rank_season_finalization_audits FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Retained terminal evidence'; END$$
CREATE TRIGGER tr_void_audit_no_delete BEFORE DELETE ON rank_season_void_audits FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Retained terminal evidence'; END$$
DELIMITER ;

ALTER TABLE season_workflow_commands DROP CHECK ck_season_workflow_commands_operation;
ALTER TABLE season_workflow_commands ADD CONSTRAINT ck_season_workflow_commands_operation CHECK (operation IN ('CREATE','ACTIVATE','CLOSE','FINALIZE','VOID'));
ALTER TABLE rank_season_lifecycle_audits DROP CHECK ck_lifecycle_audit_transition;
ALTER TABLE rank_season_lifecycle_audits ADD CONSTRAINT ck_lifecycle_audit_transition CHECK ((previous_status IS NULL AND BINARY new_status='UPCOMING' AND previous_version=0 AND new_version=1) OR (previous_status IS NOT NULL AND previous_version>0 AND new_version=CAST(previous_version AS SIGNED)+1 AND ((BINARY previous_status='UPCOMING' AND BINARY new_status='ACTIVE') OR (BINARY previous_status='ACTIVE' AND BINARY new_status='CLOSING') OR (BINARY previous_status='CLOSING' AND BINARY new_status IN ('CLOSED','VOIDED')))));
