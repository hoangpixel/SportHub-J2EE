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

DROP PROCEDURE IF EXISTS sh_rh_cleanup$$
CREATE PROCEDURE sh_rh_cleanup()
cleanup_body: BEGIN
  DECLARE v_done BOOLEAN DEFAULT FALSE; DECLARE v_table VARCHAR(64); DECLARE v_id BIGINT; DECLARE v_sub BIGINT;
  DECLARE v_history BOOLEAN DEFAULT FALSE; DECLARE v_lock INT DEFAULT 0;
  DECLARE rows_to_remove CURSOR FOR SELECT table_name,row_id,sub_id FROM sh_dev_seed_rows WHERE seed_key='SHFIXRH1' AND table_name<>'__run__'
    ORDER BY FIELD(table_name,'match_participants','matches','tournament_teams','tournament_rounds','tournaments','user_sport_ranks','teams','user_roles','user_profiles','sports','users'),row_id;
  DECLARE CONTINUE HANDLER FOR NOT FOUND SET v_done=TRUE;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; IF v_lock=1 THEN DO RELEASE_LOCK('sporthub.SHFiXRH1'); END IF; SET SESSION group_concat_max_len=@rh_old_group_concat; SET SESSION time_zone=@rh_old_timezone; RESIGNAL; END;
  SET @rh_old_group_concat=@@session.group_concat_max_len; SET @rh_old_timezone=@@session.time_zone;
  SET SESSION group_concat_max_len=65535; SET SESSION time_zone='+00:00';
  CALL sh_rh_schema(v_history);
  SELECT GET_LOCK('sporthub.SHFiXRH1',5) INTO v_lock;
  IF COALESCE(v_lock,0)<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Fixture operation already running; retry the whole script.'; END IF;
  IF NOT EXISTS(SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='sh_dev_seed_rows') THEN
    DO RELEASE_LOCK('sporthub.SHFiXRH1'); SET v_lock=0;
  SET SESSION group_concat_max_len=@rh_old_group_concat; SET SESSION time_zone=@rh_old_timezone;
    SELECT 'NOT_INSTALLED' fixture_status; LEAVE cleanup_body;
  END IF;
  START TRANSACTION;
  IF NOT EXISTS(SELECT 1 FROM sh_dev_seed_rows WHERE seed_key='SHFIXRH1' AND table_name='__run__' AND row_id=0 AND row_hash IN(SHA2('SHFIXRH1:0',256),SHA2('SHFIXRH1:1',256))) THEN
    IF EXISTS(SELECT 1 FROM sh_dev_seed_rows WHERE seed_key='SHFIXRH1') THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Invalid fixture manifest; cleanup refused.'; END IF;
    COMMIT; DO RELEASE_LOCK('sporthub.SHFiXRH1'); SET v_lock=0;
  SET SESSION group_concat_max_len=@rh_old_group_concat; SET SESSION time_zone=@rh_old_timezone;
    SELECT 'NOT_INSTALLED' fixture_status; LEAVE cleanup_body;
  END IF;
  IF (SELECT COUNT(*) FROM sh_dev_seed_rows WHERE seed_key='SHFIXRH1')<>IF(EXISTS(SELECT 1 FROM sh_dev_seed_rows WHERE seed_key='SHFIXRH1' AND table_name='__run__' AND row_hash=SHA2('SHFIXRH1:1',256)),125,20) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Incomplete fixture manifest; cleanup refused.'; END IF;
  CALL sh_rh_validate(FALSE); CALL sh_rh_external();
  OPEN rows_to_remove;
  remove_loop: LOOP
    FETCH rows_to_remove INTO v_table,v_id,v_sub; IF v_done THEN LEAVE remove_loop; END IF;
    SET @rh_sql=CONCAT('DELETE FROM ',v_table,' WHERE ',IF(v_table='user_roles',CONCAT('user_id=',v_id,' AND role_id=',v_sub),CONCAT('id=',v_id)));
    PREPARE rh_stmt FROM @rh_sql; EXECUTE rh_stmt; DEALLOCATE PREPARE rh_stmt;
  END LOOP;
  CLOSE rows_to_remove;
  DELETE FROM sh_dev_seed_rows WHERE seed_key='SHFIXRH1'; COMMIT;
  DO RELEASE_LOCK('sporthub.SHFiXRH1'); SET v_lock=0;
  SET SESSION group_concat_max_len=@rh_old_group_concat; SET SESSION time_zone=@rh_old_timezone;
  SELECT 'CLEANED_OWN_FIXTURE_ONLY' fixture_status;
END$$
DELIMITER ;
CALL sh_rh_cleanup();
DROP PROCEDURE sh_rh_cleanup;
DROP PROCEDURE sh_rh_external;
DROP PROCEDURE sh_rh_validate;
DROP PROCEDURE sh_rh_hash;
DROP PROCEDURE sh_rh_schema;
