-- V2 REPLACEMENT CANDIDATE: READY-FOR-REVIEW / NON-DEPLOYABLE.
-- ONLY after exact current V1-V7, INSTEAD OF old compatibility/registration V8/V9.
-- No migrations, seed/backfill, grants, finalization, reset or default runtime activation.
-- UTC DATETIME(6); application must use READ_COMMITTED, Sport-first locks and one EM.
CREATE TABLE rank_seasons (
    id BIGINT NOT NULL AUTO_INCREMENT,
    sport_id BIGINT NOT NULL,
    season_number INT NOT NULL,
    name VARCHAR(150) NOT NULL,
    start_at DATETIME(6) NOT NULL,
    end_at DATETIME(6) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'UPCOMING',
    reset_ratio DECIMAL(3,2) NOT NULL DEFAULT 0.50,
    version INT NOT NULL DEFAULT 1,
    result_sequence BIGINT NOT NULL DEFAULT 0,
    enrollment_activated_at DATETIME(6) NULL,
    closed_at DATETIME(6) NULL,
    voided_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NULL,
    occupied_sport_id BIGINT GENERATED ALWAYS AS
        (CASE WHEN status IN ('ACTIVE','CLOSING') THEN sport_id ELSE NULL END) VIRTUAL,
    PRIMARY KEY (id),
    CONSTRAINT uk_rank_season_identity UNIQUE (id, sport_id),
    CONSTRAINT uk_rank_season_number UNIQUE (sport_id, season_number),
    CONSTRAINT uk_rank_season_occupied UNIQUE (occupied_sport_id),
    INDEX idx_rank_season_window (sport_id, start_at, end_at),
    CONSTRAINT fk_rank_season_sport FOREIGN KEY (sport_id) REFERENCES sports(id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_rank_season_period CHECK (start_at < end_at),
    CONSTRAINT ck_rank_season_number CHECK (season_number > 0),
    CONSTRAINT ck_rank_season_version CHECK (version > 0),
    CONSTRAINT ck_rank_season_sequence CHECK (result_sequence >= 0),
    CONSTRAINT ck_rank_season_ratio CHECK (reset_ratio = 0.50),
    CONSTRAINT ck_rank_season_status CHECK (BINARY status IN ('UPCOMING','ACTIVE','CLOSING','CLOSED','VOIDED')),
    CONSTRAINT ck_rank_season_activation CHECK (enrollment_activated_at IS NULL OR
        (enrollment_activated_at >= start_at AND enrollment_activated_at < end_at AND status <> 'UPCOMING')),
    CONSTRAINT ck_rank_season_closed CHECK
        ((status = 'CLOSED' AND closed_at IS NOT NULL) OR (status <> 'CLOSED' AND closed_at IS NULL)),
    CONSTRAINT ck_rank_season_voided CHECK
        ((status = 'VOIDED' AND voided_at IS NOT NULL AND voided_at >= end_at AND enrollment_activated_at IS NOT NULL)
            OR (status <> 'VOIDED' AND voided_at IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Preserve the reviewed proof-update restriction; this is NOT an activation writer.
-- It does not certify enrollments or prevent forged ACTIVE INSERT by an arbitrary DB author.
-- V2 lifecycle writes use this proof together with atomic enrollment and immutable command/audit evidence.
DELIMITER $$
CREATE TRIGGER tr_rank_season_activation_proof BEFORE UPDATE ON rank_seasons FOR EACH ROW
BEGIN
    IF NOT (OLD.enrollment_activated_at <=> NEW.enrollment_activated_at) AND NOT (
        OLD.status = 'UPCOMING' AND NEW.status = 'ACTIVE' AND OLD.enrollment_activated_at IS NULL
        AND NEW.enrollment_activated_at IS NOT NULL AND NEW.version = OLD.version + 1) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Enrollment activation proof is immutable outside activation';
    END IF;
END$$
DELIMITER ;

ALTER TABLE user_sport_ranks
    ADD CONSTRAINT uk_rank_identity UNIQUE (id, user_id, sport_id);

CREATE TABLE user_season_enrollments (
    id BIGINT NOT NULL AUTO_INCREMENT,
    season_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    user_sport_rank_id BIGINT NOT NULL,
    activation_version INT NOT NULL,
    initial_rating INT NOT NULL,
    initial_rank_tier VARCHAR(30) NOT NULL,
    baseline_ranked_matches INT NOT NULL,
    baseline_wins INT NOT NULL,
    baseline_losses INT NOT NULL,
    baseline_draws INT NOT NULL,
    enrollment_source VARCHAR(30) NOT NULL,
    enrolled_at DATETIME(6) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_season_enrollment_user UNIQUE (season_id, user_id),
    INDEX idx_enrollment_season_sport (season_id, sport_id),
    INDEX idx_enrollment_rank_identity (user_sport_rank_id, user_id, sport_id),
    INDEX idx_enrollment_user (user_id),
    CONSTRAINT fk_enrollment_season FOREIGN KEY (season_id, sport_id) REFERENCES rank_seasons(id, sport_id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_enrollment_rank FOREIGN KEY (user_sport_rank_id, user_id, sport_id)
        REFERENCES user_sport_ranks(id, user_id, sport_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_enrollment_user FOREIGN KEY (user_id) REFERENCES users(id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_enrollment_counters CHECK (baseline_ranked_matches >= 0 AND baseline_wins >= 0
        AND baseline_losses >= 0 AND baseline_draws >= 0 AND CAST(baseline_ranked_matches AS SIGNED) =
            CAST(baseline_wins AS SIGNED) + CAST(baseline_losses AS SIGNED) + CAST(baseline_draws AS SIGNED)),
    CONSTRAINT ck_enrollment_source CHECK
        ((BINARY enrollment_source IN ('FRESH_START','NEW_RANK') AND baseline_ranked_matches = 0)
            OR (BINARY enrollment_source = 'LEGACY_CARRY_FORWARD' AND baseline_ranked_matches > 0)),
    CONSTRAINT ck_enrollment_version CHECK (activation_version > 0),
    CONSTRAINT ck_enrollment_time CHECK (created_at = enrolled_at),
    CONSTRAINT ck_enrollment_tier CHECK (BINARY initial_rank_tier = CASE
        WHEN initial_rating < 100 THEN 'IRON' WHEN initial_rating < 200 THEN 'BRONZE'
        WHEN initial_rating < 300 THEN 'SILVER' WHEN initial_rating < 400 THEN 'GOLD'
        WHEN initial_rating < 500 THEN 'PLATINUM' WHEN initial_rating < 600 THEN 'EMERALD'
        WHEN initial_rating < 700 THEN 'DIAMOND' WHEN initial_rating < 800 THEN 'MASTER'
        WHEN initial_rating < 900 THEN 'GRANDMASTER' ELSE 'CHALLENGER' END)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

DELIMITER $$
-- Preserve baseline UPDATE immutability; V2 adds explicit DELETE protection below.
CREATE TRIGGER tr_season_enrollment_immutable BEFORE UPDATE ON user_season_enrollments FOR EACH ROW
BEGIN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Season enrollment baseline is immutable';
END$$

-- REVIEW: J7 activation inserts FRESH/LEGACY while UPCOMING then advances version/proof atomically.
-- Explicit rank creation can only insert NEW_RANK against the current ACTIVE version/proof.
CREATE TRIGGER tr_season_enrollment_insert BEFORE INSERT ON user_season_enrollments FOR EACH ROW
BEGIN
    IF NOT EXISTS (SELECT 1 FROM rank_seasons s WHERE s.id = NEW.season_id AND s.sport_id = NEW.sport_id
        AND NEW.enrolled_at >= s.start_at AND NEW.enrolled_at < s.end_at
        AND ((s.status = 'UPCOMING' AND NEW.enrollment_source IN ('FRESH_START','LEGACY_CARRY_FORWARD')
                AND NEW.activation_version = s.version + 1)
            OR (s.status = 'ACTIVE' AND NEW.enrollment_source = 'NEW_RANK'
                AND NEW.activation_version = s.version AND s.enrollment_activated_at IS NOT NULL
                AND NEW.enrolled_at >= s.enrollment_activated_at))) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Enrollment requires activation or an ACTIVE proven new rank';
    END IF;
END$$
DELIMITER ;

CREATE TABLE rank_season_lifecycle_audits (
    id BIGINT NOT NULL AUTO_INCREMENT,
    season_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    previous_status VARCHAR(30) NULL,
    new_status VARCHAR(30) NOT NULL,
    previous_version INT NOT NULL,
    new_version INT NOT NULL,
    source VARCHAR(20) NOT NULL,
    actor_user_id BIGINT NULL,
    occurred_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_lifecycle_audit_transition UNIQUE (season_id, new_status),
    INDEX idx_lifecycle_audit_season_sport (season_id, sport_id),
    INDEX idx_lifecycle_audit_actor (actor_user_id),
    CONSTRAINT fk_lifecycle_audit_season FOREIGN KEY (season_id, sport_id) REFERENCES rank_seasons(id, sport_id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_lifecycle_audit_actor FOREIGN KEY (actor_user_id) REFERENCES users(id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_lifecycle_audit_source CHECK
        ((BINARY source = 'MANUAL' AND actor_user_id IS NOT NULL AND actor_user_id > 0)
            OR (BINARY source = 'SCHEDULER' AND actor_user_id IS NULL AND previous_status IS NOT NULL)),
    CONSTRAINT ck_lifecycle_audit_transition CHECK
        ((previous_status IS NULL AND BINARY new_status = 'UPCOMING' AND previous_version = 0 AND new_version = 1)
            OR (previous_status IS NOT NULL AND previous_version > 0
                AND new_version = CAST(previous_version AS SIGNED) + 1
                AND ((BINARY previous_status = 'UPCOMING' AND BINARY new_status = 'ACTIVE')
                    OR (BINARY previous_status = 'ACTIVE' AND BINARY new_status = 'CLOSING'))))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

DELIMITER $$
CREATE TRIGGER tr_lifecycle_audit_immutable BEFORE UPDATE ON rank_season_lifecycle_audits FOR EACH ROW
BEGIN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Season lifecycle audit is immutable';
END$$
DELIMITER ;

CREATE TABLE season_workflow_commands (
    id BIGINT NOT NULL AUTO_INCREMENT,
    command_id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    operation VARCHAR(30) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    command_fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    actor_user_id BIGINT NOT NULL,
    season_id BIGINT NOT NULL,
    expected_version BIGINT NOT NULL,
    resulting_version BIGINT NOT NULL,
    receipt_json JSON NOT NULL,
    occurred_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_season_workflow_commands_command (command_id),
    UNIQUE KEY uk_season_command_version (season_id,resulting_version),
    CONSTRAINT fk_season_workflow_commands_actor FOREIGN KEY (actor_user_id) REFERENCES users(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_season_workflow_commands_season FOREIGN KEY (season_id) REFERENCES rank_seasons(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_season_workflow_commands_operation CHECK (operation IN ('CREATE','ACTIVATE','CLOSE')),
    CONSTRAINT ck_season_workflow_commands_digest CHECK (REGEXP_LIKE(command_fingerprint,'^[0-9A-F]{64}$','c')),
    CONSTRAINT ck_season_workflow_commands_uuid CHECK (REGEXP_LIKE(command_id,'^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$','c')),
    CONSTRAINT ck_season_workflow_commands_version CHECK (expected_version >= 0 AND expected_version < 9223372036854775807 AND resulting_version=expected_version+1),
    CONSTRAINT ck_season_workflow_commands_receipt CHECK (JSON_TYPE(receipt_json)='OBJECT')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

DELIMITER $$
CREATE TRIGGER tr_v2_enrollment_no_delete BEFORE DELETE ON user_season_enrollments FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Retained enrollment baseline'; END$$
CREATE TRIGGER tr_v2_lifecycle_no_delete BEFORE DELETE ON rank_season_lifecycle_audits FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Retained lifecycle audit'; END$$
CREATE TRIGGER tr_season_commands_no_update BEFORE UPDATE ON season_workflow_commands FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Immutable workflow evidence'; END$$
CREATE TRIGGER tr_season_commands_no_delete BEFORE DELETE ON season_workflow_commands FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Retained workflow evidence'; END$$
DELIMITER ;

-- Existing same-unit coordinator/evidence metadata only; no new Match command or Elo/reset implementation.
-- Preserve NULL legacy provenance; lifecycle still rejects unverified Match evidence.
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
