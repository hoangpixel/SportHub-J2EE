-- CURRENT V1-V9 REPLACEMENT LINEAGE ONLY. V10 CANDIDATE / NOT RUNTIME APPROVAL.
-- No results, scheduling, Rank or Elo writes. One existing Match system.
ALTER TABLE tournament_official_entries ADD CONSTRAINT uk_start_official_scope UNIQUE (tournament_team_id,tournament_id);
ALTER TABLE tournament_rounds ADD CONSTRAINT uk_start_round_scope UNIQUE (id,tournament_id,round_number);
ALTER TABLE matches ADD CONSTRAINT uk_start_match_scope UNIQUE (id,tournament_id,round_id,match_number);
CREATE TABLE tournament_starts (
    tournament_id BIGINT NOT NULL,
    command_id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    actor_user_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    season_id BIGINT NOT NULL,
    expected_version BIGINT NOT NULL,
    resulting_version BIGINT NOT NULL,
    structure_version BIGINT NOT NULL,
    protocol VARCHAR(30) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    algorithm VARCHAR(50) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    generation_fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    options_json JSON NOT NULL,
    capture_state VARCHAR(12) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    entrant_count INT NOT NULL,
    group_count INT NOT NULL,
    round_count INT NOT NULL,
    fixture_count INT NOT NULL,
    qualifier_count INT NOT NULL,
    started_at DATETIME(6) NOT NULL,
    PRIMARY KEY (tournament_id),
    UNIQUE KEY uk_start_command (command_id),
    UNIQUE KEY uk_start_receipt_scope (tournament_id,command_id),
    CONSTRAINT fk_start_binding FOREIGN KEY (tournament_id,season_id,sport_id) REFERENCES tournament_season_bindings(tournament_id,season_id,sport_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_start_actor FOREIGN KEY (actor_user_id) REFERENCES users(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_start_command CHECK (REGEXP_LIKE(command_id,'^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$','c')),
    CONSTRAINT ck_start_digests CHECK (REGEXP_LIKE(request_fingerprint,'^[0-9A-F]{64}$','c') AND REGEXP_LIKE(generation_fingerprint,'^[0-9A-F]{64}$','c')),
    CONSTRAINT ck_start_shape CHECK (protocol='TOURNAMENT_START_V2' AND algorithm='COMPETITION_V1' AND structure_version=1 AND expected_version>0 AND expected_version<9223372036854775807 AND resulting_version=expected_version+1 AND capture_state IN ('BUILDING','FROZEN') AND entrant_count>=3 AND entrant_count<=32 AND group_count>=0 AND round_count>0 AND fixture_count>0 AND qualifier_count>=0 AND JSON_TYPE(options_json)='OBJECT')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE tournament_start_receipts (
    tournament_id BIGINT NOT NULL,
    command_id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    receipt_json JSON NOT NULL,
    PRIMARY KEY (tournament_id),
    UNIQUE KEY uk_start_original_receipt (command_id),
    CONSTRAINT fk_start_receipt FOREIGN KEY (tournament_id,command_id) REFERENCES tournament_starts(tournament_id,command_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_start_receipt_json CHECK (JSON_TYPE(receipt_json)='OBJECT')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE tournament_start_entrants (
    tournament_id BIGINT NOT NULL,
    entry_id BIGINT NOT NULL,
    seed_number INT NOT NULL,
    draw_lot INT NOT NULL,
    roster_fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    materialization_command_id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (tournament_id,entry_id),
    UNIQUE KEY uk_start_draw_lot (tournament_id,draw_lot),
    CONSTRAINT fk_start_entrant_header FOREIGN KEY (tournament_id) REFERENCES tournament_starts(tournament_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_start_entrant_official FOREIGN KEY (entry_id,tournament_id) REFERENCES tournament_official_entries(tournament_team_id,tournament_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_start_materialization FOREIGN KEY (materialization_command_id) REFERENCES tournament_materialization_receipts(command_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_start_entrant_seed CHECK (seed_number>=0 AND draw_lot>0 AND REGEXP_LIKE(roster_fingerprint,'^[0-9A-F]{64}$','c'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE tournament_start_groups (
    tournament_id BIGINT NOT NULL,
    group_number INT NOT NULL,
    name VARCHAR(30) NOT NULL,
    PRIMARY KEY (tournament_id,group_number),
    UNIQUE KEY uk_start_group_name (tournament_id,name),
    CONSTRAINT fk_start_group_header FOREIGN KEY (tournament_id) REFERENCES tournament_starts(tournament_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_start_group_number CHECK (group_number>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE tournament_start_group_members (
    tournament_id BIGINT NOT NULL,
    group_number INT NOT NULL,
    entry_id BIGINT NOT NULL,
    PRIMARY KEY (tournament_id,group_number,entry_id),
    UNIQUE KEY uk_start_group_entrant (tournament_id,entry_id),
    CONSTRAINT fk_start_group_member FOREIGN KEY (tournament_id,group_number) REFERENCES tournament_start_groups(tournament_id,group_number) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_start_group_entry FOREIGN KEY (tournament_id,entry_id) REFERENCES tournament_start_entrants(tournament_id,entry_id) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE tournament_start_rounds (
    tournament_id BIGINT NOT NULL,
    round_number INT NOT NULL,
    round_id BIGINT NOT NULL,
    PRIMARY KEY (tournament_id,round_number),
    UNIQUE KEY uk_start_round_id (round_id),
    UNIQUE KEY uk_start_round_mapping (tournament_id,round_number,round_id),
    CONSTRAINT fk_start_round_header FOREIGN KEY (tournament_id) REFERENCES tournament_starts(tournament_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_start_round FOREIGN KEY (round_id,tournament_id,round_number) REFERENCES tournament_rounds(id,tournament_id,round_number) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_start_round_number CHECK (round_number>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE tournament_start_fixtures (
    tournament_id BIGINT NOT NULL,
    fixture_number INT NOT NULL,
    round_number INT NOT NULL,
    round_id BIGINT NOT NULL,
    match_number INT NOT NULL,
    match_id BIGINT NOT NULL,
    group_number INT NULL,
    stage VARCHAR(12) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    third_place BOOLEAN NOT NULL,
    PRIMARY KEY (tournament_id,fixture_number),
    UNIQUE KEY uk_start_fixture_match (match_id),
    UNIQUE KEY uk_start_fixture_order (tournament_id,round_number,match_number),
    UNIQUE KEY uk_start_fixture_reference (tournament_id,fixture_number,round_number),
    CONSTRAINT fk_start_fixture_round FOREIGN KEY (tournament_id,round_number,round_id) REFERENCES tournament_start_rounds(tournament_id,round_number,round_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_start_fixture_match FOREIGN KEY (match_id,tournament_id,round_id,match_number) REFERENCES matches(id,tournament_id,round_id,match_number) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_start_fixture_group FOREIGN KEY (tournament_id,group_number) REFERENCES tournament_start_groups(tournament_id,group_number) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_start_fixture_stage CHECK (fixture_number>0 AND match_number>0 AND third_place IN (0,1) AND ((stage='GROUP' AND group_number IS NOT NULL AND third_place=0) OR (stage='KNOCKOUT' AND group_number IS NULL)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE tournament_start_qualifiers (
    tournament_id BIGINT NOT NULL,
    qualifier_number INT NOT NULL,
    kind VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    group_number INT NULL,
    placement INT NULL,
    algorithm_slot INT NULL,
    PRIMARY KEY (tournament_id,qualifier_number),
    UNIQUE KEY uk_start_qualifier_algorithm (tournament_id,algorithm_slot),
    UNIQUE KEY uk_start_qualifier_place (tournament_id,group_number,placement),
    CONSTRAINT fk_start_qualifier_header FOREIGN KEY (tournament_id) REFERENCES tournament_starts(tournament_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_start_qualifier_group FOREIGN KEY (tournament_id,group_number) REFERENCES tournament_start_groups(tournament_id,group_number) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_start_qualifier CHECK (qualifier_number>0 AND ((kind='GROUP_PLACE' AND group_number IS NOT NULL AND placement>0 AND algorithm_slot IS NULL) OR (kind='ALGORITHM_SLOT' AND group_number IS NULL AND placement IS NULL AND algorithm_slot>0)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE tournament_start_sources (
    tournament_id BIGINT NOT NULL,
    fixture_number INT NOT NULL,
    round_number INT NOT NULL,
    slot VARCHAR(5) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    kind VARCHAR(15) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    entry_id BIGINT NULL,
    source_fixture INT NULL,
    source_round INT NULL,
    qualifier_number INT NULL,
    PRIMARY KEY (tournament_id,fixture_number,slot),
    UNIQUE KEY uk_start_qualifier_destination (tournament_id,qualifier_number),
    UNIQUE KEY uk_start_outcome_destination (tournament_id,source_fixture,kind),
    CONSTRAINT fk_start_source_target FOREIGN KEY (tournament_id,fixture_number,round_number) REFERENCES tournament_start_fixtures(tournament_id,fixture_number,round_number) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_start_source_entry FOREIGN KEY (tournament_id,entry_id) REFERENCES tournament_start_entrants(tournament_id,entry_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_start_source_fixture FOREIGN KEY (tournament_id,source_fixture,source_round) REFERENCES tournament_start_fixtures(tournament_id,fixture_number,round_number) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_start_source_qualifier FOREIGN KEY (tournament_id,qualifier_number) REFERENCES tournament_start_qualifiers(tournament_id,qualifier_number) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_start_source_slot CHECK (slot IN ('TEAM1','TEAM2')),
    CONSTRAINT ck_start_source_kind CHECK ((kind='Entrant' AND entry_id IS NOT NULL AND source_fixture IS NULL AND source_round IS NULL AND qualifier_number IS NULL) OR (kind IN ('Winner','Loser') AND entry_id IS NULL AND source_fixture IS NOT NULL AND source_round IS NOT NULL AND source_round<round_number AND qualifier_number IS NULL) OR (kind='Qualification' AND entry_id IS NULL AND source_fixture IS NULL AND source_round IS NULL AND qualifier_number IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
DELIMITER $$
CREATE TRIGGER tr_start_header_insert BEFORE INSERT ON tournament_starts FOR EACH ROW
BEGIN
IF NEW.capture_state<>'BUILDING' OR NOT EXISTS(SELECT 1 FROM tournaments t JOIN tournament_management_state v ON v.tournament_id=t.id JOIN rank_seasons s ON s.id=NEW.season_id JOIN tournament_registration_closures c ON c.tournament_id=t.id JOIN tournament_season_bindings b ON b.tournament_id=t.id WHERE t.id=NEW.tournament_id AND t.status='UPCOMING' AND t.sport_id=NEW.sport_id AND s.sport_id=NEW.sport_id AND s.status='ACTIVE' AND s.enrollment_activated_at IS NOT NULL AND v.version=NEW.expected_version AND b.registration_closed_at=c.occurred_at AND b.close_version=c.resulting_version AND NEW.started_at>=c.occurred_at AND NEW.started_at>=s.start_at AND NEW.started_at<s.end_at) OR EXISTS(SELECT 1 FROM tournament_registration_requests WHERE tournament_id=NEW.tournament_id AND status='PENDING') THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='START readiness evidence missing'; END IF;
END$$
CREATE TRIGGER tr_start_0_insert BEFORE INSERT ON tournament_start_receipts FOR EACH ROW
BEGIN
IF NOT EXISTS(SELECT 1 FROM tournament_starts WHERE tournament_id=NEW.tournament_id AND capture_state='BUILDING') THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='START snapshot is closed'; END IF;
END$$
CREATE TRIGGER tr_start_0_update BEFORE UPDATE ON tournament_start_receipts FOR EACH ROW
BEGIN
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Immutable START evidence';
END$$
CREATE TRIGGER tr_start_0_delete BEFORE DELETE ON tournament_start_receipts FOR EACH ROW
BEGIN
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Immutable START evidence';
END$$
CREATE TRIGGER tr_start_1_insert BEFORE INSERT ON tournament_start_entrants FOR EACH ROW
BEGIN
IF NOT EXISTS(SELECT 1 FROM tournament_starts WHERE tournament_id=NEW.tournament_id AND capture_state='BUILDING') THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='START snapshot is closed'; END IF;
IF NOT EXISTS(SELECT 1 FROM tournament_official_entries e JOIN tournament_approved_rosters r ON r.request_id=e.request_id WHERE e.tournament_team_id=NEW.entry_id AND e.tournament_id=NEW.tournament_id AND e.roster_fingerprint=NEW.roster_fingerprint AND e.materialization_command_id=NEW.materialization_command_id AND r.capture_state='FROZEN') THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Unverified official entrant'; END IF;
END$$
CREATE TRIGGER tr_start_1_update BEFORE UPDATE ON tournament_start_entrants FOR EACH ROW
BEGIN
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Immutable START evidence';
END$$
CREATE TRIGGER tr_start_1_delete BEFORE DELETE ON tournament_start_entrants FOR EACH ROW
BEGIN
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Immutable START evidence';
END$$
CREATE TRIGGER tr_start_2_insert BEFORE INSERT ON tournament_start_groups FOR EACH ROW
BEGIN
IF NOT EXISTS(SELECT 1 FROM tournament_starts WHERE tournament_id=NEW.tournament_id AND capture_state='BUILDING') THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='START snapshot is closed'; END IF;
END$$
CREATE TRIGGER tr_start_2_update BEFORE UPDATE ON tournament_start_groups FOR EACH ROW
BEGIN
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Immutable START evidence';
END$$
CREATE TRIGGER tr_start_2_delete BEFORE DELETE ON tournament_start_groups FOR EACH ROW
BEGIN
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Immutable START evidence';
END$$
CREATE TRIGGER tr_start_3_insert BEFORE INSERT ON tournament_start_group_members FOR EACH ROW
BEGIN
IF NOT EXISTS(SELECT 1 FROM tournament_starts WHERE tournament_id=NEW.tournament_id AND capture_state='BUILDING') THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='START snapshot is closed'; END IF;
END$$
CREATE TRIGGER tr_start_3_update BEFORE UPDATE ON tournament_start_group_members FOR EACH ROW
BEGIN
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Immutable START evidence';
END$$
CREATE TRIGGER tr_start_3_delete BEFORE DELETE ON tournament_start_group_members FOR EACH ROW
BEGIN
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Immutable START evidence';
END$$
CREATE TRIGGER tr_start_4_insert BEFORE INSERT ON tournament_start_rounds FOR EACH ROW
BEGIN
IF NOT EXISTS(SELECT 1 FROM tournament_starts WHERE tournament_id=NEW.tournament_id AND capture_state='BUILDING') THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='START snapshot is closed'; END IF;
END$$
CREATE TRIGGER tr_start_4_update BEFORE UPDATE ON tournament_start_rounds FOR EACH ROW
BEGIN
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Immutable START evidence';
END$$
CREATE TRIGGER tr_start_4_delete BEFORE DELETE ON tournament_start_rounds FOR EACH ROW
BEGIN
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Immutable START evidence';
END$$
CREATE TRIGGER tr_start_5_insert BEFORE INSERT ON tournament_start_fixtures FOR EACH ROW
BEGIN
IF NOT EXISTS(SELECT 1 FROM tournament_starts WHERE tournament_id=NEW.tournament_id AND capture_state='BUILDING') THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='START snapshot is closed'; END IF;
IF NOT EXISTS(SELECT 1 FROM matches m WHERE m.id=NEW.match_id AND m.tournament_id=NEW.tournament_id AND m.round_id=NEW.round_id AND m.match_number=NEW.match_number AND m.status='CREATED' AND m.winner_tournament_team_id IS NULL AND m.result_recorded_at IS NULL AND m.rating_processed_at IS NULL AND m.team1_score IS NULL AND m.team2_score IS NULL) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Unplayed Match identity required'; END IF;
END$$
CREATE TRIGGER tr_start_5_update BEFORE UPDATE ON tournament_start_fixtures FOR EACH ROW
BEGIN
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Immutable START evidence';
END$$
CREATE TRIGGER tr_start_5_delete BEFORE DELETE ON tournament_start_fixtures FOR EACH ROW
BEGIN
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Immutable START evidence';
END$$
CREATE TRIGGER tr_start_6_insert BEFORE INSERT ON tournament_start_qualifiers FOR EACH ROW
BEGIN
IF NOT EXISTS(SELECT 1 FROM tournament_starts WHERE tournament_id=NEW.tournament_id AND capture_state='BUILDING') THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='START snapshot is closed'; END IF;
IF NEW.kind='GROUP_PLACE' AND NEW.placement>(SELECT COUNT(*) FROM tournament_start_group_members WHERE tournament_id=NEW.tournament_id AND group_number=NEW.group_number) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Invalid group placement'; END IF;
END$$
CREATE TRIGGER tr_start_6_update BEFORE UPDATE ON tournament_start_qualifiers FOR EACH ROW
BEGIN
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Immutable START evidence';
END$$
CREATE TRIGGER tr_start_6_delete BEFORE DELETE ON tournament_start_qualifiers FOR EACH ROW
BEGIN
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Immutable START evidence';
END$$
CREATE TRIGGER tr_start_7_insert BEFORE INSERT ON tournament_start_sources FOR EACH ROW
BEGIN
IF NOT EXISTS(SELECT 1 FROM tournament_starts WHERE tournament_id=NEW.tournament_id AND capture_state='BUILDING') THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='START snapshot is closed'; END IF;
IF NEW.kind='Entrant' AND NOT EXISTS(SELECT 1 FROM tournament_start_fixtures f JOIN matches m ON m.id=f.match_id WHERE f.tournament_id=NEW.tournament_id AND f.fixture_number=NEW.fixture_number AND ((NEW.slot='TEAM1' AND m.tournament_team1_id=NEW.entry_id) OR (NEW.slot='TEAM2' AND m.tournament_team2_id=NEW.entry_id)) AND (f.stage='KNOCKOUT' OR EXISTS(SELECT 1 FROM tournament_start_group_members g WHERE g.tournament_id=f.tournament_id AND g.group_number=f.group_number AND g.entry_id=NEW.entry_id))) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Invalid initial fixture participant'; END IF;
IF NEW.kind<>'Entrant' AND EXISTS(SELECT 1 FROM tournament_start_fixtures f JOIN matches m ON m.id=f.match_id WHERE f.tournament_id=NEW.tournament_id AND f.fixture_number=NEW.fixture_number AND (f.stage='GROUP' OR (NEW.slot='TEAM1' AND m.tournament_team1_id IS NOT NULL) OR (NEW.slot='TEAM2' AND m.tournament_team2_id IS NOT NULL))) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Unresolved progression must not invent a Team'; END IF;
END$$
CREATE TRIGGER tr_start_7_update BEFORE UPDATE ON tournament_start_sources FOR EACH ROW
BEGIN
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Immutable START evidence';
END$$
CREATE TRIGGER tr_start_7_delete BEFORE DELETE ON tournament_start_sources FOR EACH ROW
BEGIN
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Immutable START evidence';
END$$
CREATE TRIGGER tr_start_header_freeze BEFORE UPDATE ON tournament_starts FOR EACH ROW
BEGIN
IF OLD.capture_state<>'BUILDING' OR NEW.capture_state<>'FROZEN' OR NOT(NEW.tournament_id<=>OLD.tournament_id) OR NOT(NEW.command_id<=>OLD.command_id) OR NOT(NEW.actor_user_id<=>OLD.actor_user_id) OR NOT(NEW.sport_id<=>OLD.sport_id) OR NOT(NEW.season_id<=>OLD.season_id) OR NOT(NEW.expected_version<=>OLD.expected_version) OR NOT(NEW.resulting_version<=>OLD.resulting_version) OR NOT(NEW.structure_version<=>OLD.structure_version) OR NOT(NEW.protocol<=>OLD.protocol) OR NOT(NEW.algorithm<=>OLD.algorithm) OR NOT(NEW.request_fingerprint<=>OLD.request_fingerprint) OR NOT(NEW.generation_fingerprint<=>OLD.generation_fingerprint) OR NOT(NEW.options_json<=>OLD.options_json) OR NOT(NEW.entrant_count<=>OLD.entrant_count) OR NOT(NEW.group_count<=>OLD.group_count) OR NOT(NEW.round_count<=>OLD.round_count) OR NOT(NEW.fixture_count<=>OLD.fixture_count) OR NOT(NEW.qualifier_count<=>OLD.qualifier_count) OR NOT(NEW.started_at<=>OLD.started_at) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Immutable START header'; END IF;
IF NEW.entrant_count<>(SELECT COUNT(*) FROM tournament_start_entrants WHERE tournament_id=NEW.tournament_id) OR NEW.group_count<>(SELECT COUNT(*) FROM tournament_start_groups WHERE tournament_id=NEW.tournament_id) OR NEW.round_count<>(SELECT COUNT(*) FROM tournament_start_rounds WHERE tournament_id=NEW.tournament_id) OR NEW.fixture_count<>(SELECT COUNT(*) FROM tournament_start_fixtures WHERE tournament_id=NEW.tournament_id) OR NEW.qualifier_count<>(SELECT COUNT(*) FROM tournament_start_qualifiers WHERE tournament_id=NEW.tournament_id) OR 2*NEW.fixture_count<>(SELECT COUNT(*) FROM tournament_start_sources WHERE tournament_id=NEW.tournament_id) OR 1<>(SELECT COUNT(*) FROM tournament_start_receipts WHERE tournament_id=NEW.tournament_id) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Incomplete START snapshot'; END IF;
IF NEW.group_count>0 AND NEW.entrant_count<>(SELECT COUNT(*) FROM tournament_start_group_members WHERE tournament_id=NEW.tournament_id) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Incomplete group allocation'; END IF;
IF NEW.qualifier_count<>(SELECT COUNT(*) FROM tournament_start_sources WHERE tournament_id=NEW.tournament_id AND kind='Qualification') THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Incomplete qualification references'; END IF;
IF EXISTS(SELECT 1 FROM tournament_start_sources s JOIN tournament_start_fixtures f ON f.tournament_id=s.tournament_id AND f.fixture_number=s.fixture_number JOIN matches m ON m.id=f.match_id WHERE s.tournament_id=NEW.tournament_id AND ((s.kind='Entrant' AND NOT((s.slot='TEAM1' AND (m.tournament_team1_id<=>s.entry_id)) OR (s.slot='TEAM2' AND (m.tournament_team2_id<=>s.entry_id)))) OR (s.kind<>'Entrant' AND ((s.slot='TEAM1' AND m.tournament_team1_id IS NOT NULL) OR (s.slot='TEAM2' AND m.tournament_team2_id IS NOT NULL))))) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Initial Match slots disagree with snapshot'; END IF;
IF EXISTS(SELECT 1 FROM tournament_start_sources s JOIN tournament_start_fixtures src ON src.tournament_id=s.tournament_id AND src.fixture_number=s.source_fixture JOIN matches m ON m.id=src.match_id JOIN tournament_start_fixtures dst ON dst.tournament_id=s.tournament_id AND dst.fixture_number=s.fixture_number WHERE s.tournament_id=NEW.tournament_id AND s.kind='Winner' AND (NOT(m.next_match_id<=>dst.match_id) OR NOT(m.next_match_slot<=>s.slot))) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Legacy winner link disagrees with progression'; END IF;

END$$
CREATE TRIGGER tr_start_header_no_delete BEFORE DELETE ON tournament_starts FOR EACH ROW
BEGIN
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Retained START evidence';
END$$
CREATE TRIGGER tr_start_tournament_status BEFORE UPDATE ON tournaments FOR EACH ROW FOLLOWS tr_v2_tournament_period
BEGIN
IF OLD.status='UPCOMING' AND NEW.status='ONGOING' AND EXISTS(SELECT 1 FROM tournament_season_bindings WHERE tournament_id=OLD.id) AND NOT EXISTS(SELECT 1 FROM tournament_starts WHERE tournament_id=OLD.id AND capture_state='FROZEN') THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Frozen START receipt required'; END IF;
END$$
CREATE TRIGGER tr_start_match_guard BEFORE UPDATE ON matches FOR EACH ROW
BEGIN
IF EXISTS(SELECT 1 FROM tournament_start_fixtures f JOIN tournament_starts s ON s.tournament_id=f.tournament_id WHERE f.match_id=OLD.id AND s.capture_state='FROZEN') AND (NOT(NEW.tournament_id<=>OLD.tournament_id) OR NOT(NEW.round_id<=>OLD.round_id) OR NOT(NEW.match_number<=>OLD.match_number) OR NOT(NEW.next_match_id<=>OLD.next_match_id) OR NOT(NEW.next_match_slot<=>OLD.next_match_slot) OR NOT(NEW.tournament_team1_id<=>OLD.tournament_team1_id) OR NOT(NEW.tournament_team2_id<=>OLD.tournament_team2_id) OR NOT(NEW.team1_score<=>OLD.team1_score) OR NOT(NEW.team2_score<=>OLD.team2_score) OR NOT(NEW.actual_start_at<=>OLD.actual_start_at) OR NOT(NEW.actual_end_at<=>OLD.actual_end_at) OR NEW.status IN ('IN_PROGRESS','COMPLETED') OR NEW.winner_tournament_team_id IS NOT NULL OR NEW.result_recorded_at IS NOT NULL OR NEW.rating_processed_at IS NOT NULL) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='START V2 result integration not approved'; END IF;
END$$
CREATE TRIGGER tr_start_match_no_delete BEFORE DELETE ON matches FOR EACH ROW
BEGIN
IF EXISTS(SELECT 1 FROM tournament_start_fixtures WHERE match_id=OLD.id) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Retained START Match'; END IF;
END$$
DELIMITER ;
