-- READY-FOR-REVIEW ONLY / NON-DEPLOYABLE: see ROSTER_CONTRACT.md, 2026-11-28.
-- NOT a runtime Flyway resource. No deployment/execution approval. Requires reviewed V1-V9.
-- OPEN: eligibility/date rules, organizer permissions, invitation lifecycle and full audit storage.
-- Technical CAPTURING/FROZEN states and ALL constraints/triggers require separate owner review.
-- MySQL 8 (enforced CHECK >= 8.0.16), InnoDB; signed BIGINT identities match actual V1.
-- DATETIME(6) stores UTC by writer/session contract; the SQL type itself does not enforce UTC.
-- No backfill, default ACTIVE membership, fake snapshot, Rank creation or legacy certification.

ALTER TABLE tournament_teams
    ADD CONSTRAINT uk_tournament_entry_identity UNIQUE (id, tournament_id, team_id);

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

-- Technical completion header, not a new tournament registration status or successful receipt.
-- Legacy entries have no header. CAPTURING must never be committed by a successful writer.
CREATE TABLE tournament_roster_submissions (
    tournament_team_id BIGINT NOT NULL,
    tournament_id BIGINT NOT NULL,
    team_id BIGINT NOT NULL,
    submitted_by_user_id BIGINT NOT NULL,
    submitted_at DATETIME(6) NOT NULL,
    expected_member_count INT NOT NULL,
    capture_state VARCHAR(20) NOT NULL,
    frozen_at DATETIME(6) NULL,
    PRIMARY KEY (tournament_team_id),
    CONSTRAINT uk_roster_submission_identity UNIQUE (tournament_team_id, tournament_id, team_id),
    INDEX idx_roster_submission_actor (submitted_by_user_id),
    CONSTRAINT fk_roster_submission_entry FOREIGN KEY (tournament_team_id, tournament_id, team_id)
        REFERENCES tournament_teams(id, tournament_id, team_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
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
        REFERENCES tournament_roster_submissions(tournament_team_id, tournament_id, team_id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_tournament_roster_membership FOREIGN KEY (team_member_id, team_id, user_id)
        REFERENCES team_members(id, team_id, user_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_tournament_roster_user FOREIGN KEY (user_id) REFERENCES users(id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_tournament_roster_tier CHECK (BINARY rank_tier_snapshot = CASE
        WHEN rating_points_snapshot < 100 THEN 'IRON' WHEN rating_points_snapshot < 200 THEN 'BRONZE'
        WHEN rating_points_snapshot < 300 THEN 'SILVER' WHEN rating_points_snapshot < 400 THEN 'GOLD'
        WHEN rating_points_snapshot < 500 THEN 'PLATINUM' WHEN rating_points_snapshot < 600 THEN 'EMERALD'
        WHEN rating_points_snapshot < 700 THEN 'DIAMOND' WHEN rating_points_snapshot < 800 THEN 'MASTER'
        WHEN rating_points_snapshot < 900 THEN 'GRANDMASTER' ELSE 'CHALLENGER' END)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- REVIEW: six narrow integrity triggers, not authentication/grant/eligibility implementations.
-- Writer must hold Sport -> Season -> User/Rank -> registration locks and validate OPEN rules.
-- Runtime must lack DELETE and DDL/TRUNCATE/TRIGGER privileges; root is not runtime evidence.
DELIMITER $$
CREATE TRIGGER tr_roster_submission_insert BEFORE INSERT ON tournament_roster_submissions FOR EACH ROW
BEGIN
    IF BINARY NEW.capture_state <> 'CAPTURING' OR NEW.frozen_at IS NOT NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Roster must begin CAPTURING';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM tournament_teams tt JOIN teams t ON t.id = tt.team_id
        JOIN tournaments tr ON tr.id = tt.tournament_id
        WHERE tt.id = NEW.tournament_team_id AND tt.tournament_id = NEW.tournament_id
            AND tt.team_id = NEW.team_id AND t.owner_user_id = NEW.submitted_by_user_id
            AND tr.is_ranked = 1 AND tr.sport_id = t.sport_id) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Ranked owner submission scope required';
    END IF;
END$$

CREATE TRIGGER tr_roster_member_insert BEFORE INSERT ON tournament_team_members FOR EACH ROW
BEGIN
    DECLARE header_state VARCHAR(20) DEFAULT NULL;
    DECLARE capture_time DATETIME(6) DEFAULT NULL;
    -- Serializes INSERT against freezing; missing header remains NULL and is rejected.
    SELECT capture_state, submitted_at INTO header_state, capture_time
        FROM tournament_roster_submissions WHERE tournament_team_id = NEW.tournament_team_id FOR UPDATE;
    IF header_state IS NULL OR BINARY header_state <> 'CAPTURING'
        OR NOT (NEW.registered_at <=> capture_time) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Roster insert requires matching open capture';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM team_members tm
        JOIN tournament_teams tt ON tt.id = NEW.tournament_team_id
        JOIN tournaments tr ON tr.id = tt.tournament_id
        JOIN teams t ON t.id = tt.team_id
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

CREATE TRIGGER tr_roster_submission_freeze BEFORE UPDATE ON tournament_roster_submissions FOR EACH ROW
BEGIN
    IF BINARY OLD.capture_state <> 'CAPTURING' OR BINARY NEW.capture_state <> 'FROZEN'
        OR NEW.frozen_at IS NULL OR NOT (NEW.frozen_at <=> OLD.submitted_at)
        OR NOT (NEW.tournament_team_id <=> OLD.tournament_team_id)
        OR NOT (NEW.tournament_id <=> OLD.tournament_id) OR NOT (NEW.team_id <=> OLD.team_id)
        OR NOT (NEW.submitted_by_user_id <=> OLD.submitted_by_user_id)
        OR NOT (NEW.submitted_at <=> OLD.submitted_at)
        OR NOT (NEW.expected_member_count <=> OLD.expected_member_count) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Only unchanged capture identity may freeze once';
    END IF;
    IF (SELECT COUNT(*) FROM tournament_team_members WHERE tournament_team_id = OLD.tournament_team_id)
        <> OLD.expected_member_count THEN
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
DELIMITER ;
