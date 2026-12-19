-- V2 REPLACEMENT CANDIDATE ONLY / READY-FOR-REVIEW / NON-DEPLOYABLE.
-- Depends on V2 V8, never old freeze-at-SUBMIT V9. No runtime inventory change.
-- Binding at Tournament CREATE in the same owning transaction. No silent reassignment.
ALTER TABLE tournaments ADD CONSTRAINT uk_v2_tournament_sport UNIQUE (id,sport_id);
ALTER TABLE teams ADD CONSTRAINT uk_v2_team_sport UNIQUE (id,sport_id);
ALTER TABLE user_season_enrollments ADD CONSTRAINT uk_v2_enrollment_identity UNIQUE (id,season_id,sport_id,user_id,user_sport_rank_id);
CREATE TABLE tournament_season_bindings (
    tournament_id BIGINT NOT NULL,
    season_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    created_by BIGINT NOT NULL,
    bound_at DATETIME(6) NOT NULL,
    registration_closed_at DATETIME(6) NULL,
    close_version BIGINT NOT NULL DEFAULT 1,
    PRIMARY KEY (tournament_id),
    UNIQUE KEY uk_v2_binding_identity (tournament_id,season_id,sport_id),
    CONSTRAINT fk_v2_binding_tournament FOREIGN KEY (tournament_id,sport_id) REFERENCES tournaments(id,sport_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_v2_binding_season FOREIGN KEY (season_id,sport_id) REFERENCES rank_seasons(id,sport_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_v2_binding_actor FOREIGN KEY (created_by) REFERENCES users(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_v2_binding_version CHECK (close_version>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE tournament_registration_requests (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tournament_id BIGINT NOT NULL,
    team_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    season_id BIGINT NOT NULL,
    is_ranked BOOLEAN NOT NULL,
    version BIGINT NOT NULL DEFAULT 1,
    nomination_version BIGINT NOT NULL DEFAULT 1,
    status VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    submitted_by BIGINT NOT NULL,
    submitted_at DATETIME(6) NOT NULL,
    reviewed_by BIGINT NULL,
    reviewed_at DATETIME(6) NULL,
    rejection_reason VARCHAR(500) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_v2_request_team (tournament_id,team_id),
    UNIQUE KEY uk_v2_request_identity (id,tournament_id,team_id,sport_id,season_id),
    CONSTRAINT fk_v2_request_binding FOREIGN KEY (tournament_id,season_id,sport_id) REFERENCES tournament_season_bindings(tournament_id,season_id,sport_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_v2_request_team FOREIGN KEY (team_id,sport_id) REFERENCES teams(id,sport_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_v2_request_submitter FOREIGN KEY (submitted_by) REFERENCES users(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_v2_request_reviewer FOREIGN KEY (reviewed_by) REFERENCES users(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_v2_request_ranked CHECK (is_ranked IN (0,1)),
    CONSTRAINT ck_v2_request_version CHECK (version>0 AND nomination_version>0 AND nomination_version<=version),
    CONSTRAINT ck_v2_request_state CHECK (
        (status='PENDING' AND reviewed_by IS NULL AND reviewed_at IS NULL AND rejection_reason IS NULL)
        OR (status='APPROVED' AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL AND reviewed_at>=submitted_at AND rejection_reason IS NULL)
        OR (status='REJECTED' AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL AND reviewed_at>=submitted_at AND rejection_reason IS NOT NULL AND CHAR_LENGTH(TRIM(rejection_reason)) BETWEEN 1 AND 500))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE tournament_registration_nominations (
    request_id BIGINT NOT NULL,
    nomination_version BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    nominated_by BIGINT NOT NULL,
    nominated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (request_id,nomination_version,user_id),
    CONSTRAINT fk_v2_nomination_request FOREIGN KEY (request_id) REFERENCES tournament_registration_requests(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_v2_nomination_user FOREIGN KEY (user_id) REFERENCES users(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_v2_nomination_actor FOREIGN KEY (nominated_by) REFERENCES users(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_v2_nomination_version CHECK (nomination_version>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE tournament_approved_rosters (
    request_id BIGINT NOT NULL,
    tournament_id BIGINT NOT NULL,
    team_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    season_id BIGINT NOT NULL,
    is_ranked BOOLEAN NOT NULL,
    nomination_version BIGINT NOT NULL,
    approval_version BIGINT NOT NULL,
    approved_by BIGINT NOT NULL,
    approved_at DATETIME(6) NOT NULL,
    member_count INT NOT NULL,
    capture_state VARCHAR(12) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    roster_fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (request_id),
    UNIQUE KEY uk_v2_frozen_identity (request_id,tournament_id,team_id,sport_id,season_id),
    CONSTRAINT fk_v2_frozen_request FOREIGN KEY (request_id,tournament_id,team_id,sport_id,season_id) REFERENCES tournament_registration_requests(id,tournament_id,team_id,sport_id,season_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_v2_frozen_actor FOREIGN KEY (approved_by) REFERENCES users(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_v2_frozen_shape CHECK (member_count>0 AND nomination_version>0 AND approval_version>nomination_version AND capture_state IN ('CAPTURING','FROZEN') AND REGEXP_LIKE(roster_fingerprint,'^[0-9A-F]{64}$','c'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE tournament_approved_players (
    request_id BIGINT NOT NULL,
    tournament_id BIGINT NOT NULL,
    team_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    season_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    membership_id BIGINT NOT NULL,
    membership_generation BIGINT NOT NULL,
    is_ranked BOOLEAN NOT NULL,
    rank_id BIGINT NULL,
    enrollment_id BIGINT NULL,
    rating_points INT NULL,
    rank_tier VARCHAR(30) NULL,
    PRIMARY KEY (request_id,user_id),
    UNIQUE KEY uk_v2_approved_player (tournament_id,user_id),
    CONSTRAINT fk_v2_player_header FOREIGN KEY (request_id,tournament_id,team_id,sport_id,season_id) REFERENCES tournament_approved_rosters(request_id,tournament_id,team_id,sport_id,season_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_v2_player_membership FOREIGN KEY (membership_id,team_id,user_id) REFERENCES team_members(id,team_id,user_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_v2_player_enrollment FOREIGN KEY (enrollment_id,season_id,sport_id,user_id,rank_id) REFERENCES user_season_enrollments(id,season_id,sport_id,user_id,user_sport_rank_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_v2_player_rank FOREIGN KEY (rank_id,user_id,sport_id) REFERENCES user_sport_ranks(id,user_id,sport_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_v2_player_generation CHECK (membership_generation>0),
    CONSTRAINT ck_v2_player_rank_mode CHECK ((is_ranked=1 AND rank_id IS NOT NULL AND enrollment_id IS NOT NULL AND rating_points IS NOT NULL AND rank_tier IS NOT NULL)
        OR (is_ranked=0 AND rank_id IS NULL AND enrollment_id IS NULL AND rating_points IS NULL AND rank_tier IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE registration_workflow_commands (
    id BIGINT NOT NULL AUTO_INCREMENT,
    command_id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    operation VARCHAR(30) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    command_fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    actor_user_id BIGINT NOT NULL,
    request_id BIGINT NOT NULL,
    expected_version BIGINT NOT NULL,
    resulting_version BIGINT NOT NULL,
    receipt_json JSON NOT NULL,
    occurred_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_registration_workflow_commands_command (command_id),
    UNIQUE KEY uk_registration_command_version (request_id,resulting_version),
    CONSTRAINT fk_registration_workflow_commands_actor FOREIGN KEY (actor_user_id) REFERENCES users(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_registration_workflow_commands_request FOREIGN KEY (request_id) REFERENCES tournament_registration_requests(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_registration_workflow_commands_operation CHECK (operation IN ('SUBMIT','AMEND','APPROVE','REJECT')),
    CONSTRAINT ck_registration_workflow_commands_digest CHECK (REGEXP_LIKE(command_fingerprint,'^[0-9A-F]{64}$','c')),
    CONSTRAINT ck_registration_workflow_commands_uuid CHECK (REGEXP_LIKE(command_id,'^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$','c')),
    CONSTRAINT ck_registration_workflow_commands_version CHECK (expected_version >= 0 AND expected_version < 9223372036854775807 AND resulting_version=expected_version+1),
    CONSTRAINT ck_registration_workflow_commands_receipt CHECK (JSON_TYPE(receipt_json)='OBJECT')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE tournament_registration_closures (
    tournament_id BIGINT NOT NULL,
    command_id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    command_fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    actor_user_id BIGINT NOT NULL,
    expected_version BIGINT NOT NULL,
    resulting_version BIGINT NOT NULL,
    receipt_json JSON NOT NULL,
    occurred_at DATETIME(6) NOT NULL,
    PRIMARY KEY (tournament_id),
    UNIQUE KEY uk_v2_closure_command (command_id),
    CONSTRAINT fk_v2_closure_binding FOREIGN KEY (tournament_id) REFERENCES tournament_season_bindings(tournament_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_v2_closure_actor FOREIGN KEY (actor_user_id) REFERENCES users(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_v2_closure_version CHECK (expected_version=1 AND resulting_version=2),
    CONSTRAINT ck_v2_closure_uuid CHECK (REGEXP_LIKE(command_id,'^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$','c')),
    CONSTRAINT ck_v2_closure_digest CHECK (REGEXP_LIKE(command_fingerprint,'^[0-9A-F]{64}$','c')),
    CONSTRAINT ck_v2_closure_receipt CHECK (JSON_TYPE(receipt_json)='OBJECT')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;


-- APPROVE-time official entry bridge. Neither numeric ID equality nor pair equality is provenance.
ALTER TABLE tournament_teams ADD CONSTRAINT uk_v2_official_identity UNIQUE (id,tournament_id,team_id);
ALTER TABLE tournament_approved_rosters ADD CONSTRAINT uk_v2_approval_snapshot UNIQUE (request_id,tournament_id,team_id,sport_id,season_id,approval_version,roster_fingerprint);
ALTER TABLE registration_workflow_commands ADD CONSTRAINT uk_v2_approval_command UNIQUE (command_id,request_id,resulting_version);
CREATE TABLE tournament_official_entries (
    request_id BIGINT NOT NULL,
    tournament_team_id BIGINT NOT NULL,
    tournament_id BIGINT NOT NULL,
    team_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    season_id BIGINT NOT NULL,
    approve_command_id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    approval_version BIGINT NOT NULL,
    roster_fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    materialization_command_id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    materialized_at DATETIME(6) NOT NULL,
    PRIMARY KEY (request_id),
    UNIQUE KEY uk_v2_official_entry (tournament_team_id),
    UNIQUE KEY uk_v2_materialization_command (materialization_command_id),
    CONSTRAINT fk_v2_official_entry FOREIGN KEY (tournament_team_id,tournament_id,team_id) REFERENCES tournament_teams(id,tournament_id,team_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_v2_official_snapshot FOREIGN KEY (request_id,tournament_id,team_id,sport_id,season_id,approval_version,roster_fingerprint) REFERENCES tournament_approved_rosters(request_id,tournament_id,team_id,sport_id,season_id,approval_version,roster_fingerprint) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_v2_official_approve FOREIGN KEY (approve_command_id,request_id,approval_version) REFERENCES registration_workflow_commands(command_id,request_id,resulting_version) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_v2_materialization_identity CHECK (materialization_command_id<>approve_command_id AND REGEXP_LIKE(materialization_command_id,'^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$','c'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE tournament_materialization_receipts (
    command_id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    protocol VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    command_fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    receipt_json JSON NOT NULL,
    PRIMARY KEY (command_id),
    CONSTRAINT fk_v2_materialization_mapping FOREIGN KEY (command_id) REFERENCES tournament_official_entries(materialization_command_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_v2_materialization_protocol CHECK (protocol='OFFICIAL_ENTRY_V1'),
    CONSTRAINT ck_v2_materialization_digest CHECK (REGEXP_LIKE(command_fingerprint,'^[0-9A-F]{64}$','c')),
    CONSTRAINT ck_v2_materialization_receipt CHECK (JSON_TYPE(receipt_json)='OBJECT')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Each command row IS the append-only typed audit and durable original receipt.
DELIMITER $$
CREATE TRIGGER tr_v2_nomination_insert BEFORE INSERT ON tournament_registration_nominations FOR EACH ROW
BEGIN
    IF NOT EXISTS(SELECT 1 FROM tournament_registration_requests r JOIN teams t ON t.id=r.team_id WHERE r.id=NEW.request_id AND r.status='PENDING'
        AND r.nomination_version=NEW.nomination_version AND t.owner_user_id=NEW.nominated_by) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Current pending nomination and owner required';
    END IF;
END$$
CREATE TRIGGER tr_v2_roster_insert BEFORE INSERT ON tournament_approved_rosters FOR EACH ROW
BEGIN
    IF NEW.capture_state<>'CAPTURING' OR NOT EXISTS(SELECT 1 FROM tournament_registration_requests r WHERE r.id=NEW.request_id AND r.status='PENDING'
        AND r.version+1=NEW.approval_version AND r.nomination_version=NEW.nomination_version AND r.is_ranked=NEW.is_ranked AND NEW.approved_at>=r.submitted_at) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Approval capture requires current pending evidence';
    END IF;
END$$
CREATE TRIGGER tr_v2_nominations_no_update BEFORE UPDATE ON tournament_registration_nominations FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Immutable workflow evidence'; END$$
CREATE TRIGGER tr_v2_nominations_no_delete BEFORE DELETE ON tournament_registration_nominations FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Retained workflow evidence'; END$$
CREATE TRIGGER tr_v2_players_no_update BEFORE UPDATE ON tournament_approved_players FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Immutable workflow evidence'; END$$
CREATE TRIGGER tr_v2_players_no_delete BEFORE DELETE ON tournament_approved_players FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Retained workflow evidence'; END$$
CREATE TRIGGER tr_registration_commands_no_update BEFORE UPDATE ON registration_workflow_commands FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Immutable workflow evidence'; END$$
CREATE TRIGGER tr_registration_commands_no_delete BEFORE DELETE ON registration_workflow_commands FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Retained workflow evidence'; END$$
CREATE TRIGGER tr_v2_request_review BEFORE UPDATE ON tournament_registration_requests FOR EACH ROW
BEGIN
    IF OLD.id<>NEW.id OR OLD.status<>'PENDING' OR NEW.version<>OLD.version+1 OR NOT(OLD.submitted_by<=>NEW.submitted_by) OR NOT(OLD.submitted_at<=>NEW.submitted_at)
        OR NOT(OLD.tournament_id<=>NEW.tournament_id) OR NOT(OLD.team_id<=>NEW.team_id) OR NOT(OLD.sport_id<=>NEW.sport_id) OR NOT(OLD.season_id<=>NEW.season_id) OR OLD.is_ranked<>NEW.is_ranked THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Immutable registration identity or stale transition';
    END IF;
    IF NEW.status='APPROVED' AND NOT EXISTS(SELECT 1 FROM tournament_approved_rosters h WHERE h.request_id=NEW.id AND h.capture_state='FROZEN'
        AND h.approval_version=NEW.version AND h.nomination_version=NEW.nomination_version AND h.approved_by=NEW.reviewed_by AND h.approved_at=NEW.reviewed_at) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Approved request requires final frozen evidence';
    END IF;
    IF NEW.status='PENDING' AND NEW.nomination_version<>NEW.version THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Amendment revision required'; END IF;
    IF NEW.status<>'PENDING' AND NEW.nomination_version<>OLD.nomination_version THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Review cannot rewrite nominations'; END IF;
END$$
CREATE TRIGGER tr_v2_roster_freeze BEFORE UPDATE ON tournament_approved_rosters FOR EACH ROW
BEGIN
    IF OLD.capture_state<>'CAPTURING' OR NEW.capture_state<>'FROZEN' OR NOT(OLD.request_id<=>NEW.request_id) OR OLD.tournament_id<>NEW.tournament_id OR OLD.team_id<>NEW.team_id
        OR OLD.sport_id<>NEW.sport_id OR OLD.season_id<>NEW.season_id OR OLD.is_ranked<>NEW.is_ranked OR OLD.nomination_version<>NEW.nomination_version OR OLD.approval_version<>NEW.approval_version
        OR OLD.approved_by<>NEW.approved_by OR NOT(OLD.approved_at<=>NEW.approved_at) OR OLD.member_count<>NEW.member_count OR BINARY OLD.roster_fingerprint<>BINARY NEW.roster_fingerprint
        OR (SELECT COUNT(*) FROM tournament_approved_players WHERE request_id=OLD.request_id)<>OLD.member_count
        OR (SELECT COUNT(*) FROM tournament_registration_nominations WHERE request_id=OLD.request_id AND nomination_version=OLD.nomination_version)<>OLD.member_count THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Complete unchanged approval snapshot required';
    END IF;
END$$
CREATE TRIGGER tr_v2_player_insert BEFORE INSERT ON tournament_approved_players FOR EACH ROW
BEGIN
    DECLARE state_value VARCHAR(12);
    DECLARE capture_time DATETIME(6);
    DECLARE ranked_value BOOLEAN;
    SELECT capture_state,approved_at,is_ranked INTO state_value,capture_time,ranked_value FROM tournament_approved_rosters WHERE request_id=NEW.request_id FOR UPDATE;
    IF state_value IS NULL OR state_value<>'CAPTURING' OR ranked_value<>NEW.is_ranked OR NOT EXISTS
        (SELECT 1 FROM team_members m WHERE m.id=NEW.membership_id AND m.team_id=NEW.team_id AND m.user_id=NEW.user_id
            AND BINARY m.status='ACTIVE' AND m.invitation_generation=NEW.membership_generation AND m.accepted_by_user_id=NEW.user_id AND m.accepted_at<=capture_time) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Approval requires current accepted membership generation';
    END IF;
    IF NOT EXISTS(SELECT 1 FROM tournament_registration_nominations n JOIN tournament_approved_rosters h ON h.request_id=n.request_id
        WHERE n.request_id=NEW.request_id AND n.user_id=NEW.user_id AND n.nomination_version=h.nomination_version) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Frozen player must be nominated';
    END IF;
    IF NEW.is_ranked=1 AND NOT EXISTS (SELECT 1 FROM user_sport_ranks r JOIN user_season_enrollments e ON e.user_sport_rank_id=r.id
        WHERE r.id=NEW.rank_id AND r.user_id=NEW.user_id AND r.sport_id=NEW.sport_id AND e.id=NEW.enrollment_id AND e.season_id=NEW.season_id
        AND r.rating_points=NEW.rating_points AND BINARY r.rank_tier=BINARY NEW.rank_tier) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Approval Rank and enrollment provenance mismatch';
    END IF;
END$$
CREATE TRIGGER tr_v2_binding_identity BEFORE UPDATE ON tournament_season_bindings FOR EACH ROW
BEGIN
    IF OLD.tournament_id<>NEW.tournament_id OR OLD.season_id<>NEW.season_id OR OLD.sport_id<>NEW.sport_id OR OLD.created_by<>NEW.created_by OR NOT(OLD.bound_at<=>NEW.bound_at)
        OR OLD.registration_closed_at IS NOT NULL OR NEW.registration_closed_at IS NULL OR NEW.close_version<>OLD.close_version+1 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Binding is immutable; registration closes once';
    END IF;
END$$
CREATE TRIGGER tr_v2_binding_no_delete BEFORE DELETE ON tournament_season_bindings FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Workflow evidence retained'; END$$
CREATE TRIGGER tr_v2_request_no_delete BEFORE DELETE ON tournament_registration_requests FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Workflow evidence retained'; END$$
CREATE TRIGGER tr_v2_roster_no_delete BEFORE DELETE ON tournament_approved_rosters FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Workflow evidence retained'; END$$
CREATE TRIGGER tr_v2_season_period_immutable BEFORE UPDATE ON rank_seasons FOR EACH ROW
FOLLOWS tr_rank_season_activation_proof
BEGIN
    IF OLD.sport_id<>NEW.sport_id OR NOT(OLD.start_at<=>NEW.start_at) OR NOT(OLD.end_at<=>NEW.end_at) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Season identity and interval are immutable in V2';
    END IF;
    IF OLD.status='ACTIVE' AND NEW.status='CLOSING' AND EXISTS(SELECT 1 FROM tournament_season_bindings b JOIN tournaments t ON t.id=b.tournament_id
        WHERE b.season_id=OLD.id AND t.status NOT IN ('COMPLETED','CANCELLED')) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Associated Tournament still requires this Season';
    END IF;
END$$
CREATE TRIGGER tr_v2_tournament_period BEFORE UPDATE ON tournaments FOR EACH ROW
BEGIN
    IF EXISTS(SELECT 1 FROM tournament_season_bindings b JOIN rank_seasons s ON s.id=b.season_id
        WHERE b.tournament_id=OLD.id AND (NEW.sport_id<>b.sport_id OR NEW.start_date IS NULL OR NEW.end_date IS NULL
            OR CAST(NEW.start_date AS DATETIME)<s.start_at OR DATE_ADD(CAST(NEW.end_date AS DATETIME),INTERVAL 1 DAY)>s.end_at)) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Tournament must remain inside its immutable Season';
    END IF;
END$$
CREATE TRIGGER tr_v2_binding_insert BEFORE INSERT ON tournament_season_bindings FOR EACH ROW
BEGIN
    IF NEW.close_version<>1 OR NEW.registration_closed_at IS NOT NULL OR NOT EXISTS
        (SELECT 1 FROM tournaments t JOIN rank_seasons s ON s.id=NEW.season_id AND s.sport_id=t.sport_id
        WHERE t.id=NEW.tournament_id AND t.sport_id=NEW.sport_id AND t.created_by=NEW.created_by AND s.status='ACTIVE'
            AND s.enrollment_activated_at IS NOT NULL AND CAST(t.start_date AS DATETIME)>=s.start_at
            AND DATE_ADD(CAST(t.end_date AS DATETIME),INTERVAL 1 DAY)<=s.end_at) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Verified active Season must fully cover Tournament';
    END IF;
END$$
CREATE TRIGGER tr_v2_request_insert BEFORE INSERT ON tournament_registration_requests FOR EACH ROW
BEGIN
    IF NEW.status<>'PENDING' OR NEW.version<>1 OR NEW.nomination_version<>1 OR NOT EXISTS
        (SELECT 1 FROM tournaments t JOIN teams team ON team.id=NEW.team_id AND team.sport_id=t.sport_id
        WHERE t.id=NEW.tournament_id AND t.is_ranked=NEW.is_ranked AND team.owner_user_id=NEW.submitted_by) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Submission must be an owner pending nomination';
    END IF;
END$$
CREATE TRIGGER tr_v2_closure_no_update BEFORE UPDATE ON tournament_registration_closures FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Immutable closure receipt'; END$$
CREATE TRIGGER tr_v2_closure_no_delete BEFORE DELETE ON tournament_registration_closures FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Retained closure receipt'; END$$
DELIMITER ;
-- Application transaction additionally enforces date coverage, exact nominee set/digest, capacity and complete audit before commit.

DELIMITER $$
CREATE TRIGGER tr_v2_official_insert BEFORE INSERT ON tournament_official_entries FOR EACH ROW
BEGIN
    IF NOT EXISTS(SELECT 1 FROM tournament_registration_requests r
        JOIN tournament_approved_rosters h ON h.request_id=r.id
        JOIN registration_workflow_commands a ON a.request_id=r.id AND a.command_id=NEW.approve_command_id
        JOIN tournament_teams e ON e.id=NEW.tournament_team_id
        JOIN tournament_season_bindings b ON b.tournament_id=r.tournament_id
        WHERE r.id=NEW.request_id AND r.status='APPROVED' AND r.version=NEW.approval_version
        AND r.tournament_id=NEW.tournament_id AND r.team_id=NEW.team_id AND r.sport_id=NEW.sport_id AND r.season_id=NEW.season_id
        AND h.capture_state='FROZEN' AND h.approval_version=r.version AND h.roster_fingerprint=NEW.roster_fingerprint
        AND a.operation='APPROVE' AND a.resulting_version=r.version AND a.actor_user_id=r.reviewed_by AND a.occurred_at=r.reviewed_at
        AND e.tournament_id=r.tournament_id AND e.team_id=r.team_id AND BINARY e.registration_status='APPROVED'
        AND e.registered_at=h.approved_at AND NEW.materialized_at=h.approved_at
        AND b.season_id=r.season_id AND b.sport_id=r.sport_id) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Exact approved frozen entry evidence required';
    END IF;
END$$
CREATE TRIGGER tr_v2_official_no_update BEFORE UPDATE ON tournament_official_entries FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Official mapping immutable'; END$$
CREATE TRIGGER tr_v2_official_no_delete BEFORE DELETE ON tournament_official_entries FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Official mapping retained'; END$$
CREATE TRIGGER tr_v2_materialization_insert BEFORE INSERT ON tournament_materialization_receipts FOR EACH ROW
BEGIN
    IF NEW.protocol<>'OFFICIAL_ENTRY_V1' OR NOT EXISTS(SELECT 1 FROM tournament_official_entries m
        WHERE m.materialization_command_id=NEW.command_id
        AND JSON_UNQUOTE(JSON_EXTRACT(NEW.receipt_json,'$.protocol'))=NEW.protocol
        AND JSON_UNQUOTE(JSON_EXTRACT(NEW.receipt_json,'$.commandId'))=NEW.command_id
        AND JSON_UNQUOTE(JSON_EXTRACT(NEW.receipt_json,'$.approveCommandId'))=m.approve_command_id
        AND JSON_UNQUOTE(JSON_EXTRACT(NEW.receipt_json,'$.requestId'))=CAST(m.request_id AS CHAR)
        AND JSON_UNQUOTE(JSON_EXTRACT(NEW.receipt_json,'$.tournamentTeamId'))=CAST(m.tournament_team_id AS CHAR)
        AND JSON_UNQUOTE(JSON_EXTRACT(NEW.receipt_json,'$.rosterFingerprint'))=m.roster_fingerprint
        AND JSON_UNQUOTE(JSON_EXTRACT(NEW.receipt_json,'$.fingerprint'))=NEW.command_fingerprint) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Exact materialization receipt required';
    END IF;
END$$
CREATE TRIGGER tr_v2_materialization_no_update BEFORE UPDATE ON tournament_materialization_receipts FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Materialization receipt immutable'; END$$
CREATE TRIGGER tr_v2_materialization_no_delete BEFORE DELETE ON tournament_materialization_receipts FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Materialization receipt retained'; END$$
CREATE TRIGGER tr_v2_canonical_identity BEFORE UPDATE ON tournament_teams FOR EACH ROW
BEGIN
    IF EXISTS(SELECT 1 FROM tournament_official_entries WHERE tournament_team_id=OLD.id)
        AND (OLD.id<>NEW.id OR OLD.tournament_id<>NEW.tournament_id OR OLD.team_id<>NEW.team_id
            OR NOT(OLD.registration_status<=>NEW.registration_status) OR NOT(OLD.registered_at<=>NEW.registered_at)) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Mapped canonical identity immutable';
    END IF;
END$$
CREATE TRIGGER tr_v2_canonical_no_delete BEFORE DELETE ON tournament_teams FOR EACH ROW
BEGIN
    IF EXISTS(SELECT 1 FROM tournament_official_entries WHERE tournament_team_id=OLD.id) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Mapped canonical entry retained';
    END IF;
END$$
DELIMITER ;
