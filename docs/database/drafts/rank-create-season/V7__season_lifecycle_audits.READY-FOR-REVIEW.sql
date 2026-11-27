-- READY-FOR-REVIEW ONLY. Not runtime Flyway; requires V1 -> V2 -> V3 -> V4 -> V5 -> V6.
-- MySQL 8.0.16+ / InnoDB / UTC DATETIME(6). No backfill, activation or lifecycle writer.
-- REVIEW: append-only UPDATE trigger; runtime must have SELECT/INSERT but no UPDATE/DELETE.
-- Outbound FKs do not prevent deleting receipts. Privilege acceptance requires a non-root runtime.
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
