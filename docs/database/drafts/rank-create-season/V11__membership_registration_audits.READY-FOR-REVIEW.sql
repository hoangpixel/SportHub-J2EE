-- READY-FOR-REVIEW / NON-DEPLOYABLE, J7I.3.1, 2026-11-28. NOT for execution.
-- Additive extension of the eventual reviewed V10. V1-V10 source bytes remain unchanged.
-- No grants, legacy certification, data backfill, Rank creation or runtime wiring.
-- MySQL 8/InnoDB; signed BIGINT identity/version, UTC DATETIME(6) by writer/session contract.
-- Command/event labels below are storage proposals; REST/canonical command encoding not finalized.
-- Apply only before any V10 writer runs; refuse populated membership/capture tables.
-- Migration uses a narrowly named precondition procedure; requires reviewed CREATE ROUTINE/EXECUTE
-- and routine removal permissions. On failure preserve partial DDL/history, STOP; no blind rerun.
DELIMITER $$
CREATE PROCEDURE sporthub_v11_require_empty_capture()
BEGIN
    IF EXISTS (SELECT 1 FROM team_members) OR EXISTS (SELECT 1 FROM tournament_roster_submissions)
        OR EXISTS (SELECT 1 FROM tournament_team_members) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'V11 requires unused V10 capture tables; no backfill approved';
    END IF;
END$$
DELIMITER ;
CALL sporthub_v11_require_empty_capture();
DROP PROCEDURE sporthub_v11_require_empty_capture;

ALTER TABLE team_members
    ADD COLUMN invitation_generation BIGINT NOT NULL,
    ADD COLUMN version BIGINT NOT NULL,
    ADD CONSTRAINT ck_membership_generation CHECK (invitation_generation > 0 AND version >= invitation_generation),
    ADD CONSTRAINT ck_membership_status CHECK
        (BINARY status IN ('INVITED','ACTIVE','DECLINED','CANCELLED','LEFT','REMOVED')),
    ADD CONSTRAINT ck_membership_state_acceptance CHECK
        ((BINARY status IN ('INVITED','DECLINED','CANCELLED') AND accepted_at IS NULL AND accepted_by_user_id IS NULL)
            OR (BINARY status IN ('ACTIVE','LEFT','REMOVED') AND accepted_at IS NOT NULL AND accepted_by_user_id IS NOT NULL));

-- NULL is deliberate quarantine for existing legacy entries, not an initial version/receipt.
ALTER TABLE tournament_teams
    ADD COLUMN registration_version BIGINT NULL,
    ADD CONSTRAINT ck_registration_version CHECK (registration_version IS NULL OR registration_version > 0);

-- Referenced alternate keys use exact real V1 signed BIGINT parent types.
ALTER TABLE teams ADD CONSTRAINT uk_team_sport_identity UNIQUE (id, sport_id);
ALTER TABLE tournaments ADD CONSTRAINT uk_tournament_sport_identity UNIQUE (id, sport_id);
ALTER TABLE tournament_roster_submissions
    ADD COLUMN sport_id BIGINT NOT NULL,
    ADD INDEX idx_roster_submission_team_sport (team_id, sport_id),
    ADD INDEX idx_roster_submission_tournament_sport (tournament_id, sport_id),
    ADD CONSTRAINT fk_roster_submission_team_sport FOREIGN KEY (team_id, sport_id)
        REFERENCES teams(id, sport_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    ADD CONSTRAINT fk_roster_submission_tournament_sport FOREIGN KEY (tournament_id, sport_id)
        REFERENCES tournaments(id, sport_id) ON UPDATE RESTRICT ON DELETE RESTRICT;

-- Historical generation retained even after current membership is re-invited. No FK to mutable
-- current generation. V10 immutable snapshot triggers remain intact; no snapshot UPDATE/backfill.
ALTER TABLE tournament_team_members
    ADD COLUMN membership_generation BIGINT NOT NULL,
    ADD CONSTRAINT ck_roster_membership_generation CHECK (membership_generation > 0);

CREATE TABLE team_membership_audits (
    id BIGINT NOT NULL AUTO_INCREMENT,
    team_member_id BIGINT NOT NULL,
    team_id BIGINT NOT NULL,
    subject_user_id BIGINT NOT NULL,
    actor_user_id BIGINT NOT NULL,
    event VARCHAR(20) NOT NULL,
    command_id VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    command_fingerprint VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    previous_generation BIGINT NOT NULL,
    new_generation BIGINT NOT NULL,
    expected_version BIGINT NOT NULL,
    new_version BIGINT NOT NULL,
    previous_status VARCHAR(30) NULL,
    new_status VARCHAR(30) NOT NULL,
    invited_by_user_id BIGINT NOT NULL,
    invited_at DATETIME(6) NOT NULL,
    accepted_by_user_id BIGINT NULL,
    accepted_at DATETIME(6) NULL,
    occurred_at DATETIME(6) NOT NULL,
    reason VARCHAR(500) NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_membership_audit_command UNIQUE (command_id),
    CONSTRAINT uk_membership_audit_version UNIQUE (team_member_id, new_version),
    INDEX idx_membership_audit_identity (team_member_id, team_id, subject_user_id),
    INDEX idx_membership_audit_team_time (team_id, occurred_at),
    INDEX idx_membership_audit_actor (actor_user_id),
    INDEX idx_membership_audit_subject (subject_user_id),
    INDEX idx_membership_audit_inviter (invited_by_user_id),
    INDEX idx_membership_audit_acceptor (accepted_by_user_id),
    CONSTRAINT fk_membership_audit_identity FOREIGN KEY (team_member_id, team_id, subject_user_id)
        REFERENCES team_members(id, team_id, user_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_membership_audit_actor FOREIGN KEY (actor_user_id) REFERENCES users(id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_membership_audit_inviter FOREIGN KEY (invited_by_user_id) REFERENCES users(id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_membership_audit_acceptor FOREIGN KEY (accepted_by_user_id) REFERENCES users(id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_membership_audit_command CHECK (CHAR_LENGTH(TRIM(command_id)) > 0
        AND REGEXP_LIKE(command_fingerprint, '^[0-9A-F]{64}$', 'c')),
    CONSTRAINT ck_membership_audit_version CHECK (expected_version >= 0 AND new_version > 0
        AND expected_version < 9223372036854775807 AND new_version = expected_version + 1
        AND previous_generation >= 0 AND new_generation > 0),
    CONSTRAINT ck_membership_audit_transition CHECK
        ((BINARY event = 'INVITE' AND previous_status IS NULL AND BINARY new_status = 'INVITED'
            AND expected_version = 0 AND previous_generation = 0 AND new_generation = 1)
        OR (BINARY event = 'REINVITE' AND previous_status IS NOT NULL
            AND BINARY previous_status IN ('DECLINED','CANCELLED','LEFT','REMOVED') AND BINARY new_status = 'INVITED'
            AND expected_version > 0 AND previous_generation > 0 AND previous_generation < 9223372036854775807
            AND new_generation = previous_generation + 1)
        OR (expected_version > 0 AND previous_status IS NOT NULL AND previous_generation > 0
            AND new_generation = previous_generation
            AND ((BINARY event = 'ACCEPT' AND BINARY previous_status = 'INVITED' AND BINARY new_status = 'ACTIVE')
                OR (BINARY event = 'DECLINE' AND BINARY previous_status = 'INVITED' AND BINARY new_status = 'DECLINED')
                OR (BINARY event = 'CANCEL' AND BINARY previous_status = 'INVITED' AND BINARY new_status = 'CANCELLED')
                OR (BINARY event = 'LEAVE' AND BINARY previous_status = 'ACTIVE' AND BINARY new_status = 'LEFT')
                OR (BINARY event = 'REMOVE' AND BINARY previous_status = 'ACTIVE' AND BINARY new_status = 'REMOVED')))),
    CONSTRAINT ck_membership_audit_acceptance CHECK
        ((BINARY new_status IN ('INVITED','DECLINED','CANCELLED') AND accepted_at IS NULL AND accepted_by_user_id IS NULL)
            OR (BINARY new_status IN ('ACTIVE','LEFT','REMOVED') AND accepted_at IS NOT NULL
                AND accepted_by_user_id IS NOT NULL AND accepted_by_user_id = subject_user_id
                AND accepted_at >= invited_at AND accepted_at <= occurred_at)),
    CONSTRAINT ck_membership_audit_time CHECK (occurred_at >= invited_at),
    CONSTRAINT ck_membership_audit_reason CHECK (reason IS NULL OR CHAR_LENGTH(TRIM(reason)) > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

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
        REFERENCES tournament_roster_submissions(tournament_team_id, tournament_id, team_id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_registration_audit_actor FOREIGN KEY (actor_user_id) REFERENCES users(id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_registration_audit_command CHECK (CHAR_LENGTH(TRIM(command_id)) > 0
        AND REGEXP_LIKE(command_fingerprint, '^[0-9A-F]{64}$', 'c')),
    CONSTRAINT ck_registration_audit_version CHECK (expected_version >= 0 AND new_version > 0
        AND expected_version < 9223372036854775807 AND new_version = expected_version + 1),
    -- Status tokens for withdrawal/DQ are not finalized here. Writer contract must define them.
    CONSTRAINT ck_registration_audit_event CHECK
        ((BINARY event = 'SUBMIT' AND previous_status IS NULL AND BINARY new_status = 'PENDING' AND expected_version = 0)
            OR (BINARY event IN ('APPROVE','WITHDRAW','DISQUALIFY') AND expected_version > 0
                AND previous_status IS NOT NULL AND CHAR_LENGTH(TRIM(previous_status)) > 0
                AND CHAR_LENGTH(TRIM(new_status)) > 0 AND BINARY previous_status <> BINARY new_status)),
    CONSTRAINT ck_registration_audit_reason CHECK (reason IS NULL OR CHAR_LENGTH(TRIM(reason)) > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

DELIMITER $$
CREATE TRIGGER tr_membership_initial BEFORE INSERT ON team_members FOR EACH ROW
BEGIN
    IF NEW.invitation_generation <> 1 OR NEW.version <> 1 OR BINARY NEW.status <> 'INVITED'
        OR NEW.accepted_at IS NOT NULL OR NEW.accepted_by_user_id IS NOT NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Membership begins with unaccepted invitation generation one';
    END IF;
END$$

CREATE TRIGGER tr_membership_transition BEFORE UPDATE ON team_members FOR EACH ROW
BEGIN
    IF NOT (NEW.id <=> OLD.id) OR NOT (NEW.team_id <=> OLD.team_id) OR NOT (NEW.user_id <=> OLD.user_id)
        OR NOT (NEW.team_role <=> OLD.team_role) OR OLD.version = 9223372036854775807
        OR NEW.version <> OLD.version + 1 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Membership identity fixed; exactly one version advance required';
    END IF;
    IF BINARY OLD.status IN ('DECLINED','CANCELLED','LEFT','REMOVED') AND BINARY NEW.status = 'INVITED' THEN
        IF OLD.invitation_generation = 9223372036854775807
            OR NEW.invitation_generation <> OLD.invitation_generation + 1
            OR NEW.invited_at < OLD.invited_at OR NEW.accepted_at IS NOT NULL OR NEW.accepted_by_user_id IS NOT NULL THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Reinvite requires fresh generation and cleared acceptance';
        END IF;
    ELSE
        IF NEW.invitation_generation <> OLD.invitation_generation
            OR NOT (NEW.invited_by_user_id <=> OLD.invited_by_user_id) OR NOT (NEW.invited_at <=> OLD.invited_at)
            OR NOT ((BINARY OLD.status = 'INVITED' AND BINARY NEW.status IN ('ACTIVE','DECLINED','CANCELLED'))
                OR (BINARY OLD.status = 'ACTIVE' AND BINARY NEW.status IN ('LEFT','REMOVED'))) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Unsupported membership transition or stale generation';
        END IF;
        IF BINARY OLD.status = 'ACTIVE' AND (NOT (NEW.accepted_at <=> OLD.accepted_at)
            OR NOT (NEW.accepted_by_user_id <=> OLD.accepted_by_user_id)) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Retain acceptance evidence on leave or removal';
        END IF;
    END IF;
    -- Cannot authenticate actor/expectedVersion from a row image; real writer must compare command
    -- generation/version under locks before mutation and persist its audit in the same transaction.
END$$

CREATE TRIGGER tr_membership_no_delete BEFORE DELETE ON team_members FOR EACH ROW
BEGIN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Membership identity and history must be retained';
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

CREATE TRIGGER tr_membership_audit_no_update BEFORE UPDATE ON team_membership_audits FOR EACH ROW
BEGIN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Membership audit is append only';
END$$
CREATE TRIGGER tr_membership_audit_no_delete BEFORE DELETE ON team_membership_audits FOR EACH ROW
BEGIN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Membership audit must be retained';
END$$
CREATE TRIGGER tr_registration_audit_no_update BEFORE UPDATE ON tournament_registration_audits FOR EACH ROW
BEGIN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Registration audit is append only';
END$$
CREATE TRIGGER tr_registration_audit_no_delete BEFORE DELETE ON tournament_registration_audits FOR EACH ROW
BEGIN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Registration audit must be retained';
END$$
DELIMITER ;

-- Runtime privilege acceptance must exclude inappropriate DROP, ALTER and TRIGGER privileges,
-- as well as DELETE on retained tables. MySQL TRUNCATE requires DROP and bypasses DELETE triggers.
-- Audit INSERT rights do not prove authenticity/atomicity. Writers remain unimplemented.
-- Sport protection: header's dual RESTRICT FKs pin both parents even while CAPTURING. V10's
-- immutable identity/delete protections remain in force. Parent/header insert races must be
-- verified using actual MySQL and the approved Sport-level writer locking; not claimed PASS here.
