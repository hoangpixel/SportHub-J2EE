-- Reviewed Tournament management V6. Runtime V1-V5 bytes are unchanged.
-- Runtime lineage: V1-V5 Membership -> V6 Tournament metadata/audits.
-- No matches/rounds/rosters/Rank/Season objects or backfill of existing tournaments.
CREATE TABLE tournament_management_state (
    tournament_id BIGINT NOT NULL PRIMARY KEY,
    version BIGINT NOT NULL,
    four_team_mode VARCHAR(20) NOT NULL,
    twelve_team_mode VARCHAR(20) NOT NULL,
    has_final BOOLEAN NOT NULL,
    has_third_place BOOLEAN NOT NULL,
    tie_breaker VARCHAR(20) NOT NULL,
    cancellation_reason VARCHAR(500) NULL,
    CONSTRAINT fk_tournament_management_state FOREIGN KEY (tournament_id) REFERENCES tournaments(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_tournament_management_version CHECK (version > 0),
    CONSTRAINT ck_tournament_management_flags CHECK (has_final IN (0,1) AND has_third_place IN (0,1)),
    CONSTRAINT ck_tournament_management_state_reason CHECK (cancellation_reason IS NULL OR CHAR_LENGTH(TRIM(cancellation_reason))>0),
    CONSTRAINT ck_tournament_management_four CHECK (BINARY four_team_mode IN ('RoundRobin','Knockout')),
    CONSTRAINT ck_tournament_management_twelve CHECK (BINARY twelve_team_mode IN ('ThreeGroups','FourGroups')),
    CONSTRAINT ck_tournament_management_tie CHECK (BINARY tie_breaker IN ('H2hFirst','GdFirst'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE tournament_management_commands (
    command_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    actor_user_id BIGINT NOT NULL,
    operation VARCHAR(10) NOT NULL,
    fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    expected_version BIGINT NOT NULL,
    resulting_version BIGINT NOT NULL,
    reason VARCHAR(500) NULL,
    occurred_at DATETIME(6) NOT NULL,
    receipt_json JSON NOT NULL,
    CONSTRAINT uk_tournament_management_version UNIQUE (tournament_id,resulting_version),
    CONSTRAINT fk_tournament_management_command FOREIGN KEY (tournament_id) REFERENCES tournaments(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_tournament_management_actor FOREIGN KEY (actor_user_id) REFERENCES users(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_tournament_management_operation CHECK (BINARY operation IN ('CREATE','UPDATE','CANCEL')),
    CONSTRAINT ck_tournament_management_command_version CHECK (expected_version >= 0 AND expected_version < 9223372036854775807 AND resulting_version > 0 AND resulting_version=expected_version+1),
    CONSTRAINT ck_tournament_management_identity CHECK (REGEXP_LIKE(command_id,'^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$','c') AND REGEXP_LIKE(fingerprint,'^[0-9a-f]{64}$','c')),
    CONSTRAINT ck_tournament_management_receipt CHECK (JSON_TYPE(receipt_json)='OBJECT'),
    CONSTRAINT ck_tournament_management_initial CHECK ((BINARY operation='CREATE' AND expected_version=0) OR (BINARY operation IN ('UPDATE','CANCEL') AND expected_version>0)),
    CONSTRAINT ck_tournament_management_reason CHECK (BINARY operation <> 'CANCEL' OR (reason IS NOT NULL AND CHAR_LENGTH(TRIM(reason))>0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
DELIMITER $$
CREATE TRIGGER tr_tournament_management_audit_no_update BEFORE UPDATE ON tournament_management_commands FOR EACH ROW
BEGIN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Tournament management commands are immutable';
END$$
CREATE TRIGGER tr_tournament_management_audit_no_delete BEFORE DELETE ON tournament_management_commands FOR EACH ROW
BEGIN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Tournament management commands must be retained';
END$$
DELIMITER ;
