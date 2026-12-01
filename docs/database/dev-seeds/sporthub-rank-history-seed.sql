-- SportHub SHFIXRH1: synthetic READ-ONLY UI/REST fixtures, NOT lifecycle/E2E proof.
-- Only sporthub_hoang_rank_history_dev / sporthub_hoang_rank_only_dev are accepted.
-- Backup first. Run in a fresh Workbench SQL tab with no pending transaction, WITHOUT --force.
-- Never disable FK checks. No application migration is executed by these scripts.
-- Helper/manifest DDL is development-only and implicitly commits; fixture DML is transactional.
SET @rh_guard_sql=IF(DATABASE() IN ('sporthub_hoang_rank_history_dev','sporthub_hoang_rank_only_dev') AND COALESCE(@sporthub_fixture_confirm,'')='SHFIXRH1_DEV_ONLY' AND @@foreign_key_checks=1,
  'DO 0','SELECT CAST(''REFUSING FIXTURE SQL: select an allowed DEV database, confirm SHFIXRH1_DEV_ONLY, keep FK checks enabled'' AS JSON)');
PREPARE rh_guard FROM @rh_guard_sql;
EXECUTE rh_guard;
DEALLOCATE PREPARE rh_guard;
DELIMITER $$

DROP PROCEDURE IF EXISTS sh_rh_schema$$
CREATE PROCEDURE sh_rh_schema(OUT p_history_ready BOOLEAN)
BEGIN
  DECLARE v_missing INT DEFAULT 0;
  IF DATABASE() NOT IN ('sporthub_hoang_rank_history_dev','sporthub_hoang_rank_only_dev') OR DATABASE() IS NULL
      OR COALESCE(@sporthub_fixture_confirm,'') <> 'SHFIXRH1_DEV_ONLY' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Select an explicitly allowed test database and set @sporthub_fixture_confirm=SHFIXRH1_DEV_ONLY.';
  END IF;
  IF @@foreign_key_checks <> 1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='FOREIGN_KEY_CHECKS must remain enabled.'; END IF;
  SELECT COUNT(*) INTO v_missing FROM (
    SELECT 'users' table_name,'id' column_name
    UNION ALL SELECT 'users' table_name,'username' column_name
    UNION ALL SELECT 'users' table_name,'email' column_name
    UNION ALL SELECT 'users' table_name,'password_hash' column_name
    UNION ALL SELECT 'users' table_name,'status' column_name
    UNION ALL SELECT 'roles' table_name,'id' column_name
    UNION ALL SELECT 'roles' table_name,'name' column_name
    UNION ALL SELECT 'user_profiles' table_name,'id' column_name
    UNION ALL SELECT 'user_profiles' table_name,'user_id' column_name
    UNION ALL SELECT 'user_profiles' table_name,'full_name' column_name
    UNION ALL SELECT 'user_profiles' table_name,'avatar_url' column_name
    UNION ALL SELECT 'user_roles' table_name,'user_id' column_name
    UNION ALL SELECT 'user_roles' table_name,'role_id' column_name
    UNION ALL SELECT 'sports' table_name,'id' column_name
    UNION ALL SELECT 'sports' table_name,'name' column_name
    UNION ALL SELECT 'sports' table_name,'description' column_name
    UNION ALL SELECT 'sports' table_name,'status' column_name
    UNION ALL SELECT 'sports' table_name,'default_match_duration_minutes' column_name
    UNION ALL SELECT 'sports' table_name,'created_at' column_name
    UNION ALL SELECT 'user_sport_ranks' table_name,'id' column_name
    UNION ALL SELECT 'user_sport_ranks' table_name,'user_id' column_name
    UNION ALL SELECT 'user_sport_ranks' table_name,'sport_id' column_name
    UNION ALL SELECT 'user_sport_ranks' table_name,'rating_points' column_name
    UNION ALL SELECT 'user_sport_ranks' table_name,'rank_tier' column_name
    UNION ALL SELECT 'user_sport_ranks' table_name,'ranked_matches' column_name
    UNION ALL SELECT 'user_sport_ranks' table_name,'wins' column_name
    UNION ALL SELECT 'user_sport_ranks' table_name,'losses' column_name
    UNION ALL SELECT 'user_sport_ranks' table_name,'draws' column_name
    UNION ALL SELECT 'user_sport_ranks' table_name,'created_at' column_name
    UNION ALL SELECT 'user_sport_ranks' table_name,'updated_at' column_name
  ) expected LEFT JOIN information_schema.columns c ON c.table_schema=DATABASE() AND c.table_name=expected.table_name AND c.column_name=expected.column_name WHERE c.column_name IS NULL;
  IF v_missing<>0 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Missing Rank/auth columns. Inspect current Entity/schema; no migration was run.'; END IF;
  SELECT COUNT(*) INTO v_missing FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN ('users','roles','user_profiles','user_roles','sports','user_sport_ranks') AND engine='InnoDB';
  IF v_missing<>6 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='All fixture tables must use InnoDB.'; END IF;
  SELECT COUNT(*) INTO v_missing FROM (
    SELECT 'user_profiles' table_name,'user_id' column_name,'users' parent_name
    UNION ALL SELECT 'user_roles' table_name,'user_id' column_name,'users' parent_name
    UNION ALL SELECT 'user_roles' table_name,'role_id' column_name,'roles' parent_name
    UNION ALL SELECT 'user_sport_ranks' table_name,'user_id' column_name,'users' parent_name
    UNION ALL SELECT 'user_sport_ranks' table_name,'sport_id' column_name,'sports' parent_name
  ) expected WHERE NOT EXISTS (SELECT 1 FROM information_schema.key_column_usage k WHERE k.table_schema=DATABASE() AND k.table_name=expected.table_name AND k.column_name=expected.column_name AND k.referenced_table_schema=DATABASE() AND k.referenced_table_name=expected.parent_name AND k.referenced_column_name='id');
  IF v_missing<>0 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Missing required auth/Rank foreign keys; prepare the TEST schema explicitly.'; END IF;
  IF NOT EXISTS (SELECT 1 FROM (SELECT index_name FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='user_sport_ranks' GROUP BY index_name HAVING MIN(non_unique)=0 AND GROUP_CONCAT(column_name ORDER BY seq_in_index) IN ('user_id,sport_id','sport_id,user_id')) x) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Rank unique(user_id,sport_id) is required.';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM roles WHERE name='USER') THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Existing USER role is required. This fixture does not change shared permissions.'; END IF;
  SET p_history_ready=TRUE;
  SELECT COUNT(*) INTO v_missing FROM (
    SELECT 'teams' table_name,'id' column_name
    UNION ALL SELECT 'teams' table_name,'owner_user_id' column_name
    UNION ALL SELECT 'teams' table_name,'sport_id' column_name
    UNION ALL SELECT 'teams' table_name,'name' column_name
    UNION ALL SELECT 'teams' table_name,'description' column_name
    UNION ALL SELECT 'teams' table_name,'status' column_name
    UNION ALL SELECT 'teams' table_name,'created_at' column_name
    UNION ALL SELECT 'tournaments' table_name,'id' column_name
    UNION ALL SELECT 'tournaments' table_name,'sport_id' column_name
    UNION ALL SELECT 'tournaments' table_name,'created_by' column_name
    UNION ALL SELECT 'tournaments' table_name,'name' column_name
    UNION ALL SELECT 'tournaments' table_name,'description' column_name
    UNION ALL SELECT 'tournaments' table_name,'start_date' column_name
    UNION ALL SELECT 'tournaments' table_name,'end_date' column_name
    UNION ALL SELECT 'tournaments' table_name,'max_teams' column_name
    UNION ALL SELECT 'tournaments' table_name,'entry_fee' column_name
    UNION ALL SELECT 'tournaments' table_name,'bracket_type' column_name
    UNION ALL SELECT 'tournaments' table_name,'auto_generate_bracket' column_name
    UNION ALL SELECT 'tournaments' table_name,'min_players_per_team' column_name
    UNION ALL SELECT 'tournaments' table_name,'max_players_per_team' column_name
    UNION ALL SELECT 'tournaments' table_name,'match_duration_minutes' column_name
    UNION ALL SELECT 'tournaments' table_name,'break_duration_minutes' column_name
    UNION ALL SELECT 'tournaments' table_name,'is_ranked' column_name
    UNION ALL SELECT 'tournaments' table_name,'rank_eligibility_rule' column_name
    UNION ALL SELECT 'tournaments' table_name,'status' column_name
    UNION ALL SELECT 'tournaments' table_name,'created_at' column_name
    UNION ALL SELECT 'tournament_rounds' table_name,'id' column_name
    UNION ALL SELECT 'tournament_rounds' table_name,'tournament_id' column_name
    UNION ALL SELECT 'tournament_rounds' table_name,'round_number' column_name
    UNION ALL SELECT 'tournament_rounds' table_name,'name' column_name
    UNION ALL SELECT 'tournament_rounds' table_name,'match_duration_minutes' column_name
    UNION ALL SELECT 'tournament_rounds' table_name,'status' column_name
    UNION ALL SELECT 'tournament_rounds' table_name,'created_at' column_name
    UNION ALL SELECT 'tournament_teams' table_name,'id' column_name
    UNION ALL SELECT 'tournament_teams' table_name,'tournament_id' column_name
    UNION ALL SELECT 'tournament_teams' table_name,'team_id' column_name
    UNION ALL SELECT 'tournament_teams' table_name,'registration_status' column_name
    UNION ALL SELECT 'tournament_teams' table_name,'seed_number' column_name
    UNION ALL SELECT 'tournament_teams' table_name,'registered_at' column_name
    UNION ALL SELECT 'matches' table_name,'id' column_name
    UNION ALL SELECT 'matches' table_name,'tournament_id' column_name
    UNION ALL SELECT 'matches' table_name,'round_id' column_name
    UNION ALL SELECT 'matches' table_name,'tournament_team1_id' column_name
    UNION ALL SELECT 'matches' table_name,'tournament_team2_id' column_name
    UNION ALL SELECT 'matches' table_name,'match_number' column_name
    UNION ALL SELECT 'matches' table_name,'team1_score' column_name
    UNION ALL SELECT 'matches' table_name,'team2_score' column_name
    UNION ALL SELECT 'matches' table_name,'winner_tournament_team_id' column_name
    UNION ALL SELECT 'matches' table_name,'next_match_id' column_name
    UNION ALL SELECT 'matches' table_name,'next_match_slot' column_name
    UNION ALL SELECT 'matches' table_name,'status' column_name
    UNION ALL SELECT 'matches' table_name,'actual_start_at' column_name
    UNION ALL SELECT 'matches' table_name,'actual_end_at' column_name
    UNION ALL SELECT 'matches' table_name,'result_recorded_by' column_name
    UNION ALL SELECT 'matches' table_name,'result_recorded_at' column_name
    UNION ALL SELECT 'matches' table_name,'rating_processed_at' column_name
    UNION ALL SELECT 'matches' table_name,'created_at' column_name
    UNION ALL SELECT 'match_participants' table_name,'id' column_name
    UNION ALL SELECT 'match_participants' table_name,'match_id' column_name
    UNION ALL SELECT 'match_participants' table_name,'user_id' column_name
    UNION ALL SELECT 'match_participants' table_name,'tournament_team_id' column_name
    UNION ALL SELECT 'match_participants' table_name,'result' column_name
    UNION ALL SELECT 'match_participants' table_name,'rating_before' column_name
    UNION ALL SELECT 'match_participants' table_name,'rating_change' column_name
    UNION ALL SELECT 'match_participants' table_name,'rating_after' column_name
    UNION ALL SELECT 'match_participants' table_name,'rank_tier_before' column_name
    UNION ALL SELECT 'match_participants' table_name,'rank_tier_after' column_name
    UNION ALL SELECT 'match_participants' table_name,'created_at' column_name
  ) expected LEFT JOIN information_schema.columns c ON c.table_schema=DATABASE() AND c.table_name=expected.table_name AND c.column_name=expected.column_name WHERE c.column_name IS NULL;
  IF v_missing<>0 THEN SET p_history_ready=FALSE; END IF;
  SELECT COUNT(*) INTO v_missing FROM (
    SELECT 'teams' table_name,'owner_user_id' column_name,'users' parent_name
    UNION ALL SELECT 'teams' table_name,'sport_id' column_name,'sports' parent_name
    UNION ALL SELECT 'tournaments' table_name,'sport_id' column_name,'sports' parent_name
    UNION ALL SELECT 'tournaments' table_name,'created_by' column_name,'users' parent_name
    UNION ALL SELECT 'tournament_rounds' table_name,'tournament_id' column_name,'tournaments' parent_name
    UNION ALL SELECT 'tournament_teams' table_name,'tournament_id' column_name,'tournaments' parent_name
    UNION ALL SELECT 'tournament_teams' table_name,'team_id' column_name,'teams' parent_name
    UNION ALL SELECT 'matches' table_name,'tournament_id' column_name,'tournaments' parent_name
    UNION ALL SELECT 'matches' table_name,'round_id' column_name,'tournament_rounds' parent_name
    UNION ALL SELECT 'matches' table_name,'tournament_team1_id' column_name,'tournament_teams' parent_name
    UNION ALL SELECT 'matches' table_name,'tournament_team2_id' column_name,'tournament_teams' parent_name
    UNION ALL SELECT 'matches' table_name,'winner_tournament_team_id' column_name,'tournament_teams' parent_name
    UNION ALL SELECT 'matches' table_name,'next_match_id' column_name,'matches' parent_name
    UNION ALL SELECT 'matches' table_name,'result_recorded_by' column_name,'users' parent_name
    UNION ALL SELECT 'match_participants' table_name,'match_id' column_name,'matches' parent_name
    UNION ALL SELECT 'match_participants' table_name,'user_id' column_name,'users' parent_name
    UNION ALL SELECT 'match_participants' table_name,'tournament_team_id' column_name,'tournament_teams' parent_name
  ) expected WHERE NOT EXISTS (SELECT 1 FROM information_schema.key_column_usage k WHERE k.table_schema=DATABASE() AND k.table_name=expected.table_name AND k.column_name=expected.column_name AND k.referenced_table_schema=DATABASE() AND k.referenced_table_name=expected.parent_name AND k.referenced_column_name='id');
  IF v_missing<>0 THEN SET p_history_ready=FALSE; END IF;
  SELECT COUNT(*) INTO v_missing FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN ('teams','tournaments','tournament_rounds','tournament_teams','matches','match_participants') AND engine='InnoDB';
  IF v_missing<>6 THEN SET p_history_ready=FALSE; END IF;
  IF NOT EXISTS (SELECT 1 FROM roles WHERE name='STAFF') THEN SET p_history_ready=FALSE; END IF;
  IF NOT EXISTS (SELECT 1 FROM (SELECT index_name FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='matches' GROUP BY index_name HAVING MIN(non_unique)=0 AND GROUP_CONCAT(column_name ORDER BY seq_in_index)='round_id,match_number') x) THEN SET p_history_ready=FALSE; END IF;
  IF NOT EXISTS (SELECT 1 FROM (SELECT index_name FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='match_participants' GROUP BY index_name HAVING MIN(non_unique)=0 AND GROUP_CONCAT(column_name ORDER BY seq_in_index) IN ('match_id,user_id','user_id,match_id')) x) THEN SET p_history_ready=FALSE; END IF;
END$$

DROP PROCEDURE IF EXISTS sh_rh_hash$$
CREATE PROCEDURE sh_rh_hash(IN p_table VARCHAR(64), IN p_id BIGINT, IN p_sub BIGINT)
BEGIN
  IF p_table NOT IN ('users','user_profiles','user_roles','sports','user_sport_ranks','teams','tournaments','tournament_rounds','tournament_teams','matches','match_participants') THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Unknown fixture table; refusing dynamic SQL.'; END IF;
  SELECT GROUP_CONCAT(CONCAT(QUOTE(column_name),',',CHAR(96),REPLACE(column_name,CHAR(96),CONCAT(CHAR(96),CHAR(96))),CHAR(96)) ORDER BY ordinal_position SEPARATOR ',') INTO @rh_columns
    FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=p_table;
  SET @rh_hash=NULL;
  SET @rh_sql=CONCAT('SELECT SHA2(CAST(JSON_OBJECT(',@rh_columns,') AS CHAR CHARACTER SET utf8mb4),256) INTO @rh_hash FROM ',p_table,' WHERE ',
    IF(p_table='user_roles',CONCAT('user_id=',p_id,' AND role_id=',p_sub),CONCAT('id=',p_id)),' FOR UPDATE');
  PREPARE rh_stmt FROM @rh_sql; EXECUTE rh_stmt; DEALLOCATE PREPARE rh_stmt;
END$$

DROP PROCEDURE IF EXISTS sh_rh_validate$$
CREATE PROCEDURE sh_rh_validate(IN p_seal BOOLEAN)
BEGIN
  DECLARE v_done BOOLEAN DEFAULT FALSE; DECLARE v_table VARCHAR(64); DECLARE v_id BIGINT; DECLARE v_sub BIGINT; DECLARE v_hash CHAR(64);
  DECLARE entries CURSOR FOR SELECT table_name,row_id,sub_id,row_hash FROM sh_dev_seed_rows WHERE seed_key='SHFIXRH1' AND table_name<>'__run__' ORDER BY table_name,row_id,sub_id;
  DECLARE CONTINUE HANDLER FOR NOT FOUND SET v_done=TRUE;
  OPEN entries;
  entry_loop: LOOP
    FETCH entries INTO v_table,v_id,v_sub,v_hash; IF v_done THEN LEAVE entry_loop; END IF;
    CALL sh_rh_hash(v_table,v_id,v_sub);
    IF @rh_hash IS NULL OR (NOT p_seal AND (v_hash IS NULL OR BINARY v_hash<>BINARY @rh_hash)) THEN
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Fixture row missing/modified. Refusing to overwrite or delete; inspect manifest and data.';
    END IF;
    IF p_seal THEN UPDATE sh_dev_seed_rows SET row_hash=@rh_hash WHERE seed_key='SHFIXRH1' AND table_name=v_table AND row_id=v_id AND sub_id=v_sub; END IF;
  END LOOP;
  CLOSE entries;
END$$

DROP PROCEDURE IF EXISTS sh_rh_external$$
CREATE PROCEDURE sh_rh_external()
BEGIN
  DECLARE v_done BOOLEAN DEFAULT FALSE; DECLARE v_child VARCHAR(64); DECLARE v_col VARCHAR(64); DECLARE v_parent VARCHAR(64);
  DECLARE refs CURSOR FOR
    SELECT table_name,column_name,referenced_table_name FROM information_schema.key_column_usage WHERE table_schema=DATABASE() AND referenced_table_schema=DATABASE() AND referenced_column_name='id' AND referenced_table_name IN ('users','user_profiles','sports','user_sport_ranks','teams','tournaments','tournament_rounds','tournament_teams','matches','match_participants')
    UNION SELECT 'match_participants','match_id','matches' FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='match_participants' AND column_name='match_id'
    UNION SELECT 'match_participants','tournament_team_id','tournament_teams' FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='match_participants' AND column_name='tournament_team_id';
  DECLARE CONTINUE HANDLER FOR NOT FOUND SET v_done=TRUE;
  OPEN refs;
  ref_loop: LOOP
    FETCH refs INTO v_child,v_col,v_parent; IF v_done THEN LEAVE ref_loop; END IF;
    SET @rh_sql=CONCAT('SELECT COUNT(*) INTO @rh_external FROM ',CHAR(96),REPLACE(v_child,CHAR(96),CONCAT(CHAR(96),CHAR(96))),CHAR(96),' c JOIN sh_dev_seed_rows p ON p.seed_key=''SHFIXRH1'' AND p.table_name=',QUOTE(v_parent),' AND p.row_id=c.',CHAR(96),REPLACE(v_col,CHAR(96),CONCAT(CHAR(96),CHAR(96))),CHAR(96));
    IF v_child IN ('users','user_profiles','user_roles','sports','user_sport_ranks','teams','tournaments','tournament_rounds','tournament_teams','matches','match_participants') THEN
      SET @rh_sql=CONCAT(@rh_sql,' LEFT JOIN sh_dev_seed_rows own ON own.seed_key=''SHFIXRH1'' AND own.table_name=',QUOTE(v_child),' AND ',IF(v_child='user_roles','own.row_id=c.user_id AND own.sub_id=c.role_id','own.row_id=c.id AND own.sub_id=0'),' WHERE own.row_id IS NULL');
    END IF;
    SET @rh_sql=CONCAT(@rh_sql,' FOR UPDATE');
    PREPARE rh_stmt FROM @rh_sql; EXECUTE rh_stmt; DEALLOCATE PREPARE rh_stmt;
    IF @rh_external<>0 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Non-fixture rows reference fixture data. Cleanup blocked; no rows deleted.'; END IF;
  END LOOP;
  CLOSE refs;
END$$

DROP PROCEDURE IF EXISTS sh_rh_seed$$
CREATE PROCEDURE sh_rh_seed()
seed_body: BEGIN
  DECLARE v_i INT; DECLARE v_n INT; DECLARE v_mode INT; DECLARE v_role BIGINT; DECLARE v_user BIGINT;
  DECLARE v_alice BIGINT; DECLARE v_bob BIGINT; DECLARE v_zero BIGINT; DECLARE v_new BIGINT; DECLARE v_staff BIGINT;
  DECLARE v_sport_a BIGINT; DECLARE v_sport_b BIGINT; DECLARE v_sport BIGINT;
  DECLARE v_team_a BIGINT; DECLARE v_team_b BIGINT; DECLARE v_tournament BIGINT; DECLARE v_round BIGINT; DECLARE v_entry_a BIGINT; DECLARE v_entry_b BIGINT; DECLARE v_match BIGINT;
  DECLARE v_a INT; DECLARE v_b INT; DECLARE v_da INT; DECLARE v_db INT; DECLARE v_after_a INT; DECLARE v_after_b INT;
  DECLARE v_win BOOLEAN; DECLARE v_at DATETIME(6);
  DECLARE v_history BOOLEAN DEFAULT FALSE; DECLARE v_lock INT DEFAULT 0;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; IF v_lock=1 THEN DO RELEASE_LOCK('sporthub.SHFiXRH1'); END IF; SET SESSION group_concat_max_len=@rh_old_group_concat; SET SESSION time_zone=@rh_old_timezone; RESIGNAL; END;
  SET @rh_old_group_concat=@@session.group_concat_max_len; SET @rh_old_timezone=@@session.time_zone;
  SET SESSION group_concat_max_len=65535; SET SESSION time_zone='+00:00';
  CALL sh_rh_schema(v_history);
  SELECT GET_LOCK('sporthub.SHFiXRH1',5) INTO v_lock;
  IF COALESCE(v_lock,0)<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Fixture operation already running; retry the whole script.'; END IF;
  CREATE TABLE IF NOT EXISTS sh_dev_seed_rows (
    seed_key VARCHAR(32) NOT NULL, table_name VARCHAR(64) NOT NULL, row_id BIGINT NOT NULL, sub_id BIGINT NOT NULL DEFAULT 0, row_hash CHAR(64),
    PRIMARY KEY(seed_key,table_name,row_id,sub_id)
  ) ENGINE=InnoDB;
  SET v_mode=IF(v_history AND COALESCE(@sporthub_seed_history,1)=1,1,0);
  START TRANSACTION;
  IF EXISTS(SELECT 1 FROM sh_dev_seed_rows WHERE seed_key='SHFIXRH1') THEN
    IF NOT EXISTS(SELECT 1 FROM sh_dev_seed_rows WHERE seed_key='SHFIXRH1' AND table_name='__run__' AND row_id=0 AND row_hash=SHA2(CONCAT('SHFIXRH1:',v_mode),256)) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Existing fixture mode/version differs. Cleanup before changing modes.'; END IF;
    IF (SELECT COUNT(*) FROM sh_dev_seed_rows WHERE seed_key='SHFIXRH1')<>IF(v_mode=1,125,20) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Incomplete fixture manifest; refusing to adopt or overwrite rows.'; END IF;
    CALL sh_rh_validate(FALSE); COMMIT;
    DO RELEASE_LOCK('sporthub.SHFiXRH1'); SET v_lock=0;
  SET SESSION group_concat_max_len=@rh_old_group_concat; SET SESSION time_zone=@rh_old_timezone;
    SELECT 'ALREADY_APPLIED' fixture_status,v_mode history_enabled; LEAVE seed_body;
  END IF;
  IF EXISTS(SELECT 1 FROM users WHERE username LIKE 'shfixrh1%' OR email LIKE 'shfixrh1%') OR EXISTS(SELECT 1 FROM sports WHERE name LIKE 'SHFIXRH1%') THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Reserved fixture prefix already exists without ownership manifest.'; END IF;
  IF @sporthub_fixture_password_hash IS NULL OR @sporthub_fixture_password_hash NOT REGEXP '^[$]2[aby][$][0-9]{2}[$][./A-Za-z0-9]{53}$' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Set @sporthub_fixture_password_hash to your own BCrypt hash. Never paste a real-account password/hash.'; END IF;
  IF v_mode=1 THEN
    IF EXISTS(SELECT 1 FROM teams WHERE name LIKE 'SHFIXRH1%') OR EXISTS(SELECT 1 FROM tournaments WHERE name LIKE 'SHFIXRH1%') THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Reserved History fixture names already exist without ownership.'; END IF;
  END IF;
  INSERT INTO sh_dev_seed_rows VALUES('SHFIXRH1','__run__',0,0,SHA2(CONCAT('SHFIXRH1:',v_mode),256));
  SET v_i=1;
  WHILE v_i<=IF(v_mode=1,5,4) DO
    INSERT INTO users(username,email,password_hash,status) VALUES(CONCAT('shfixrh1',ELT(v_i,'alice','bob','zero','new','recorder')),CONCAT('shfixrh1',ELT(v_i,'alice','bob','zero','new','recorder'),'@example.invalid'),@sporthub_fixture_password_hash,'ACTIVE');
    SET v_user=LAST_INSERT_ID(); INSERT INTO sh_dev_seed_rows(seed_key,table_name,row_id,sub_id) VALUES('SHFIXRH1','users',v_user,0);
    CASE v_i WHEN 1 THEN SET v_alice=v_user; WHEN 2 THEN SET v_bob=v_user; WHEN 3 THEN SET v_zero=v_user; WHEN 4 THEN SET v_new=v_user; ELSE SET v_staff=v_user; END CASE;
    INSERT INTO user_profiles(user_id,full_name) VALUES(v_user,CONCAT('SHFIXRH1 ',ELT(v_i,'Alice Player','Bob Player','Zero Rank','New Player','Fixture Recorder')));
    INSERT INTO sh_dev_seed_rows(seed_key,table_name,row_id,sub_id) VALUES('SHFIXRH1','user_profiles',LAST_INSERT_ID(),0);
    SELECT id INTO v_role FROM roles WHERE name=IF(v_i=5,'STAFF','USER');
    INSERT INTO user_roles(user_id,role_id) VALUES(v_user,v_role); INSERT INTO sh_dev_seed_rows(seed_key,table_name,row_id,sub_id) VALUES('SHFIXRH1','user_roles',v_user,v_role);
    SET v_i=v_i+1;
  END WHILE;
  INSERT INTO sports(name,description,status,default_match_duration_minutes,created_at) VALUES('SHFIXRH1 Badminton','SHFIXRH1 read-only fixture, not tournament integration proof','ACTIVE',15,UTC_TIMESTAMP(6)); SET v_sport_a=LAST_INSERT_ID(); INSERT INTO sh_dev_seed_rows(seed_key,table_name,row_id,sub_id) VALUES('SHFIXRH1','sports',v_sport_a,0);
  INSERT INTO sports(name,description,status,default_match_duration_minutes,created_at) VALUES('SHFIXRH1 Tennis','SHFIXRH1 read-only fixture, not tournament integration proof','ACTIVE',15,UTC_TIMESTAMP(6)); SET v_sport_b=LAST_INSERT_ID(); INSERT INTO sh_dev_seed_rows(seed_key,table_name,row_id,sub_id) VALUES('SHFIXRH1','sports',v_sport_b,0);
  INSERT INTO user_sport_ranks(user_id,sport_id,rating_points,rank_tier,ranked_matches,wins,losses,draws,created_at) VALUES
    (v_alice,v_sport_a,200,'SILVER',0,0,0,0,UTC_TIMESTAMP(6)),(v_bob,v_sport_a,200,'SILVER',0,0,0,0,UTC_TIMESTAMP(6)),
    (v_alice,v_sport_b,400,'PLATINUM',0,0,0,0,UTC_TIMESTAMP(6)),(v_bob,v_sport_b,420,'PLATINUM',0,0,0,0,UTC_TIMESTAMP(6)),(v_zero,v_sport_a,0,'IRON',0,0,0,0,UTC_TIMESTAMP(6));
  INSERT INTO sh_dev_seed_rows(seed_key,table_name,row_id,sub_id) SELECT 'SHFIXRH1','user_sport_ranks',id,0 FROM user_sport_ranks WHERE user_id IN(v_alice,v_bob,v_zero) AND sport_id IN(v_sport_a,v_sport_b);
  IF v_mode=1 THEN
    SET v_i=1;
    WHILE v_i<=2 DO
      SET v_sport=IF(v_i=1,v_sport_a,v_sport_b);
      INSERT INTO teams(owner_user_id,sport_id,name,description,status,created_at) VALUES(v_alice,v_sport,CONCAT('SHFIXRH1 Alice ',v_i),'Imported read-only fixture','ACTIVE',UTC_TIMESTAMP(6)); SET v_team_a=LAST_INSERT_ID(); INSERT INTO sh_dev_seed_rows(seed_key,table_name,row_id,sub_id) VALUES('SHFIXRH1','teams',v_team_a,0);
      INSERT INTO teams(owner_user_id,sport_id,name,description,status,created_at) VALUES(v_bob,v_sport,CONCAT('SHFIXRH1 Bob ',v_i),'Imported read-only fixture','ACTIVE',UTC_TIMESTAMP(6)); SET v_team_b=LAST_INSERT_ID(); INSERT INTO sh_dev_seed_rows(seed_key,table_name,row_id,sub_id) VALUES('SHFIXRH1','teams',v_team_b,0);
      SET v_n=1;
      WHILE v_n<=IF(v_i=1,12,2) DO
        SET v_at=DATE_ADD('2026-10-01 12:00:00',INTERVAL (IF(v_i=1,0,12)+v_n) DAY);
        INSERT INTO tournaments(sport_id,created_by,name,description,start_date,end_date,max_teams,entry_fee,bracket_type,auto_generate_bracket,min_players_per_team,max_players_per_team,match_duration_minutes,break_duration_minutes,is_ranked,rank_eligibility_rule,status,created_at)
          VALUES(v_sport,v_staff,CONCAT('SHFIXRH1 Read Fixture ',v_i,'-',LPAD(v_n,2,'0')),'SQL read fixture ONLY; not proof of Bracket/Registration/MatchLifecycle processing',DATE(v_at),DATE(v_at),2,0,'SINGLE_ELIMINATION',FALSE,1,1,15,5,TRUE,'ALL_MEMBERS','COMPLETED',v_at);
        SET v_tournament=LAST_INSERT_ID(); INSERT INTO sh_dev_seed_rows(seed_key,table_name,row_id,sub_id) VALUES('SHFIXRH1','tournaments',v_tournament,0);
        INSERT INTO tournament_rounds(tournament_id,round_number,name,match_duration_minutes,status,created_at) VALUES(v_tournament,1,'Fixture Final',15,'COMPLETED',v_at); SET v_round=LAST_INSERT_ID(); INSERT INTO sh_dev_seed_rows(seed_key,table_name,row_id,sub_id) VALUES('SHFIXRH1','tournament_rounds',v_round,0);
        INSERT INTO tournament_teams(tournament_id,team_id,registration_status,seed_number,registered_at) VALUES(v_tournament,v_team_a,'APPROVED',1,v_at); SET v_entry_a=LAST_INSERT_ID(); INSERT INTO sh_dev_seed_rows(seed_key,table_name,row_id,sub_id) VALUES('SHFIXRH1','tournament_teams',v_entry_a,0);
        INSERT INTO tournament_teams(tournament_id,team_id,registration_status,seed_number,registered_at) VALUES(v_tournament,v_team_b,'APPROVED',2,v_at); SET v_entry_b=LAST_INSERT_ID(); INSERT INTO sh_dev_seed_rows(seed_key,table_name,row_id,sub_id) VALUES('SHFIXRH1','tournament_teams',v_entry_b,0);
        SELECT rating_points INTO v_a FROM user_sport_ranks WHERE user_id=v_alice AND sport_id=v_sport FOR UPDATE;
        SELECT rating_points INTO v_b FROM user_sport_ranks WHERE user_id=v_bob AND sport_id=v_sport FOR UPDATE;
        SET v_win=MOD(v_n,2)=1;
        SET v_da=FLOOR(32*(IF(v_win,1,0)-1/(1+POW(10,(v_b-v_a)/400.0)))+0.5);
        SET v_db=FLOOR(32*(IF(v_win,0,1)-1/(1+POW(10,(v_a-v_b)/400.0)))+0.5);
        SET v_after_a=GREATEST(0,v_a+v_da); SET v_after_b=GREATEST(0,v_b+v_db);
        INSERT INTO matches(tournament_id,round_id,tournament_team1_id,tournament_team2_id,match_number,team1_score,team2_score,winner_tournament_team_id,status,actual_start_at,actual_end_at,result_recorded_by,result_recorded_at,rating_processed_at,created_at)
          VALUES(v_tournament,v_round,v_entry_a,v_entry_b,1,IF(v_win,11,7),IF(v_win,7,11),IF(v_win,v_entry_a,v_entry_b),'COMPLETED',v_at,DATE_ADD(v_at,INTERVAL 15 MINUTE),v_staff,DATE_ADD(v_at,INTERVAL 15 MINUTE),DATE_ADD(v_at,INTERVAL 15 MINUTE),v_at);
        SET v_match=LAST_INSERT_ID(); INSERT INTO sh_dev_seed_rows(seed_key,table_name,row_id,sub_id) VALUES('SHFIXRH1','matches',v_match,0);
        INSERT INTO match_participants(match_id,user_id,tournament_team_id,result,rating_before,rating_change,rating_after,rank_tier_before,rank_tier_after,created_at)
          VALUES(v_match,v_alice,v_entry_a,IF(v_win,'WIN','LOSS'),v_a,v_after_a-v_a,v_after_a,ELT(LEAST(FLOOR(GREATEST(v_a,0)/100),9)+1,'IRON','BRONZE','SILVER','GOLD','PLATINUM','EMERALD','DIAMOND','MASTER','GRANDMASTER','CHALLENGER'),ELT(LEAST(FLOOR(GREATEST(v_after_a,0)/100),9)+1,'IRON','BRONZE','SILVER','GOLD','PLATINUM','EMERALD','DIAMOND','MASTER','GRANDMASTER','CHALLENGER'),DATE_ADD(v_at,INTERVAL 15 MINUTE)); INSERT INTO sh_dev_seed_rows(seed_key,table_name,row_id,sub_id) VALUES('SHFIXRH1','match_participants',LAST_INSERT_ID(),0);
        INSERT INTO match_participants(match_id,user_id,tournament_team_id,result,rating_before,rating_change,rating_after,rank_tier_before,rank_tier_after,created_at)
          VALUES(v_match,v_bob,v_entry_b,IF(v_win,'LOSS','WIN'),v_b,v_after_b-v_b,v_after_b,ELT(LEAST(FLOOR(GREATEST(v_b,0)/100),9)+1,'IRON','BRONZE','SILVER','GOLD','PLATINUM','EMERALD','DIAMOND','MASTER','GRANDMASTER','CHALLENGER'),ELT(LEAST(FLOOR(GREATEST(v_after_b,0)/100),9)+1,'IRON','BRONZE','SILVER','GOLD','PLATINUM','EMERALD','DIAMOND','MASTER','GRANDMASTER','CHALLENGER'),DATE_ADD(v_at,INTERVAL 15 MINUTE)); INSERT INTO sh_dev_seed_rows(seed_key,table_name,row_id,sub_id) VALUES('SHFIXRH1','match_participants',LAST_INSERT_ID(),0);
        UPDATE user_sport_ranks SET rating_points=v_after_a,rank_tier=ELT(LEAST(FLOOR(GREATEST(v_after_a,0)/100),9)+1,'IRON','BRONZE','SILVER','GOLD','PLATINUM','EMERALD','DIAMOND','MASTER','GRANDMASTER','CHALLENGER'),ranked_matches=ranked_matches+1,wins=wins+IF(v_win,1,0),losses=losses+IF(v_win,0,1),updated_at=DATE_ADD(v_at,INTERVAL 15 MINUTE) WHERE user_id=v_alice AND sport_id=v_sport;
        UPDATE user_sport_ranks SET rating_points=v_after_b,rank_tier=ELT(LEAST(FLOOR(GREATEST(v_after_b,0)/100),9)+1,'IRON','BRONZE','SILVER','GOLD','PLATINUM','EMERALD','DIAMOND','MASTER','GRANDMASTER','CHALLENGER'),ranked_matches=ranked_matches+1,wins=wins+IF(v_win,0,1),losses=losses+IF(v_win,1,0),updated_at=DATE_ADD(v_at,INTERVAL 15 MINUTE) WHERE user_id=v_bob AND sport_id=v_sport;
        SET v_n=v_n+1;
      END WHILE;
      SET v_i=v_i+1;
    END WHILE;
  END IF;
  IF (SELECT COUNT(*) FROM sh_dev_seed_rows WHERE seed_key='SHFIXRH1')<>IF(v_mode=1,125,20) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Unexpected fixture row count; rolling back all fixture DML.'; END IF;
  CALL sh_rh_validate(TRUE); COMMIT;
  DO RELEASE_LOCK('sporthub.SHFiXRH1'); SET v_lock=0;
  SET SESSION group_concat_max_len=@rh_old_group_concat; SET SESSION time_zone=@rh_old_timezone;
  SELECT IF(v_mode=1,'APPLIED_HISTORY_READ_FIXTURE','APPLIED_RANK_ONLY_HISTORY_BLOCKED_OR_DISABLED') fixture_status,v_mode history_enabled;
  SELECT table_name,COUNT(*) fixture_rows FROM sh_dev_seed_rows WHERE seed_key='SHFIXRH1' AND table_name<>'__run__' GROUP BY table_name;
END$$
DELIMITER ;
CALL sh_rh_seed();
DROP PROCEDURE sh_rh_seed;
DROP PROCEDURE sh_rh_external;
DROP PROCEDURE sh_rh_validate;
DROP PROCEDURE sh_rh_hash;
DROP PROCEDURE sh_rh_schema;
