-- Portable Membership V5. Runtime selection is guarded by the active development profile.
-- Exclusive V1-V4 -> V5 membership-only lineage, using flyway_schema_history.
-- Do NOT combine with the old V5-V11 ranking draft lineage; see ROLLOUT.md.
-- MySQL 8.0.46, utf8mb4_0900_ai_ci. No backfill, user/Rank/Season/roster mutation.
CREATE TABLE team_members (
    id BIGINT NOT NULL AUTO_INCREMENT,
    team_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    team_role VARCHAR(50) NOT NULL,
    status VARCHAR(30) NOT NULL,
    invited_by_user_id BIGINT NOT NULL,
    invited_at DATETIME(6) NOT NULL,
    accepted_by_user_id BIGINT NULL,
    accepted_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_team_member_user UNIQUE (team_id, user_id),
    CONSTRAINT uk_team_member_identity UNIQUE (id, team_id, user_id),
    INDEX idx_team_member_user (user_id),
    INDEX idx_team_member_inviter (invited_by_user_id),
    INDEX idx_team_member_acceptor (accepted_by_user_id),
    CONSTRAINT fk_team_member_team FOREIGN KEY (team_id) REFERENCES teams(id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_team_member_user FOREIGN KEY (user_id) REFERENCES users(id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_team_member_inviter FOREIGN KEY (invited_by_user_id) REFERENCES users(id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_team_member_acceptor FOREIGN KEY (accepted_by_user_id) REFERENCES users(id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_team_member_labels CHECK
        (CHAR_LENGTH(TRIM(team_role)) > 0 AND CHAR_LENGTH(TRIM(status)) > 0),
    CONSTRAINT ck_team_member_acceptance CHECK
        ((accepted_by_user_id IS NULL AND accepted_at IS NULL)
            OR (accepted_by_user_id IS NOT NULL AND accepted_at IS NOT NULL
                AND accepted_by_user_id = user_id AND accepted_at >= invited_at)),
    CONSTRAINT ck_team_member_active_proof CHECK
        (BINARY status <> 'ACTIVE' OR (accepted_by_user_id IS NOT NULL AND accepted_at IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE team_members
    ADD COLUMN invitation_generation BIGINT NOT NULL,
    ADD COLUMN version BIGINT NOT NULL,
    ADD CONSTRAINT ck_membership_generation CHECK (invitation_generation > 0 AND version >= invitation_generation),
    ADD CONSTRAINT ck_membership_status CHECK
        (BINARY status IN ('INVITED','ACTIVE','DECLINED','CANCELLED','LEFT','REMOVED')),
    ADD CONSTRAINT ck_membership_state_acceptance CHECK
        ((BINARY status IN ('INVITED','DECLINED','CANCELLED') AND accepted_at IS NULL AND accepted_by_user_id IS NULL)
            OR (BINARY status IN ('ACTIVE','LEFT','REMOVED') AND accepted_at IS NOT NULL AND accepted_by_user_id IS NOT NULL));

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

CREATE TRIGGER tr_membership_audit_no_update BEFORE UPDATE ON team_membership_audits FOR EACH ROW
BEGIN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Membership audit is append only';
END$$
CREATE TRIGGER tr_membership_audit_no_delete BEFORE DELETE ON team_membership_audits FOR EACH ROW
BEGIN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Membership audit must be retained';
END$$
DELIMITER ;

-- Bounded metadata bridge: runtime must NOT receive TRIGGER privilege merely to inspect it.
-- Definer is the restricted migration identity; retain its TRIGGER/SELECT privileges.
CREATE SQL SECURITY DEFINER VIEW team_membership_schema_triggers AS
SELECT t.TRIGGER_NAME AS TRIGGER_NAME,t.EVENT_OBJECT_TABLE AS EVENT_OBJECT_TABLE,
    t.ACTION_TIMING AS ACTION_TIMING,t.EVENT_MANIPULATION AS EVENT_MANIPULATION,
    t.ACTION_STATEMENT AS ACTION_STATEMENT
FROM information_schema.TRIGGERS AS t
WHERE t.TRIGGER_SCHEMA = DATABASE()
    AND t.EVENT_OBJECT_TABLE IN ('team_members','team_membership_audits');
