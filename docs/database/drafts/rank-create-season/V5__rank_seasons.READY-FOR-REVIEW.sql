-- READY-FOR-REVIEW SOURCE ONLY: NOT APPROVED/APPLIED. Owner review required before promotion.
-- NOT a runtime Flyway resource. Requires approved V1 -> V2 -> pinned V3 -> pinned V4 baseline.
-- MySQL >= 8.0.16 (enforced CHECK) / InnoDB / existing V1 collation.
-- UTC DATETIME(6) is an application/session contract, not enforced by the DATETIME type.
-- No data changes, activation, backfill or reset. DELIMITER is parsed by Flyway MySQL, not JDBC SQL.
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

-- REVIEW: proof changes only with the genuine J7 UPCOMING -> ACTIVE activation transaction.
-- That writer must first capture all enrollment baselines; this trigger is not an activation writer.
-- As in .NET, this does not prove baseline completeness or forbid an INSERT with forged ACTIVE state.
-- J7 must validate transitions/provenance and use the shared Sport -> Season -> Rank transaction.
-- No DELETE trigger: referenced Season deletion is restricted by V6 FK; unreferenced deletion
-- is controlled by writer/API/DB privileges, not claimed to be blocked by this script.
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
