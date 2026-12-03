-- V9 REGISTRATION STORAGE CANDIDATE / READY-FOR-REVIEW / NON-DEPLOYABLE.
-- Proposed current lineage: reviewed V1-V7 + V8 Season compatibility, then this V9.
-- Outside runtime Flyway. No grants, backfill, Membership ALTER or lifecycle activation.
-- Preserve legacy entry versions as NULL. Existing Membership V5 may be populated.
-- DATETIME(6) is UTC by verified writer/JDBC contract, not by the SQL type itself.
-- DDL may implicitly commit; on partial failure STOP without retry/repair/cleanup.
ALTER TABLE tournament_teams
    ADD COLUMN registration_version BIGINT NULL,
    ADD CONSTRAINT ck_registration_version CHECK (registration_version IS NULL OR registration_version > 0),
    ADD CONSTRAINT uk_tournament_entry_identity UNIQUE (id, tournament_id, team_id);
ALTER TABLE teams ADD CONSTRAINT uk_team_sport_identity UNIQUE (id, sport_id);
ALTER TABLE tournaments ADD CONSTRAINT uk_tournament_sport_identity UNIQUE (id, sport_id);

CREATE TABLE tournament_roster_submissions (
    tournament_team_id BIGINT NOT NULL,
    tournament_id BIGINT NOT NULL,
    team_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    submitted_by_user_id BIGINT NOT NULL,
    submitted_at DATETIME(6) NOT NULL,
    expected_member_count INT NOT NULL,
    capture_state VARCHAR(20) NOT NULL,
    frozen_at DATETIME(6) NULL,
    PRIMARY KEY (tournament_team_id),
    CONSTRAINT uk_roster_submission_identity UNIQUE (tournament_team_id, tournament_id, team_id),
    INDEX idx_roster_submission_actor (submitted_by_user_id),
    INDEX idx_roster_submission_team_sport (team_id, sport_id),
    INDEX idx_roster_submission_tournament_sport (tournament_id, sport_id),
    CONSTRAINT fk_roster_submission_entry FOREIGN KEY (tournament_team_id, tournament_id, team_id)
        REFERENCES tournament_teams(id, tournament_id, team_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_roster_submission_team_sport FOREIGN KEY (team_id, sport_id)
        REFERENCES teams(id, sport_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_roster_submission_tournament_sport FOREIGN KEY (tournament_id, sport_id)
        REFERENCES tournaments(id, sport_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_roster_submission_actor FOREIGN KEY (submitted_by_user_id) REFERENCES users(id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_roster_submission_count CHECK (expected_member_count > 0),
    CONSTRAINT ck_roster_submission_state CHECK
        ((BINARY capture_state = 'CAPTURING' AND frozen_at IS NULL)
            OR (BINARY capture_state = 'FROZEN' AND frozen_at IS NOT NULL AND frozen_at = submitted_at))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE tournament_team_members (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tournament_team_id BIGINT NOT NULL,
    tournament_id BIGINT NOT NULL,
    team_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    team_member_id BIGINT NOT NULL,
    membership_generation BIGINT NOT NULL,
    rating_points_snapshot INT NOT NULL,
    rank_tier_snapshot VARCHAR(30) NOT NULL,
    registered_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_tournament_roster_entry_user UNIQUE (tournament_team_id, user_id),
    CONSTRAINT uk_tournament_roster_user UNIQUE (tournament_id, user_id),
    INDEX idx_tournament_roster_header (tournament_team_id, tournament_id, team_id),
    INDEX idx_tournament_roster_membership (team_member_id, team_id, user_id),
    INDEX idx_tournament_roster_user (user_id),
    CONSTRAINT fk_tournament_roster_header FOREIGN KEY (tournament_team_id, tournament_id, team_id)
        REFERENCES tournament_roster_submissions(tournament_team_id, tournament_id, team_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_tournament_roster_membership FOREIGN KEY (team_member_id, team_id, user_id)
        REFERENCES team_members(id, team_id, user_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_tournament_roster_user FOREIGN KEY (user_id) REFERENCES users(id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_roster_membership_generation CHECK (membership_generation > 0),
    CONSTRAINT ck_tournament_roster_tier CHECK (BINARY rank_tier_snapshot = CASE
        WHEN rating_points_snapshot < 100 THEN 'IRON' WHEN rating_points_snapshot < 200 THEN 'BRONZE'
        WHEN rating_points_snapshot < 300 THEN 'SILVER' WHEN rating_points_snapshot < 400 THEN 'GOLD'
        WHEN rating_points_snapshot < 500 THEN 'PLATINUM' WHEN rating_points_snapshot < 600 THEN 'EMERALD'
        WHEN rating_points_snapshot < 700 THEN 'DIAMOND' WHEN rating_points_snapshot < 800 THEN 'MASTER'
        WHEN rating_points_snapshot < 900 THEN 'GRANDMASTER' ELSE 'CHALLENGER' END)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Command identity/digest and original audit receipt ID live once in this durable stream.
-- Header/entry are linked by the immutable composite FK; no duplicate header hash protocol.
CREATE TABLE tournament_registration_audits (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tournament_team_id BIGINT NOT NULL,
    tournament_id BIGINT NOT NULL,
    team_id BIGINT NOT NULL,
    actor_user_id BIGINT NOT NULL,
    event VARCHAR(20) NOT NULL,
    command_id VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    command_fingerprint VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    expected_version BIGINT NOT NULL,
    new_version BIGINT NOT NULL,
    previous_status VARCHAR(30) NULL,
    new_status VARCHAR(30) NOT NULL,
    occurred_at DATETIME(6) NOT NULL,
    reason VARCHAR(500) NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_registration_audit_command UNIQUE (command_id),
    CONSTRAINT uk_registration_audit_version UNIQUE (tournament_team_id, new_version),
    INDEX idx_registration_audit_entry (tournament_team_id, tournament_id, team_id),
    INDEX idx_registration_audit_tournament_time (tournament_id, occurred_at),
    INDEX idx_registration_audit_actor (actor_user_id),
    CONSTRAINT fk_registration_audit_entry FOREIGN KEY (tournament_team_id, tournament_id, team_id)
        REFERENCES tournament_roster_submissions(tournament_team_id, tournament_id, team_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_registration_audit_actor FOREIGN KEY (actor_user_id) REFERENCES users(id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_registration_audit_command CHECK (CHAR_LENGTH(TRIM(command_id)) > 0
        AND REGEXP_LIKE(command_fingerprint, '^[0-9A-F]{64}$', 'c')),
    CONSTRAINT ck_registration_audit_version CHECK (expected_version >= 0 AND new_version > 0
        AND expected_version < 9223372036854775807 AND new_version = expected_version + 1),
    CONSTRAINT ck_registration_audit_event CHECK
        ((BINARY event = 'SUBMIT' AND previous_status IS NULL AND BINARY new_status = 'PENDING'
                AND expected_version = 0 AND new_version = 1)
            OR (BINARY event = 'APPROVE' AND previous_status IS NOT NULL AND BINARY previous_status = 'PENDING'
                AND BINARY new_status = 'APPROVED' AND expected_version = 1 AND new_version = 2)),
    CONSTRAINT ck_registration_audit_reason CHECK (reason IS NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Database guards complement, never replace, Sport-first writer locks and evidence validation.
DELIMITER $$
CREATE TRIGGER tr_roster_submission_insert BEFORE INSERT ON tournament_roster_submissions FOR EACH ROW
BEGIN
    IF BINARY NEW.capture_state <> 'CAPTURING' OR NEW.frozen_at IS NOT NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Roster must begin CAPTURING';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM tournament_teams tt JOIN teams t ON t.id = tt.team_id
        JOIN tournaments tr ON tr.id = tt.tournament_id
        WHERE tt.id = NEW.tournament_team_id AND tt.tournament_id = NEW.tournament_id
            AND tt.team_id = NEW.team_id AND tt.registration_version = 1 AND BINARY tt.registration_status = 'PENDING'
            AND tt.registered_at = NEW.submitted_at AND t.owner_user_id = NEW.submitted_by_user_id
            AND tr.is_ranked = 1 AND tr.sport_id = NEW.sport_id AND t.sport_id = NEW.sport_id) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Trusted pending ranked owner submission required';
    END IF;
END$$

CREATE TRIGGER tr_roster_member_insert BEFORE INSERT ON tournament_team_members FOR EACH ROW
BEGIN
    DECLARE header_state VARCHAR(20) DEFAULT NULL;
    DECLARE capture_time DATETIME(6) DEFAULT NULL;
    SELECT capture_state, submitted_at INTO header_state, capture_time
        FROM tournament_roster_submissions WHERE tournament_team_id = NEW.tournament_team_id FOR UPDATE;
    IF header_state IS NULL OR BINARY header_state <> 'CAPTURING' OR NOT (NEW.registered_at <=> capture_time) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Roster insert requires matching open capture';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM team_members tm
        JOIN tournament_teams tt ON tt.id = NEW.tournament_team_id
        JOIN tournaments tr ON tr.id = tt.tournament_id JOIN teams t ON t.id = tt.team_id
        JOIN user_sport_ranks r ON r.user_id = tm.user_id AND r.sport_id = tr.sport_id
        WHERE tm.id = NEW.team_member_id AND tm.team_id = NEW.team_id AND tm.user_id = NEW.user_id
            AND tt.team_id = NEW.team_id AND tt.tournament_id = NEW.tournament_id
            AND tr.is_ranked = 1 AND tr.sport_id = t.sport_id
            AND BINARY tm.status = 'ACTIVE' AND tm.accepted_by_user_id = tm.user_id
            AND tm.accepted_at IS NOT NULL AND tm.accepted_at <= NEW.registered_at
            AND r.rating_points = NEW.rating_points_snapshot AND BINARY r.rank_tier = BINARY NEW.rank_tier_snapshot) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Accepted membership and existing matching Rank required';
    END IF;
END$$

CREATE TRIGGER tr_roster_generation_insert BEFORE INSERT ON tournament_team_members FOR EACH ROW
FOLLOWS tr_roster_member_insert
BEGIN
    IF NOT EXISTS (SELECT 1 FROM team_members m WHERE m.id = NEW.team_member_id
        AND m.team_id = NEW.team_id AND m.user_id = NEW.user_id
        AND m.invitation_generation = NEW.membership_generation AND BINARY m.status = 'ACTIVE') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Snapshot requires current accepted invitation generation';
    END IF;
END$$

CREATE TRIGGER tr_roster_submission_freeze BEFORE UPDATE ON tournament_roster_submissions FOR EACH ROW
BEGIN
    IF BINARY OLD.capture_state <> 'CAPTURING' OR BINARY NEW.capture_state <> 'FROZEN'
        OR NEW.frozen_at IS NULL OR NOT (NEW.frozen_at <=> OLD.submitted_at)
        OR NOT (NEW.tournament_team_id <=> OLD.tournament_team_id)
        OR NOT (NEW.tournament_id <=> OLD.tournament_id) OR NOT (NEW.team_id <=> OLD.team_id)
        OR NOT (NEW.sport_id <=> OLD.sport_id) OR NOT (NEW.submitted_by_user_id <=> OLD.submitted_by_user_id)
        OR NOT (NEW.submitted_at <=> OLD.submitted_at) OR NOT (NEW.expected_member_count <=> OLD.expected_member_count) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Only unchanged capture identity may freeze once';
    END IF;
    IF (SELECT COUNT(*) FROM tournament_team_members WHERE tournament_team_id = OLD.tournament_team_id) <> OLD.expected_member_count THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Complete roster count required before freeze';
    END IF;
END$$

CREATE TRIGGER tr_roster_submission_no_delete BEFORE DELETE ON tournament_roster_submissions FOR EACH ROW
BEGIN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Roster submission is retained';
END$$
CREATE TRIGGER tr_roster_member_no_update BEFORE UPDATE ON tournament_team_members FOR EACH ROW
BEGIN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Tournament roster snapshot is immutable';
END$$
CREATE TRIGGER tr_roster_member_no_delete BEFORE DELETE ON tournament_team_members FOR EACH ROW
BEGIN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Tournament roster snapshot is retained';
END$$
CREATE TRIGGER tr_registration_audit_no_update BEFORE UPDATE ON tournament_registration_audits FOR EACH ROW
BEGIN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Registration audit is append only';
END$$
CREATE TRIGGER tr_registration_audit_no_delete BEFORE DELETE ON tournament_registration_audits FOR EACH ROW
BEGIN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Registration audit is retained';
END$$
DELIMITER ;
