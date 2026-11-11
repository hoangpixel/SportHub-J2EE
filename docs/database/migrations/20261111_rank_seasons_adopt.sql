-- Adoption TEMPLATE: do not run this file directly. Unrendered placeholders deliberately fail.
-- RankSeasonAdoptionRunner renders literal hashes ONLY after full schema comparison + verified restore.
-- Existing schema is ADOPTED, never recorded as FRESHLY_APPLIED. No business DML/reset/backfill.
-- Only sporthub_j2ee_testing. Stop writers/ddl-auto. Keep FK checks enabled. No pending transaction.
-- Two COMMENT DDLs implicitly commit separately. Partial adoption is detectable and safely resumable
-- only with unchanged attested definitions, backup/evidence and empty pre-season bindings.
SET @adoption_guard_sql=IF(DATABASE()='sporthub_j2ee_testing' AND @@foreign_key_checks=1
  AND COALESCE(@sporthub_season_adoption_confirm,'')='ADOPT_AFTER_VERIFIED_RESTORE'
  AND COALESCE(@sporthub_season_writers_stopped,0)=1
  AND COALESCE(@sporthub_season_restore_verified,0)=1
  AND '__REVIEWED_SCHEMA_SHA256__' REGEXP '^[0-9a-f]{64}$'
  AND COALESCE(@sporthub_season_backup_sha256,'')='__BACKUP_SHA256__'
  AND COALESCE(@sporthub_season_restore_evidence_sha256,'')='__RESTORE_EVIDENCE_SHA256__',
  'DO 0','SELECT CAST(''STOP: unrendered/unverified adoption, wrong database, writers or FK setting'' AS JSON)');
PREPARE adoption_guard FROM @adoption_guard_sql;
EXECUTE adoption_guard;
DEALLOCATE PREPARE adoption_guard;
DELIMITER $$
DROP PROCEDURE IF EXISTS sporthub_rank_seasons_adopt_v1$$
CREATE PROCEDURE sporthub_rank_seasons_adopt_v1()
adopt_body: BEGIN
  DECLARE v_lock INT DEFAULT 0;
  DECLARE v_old_concat BIGINT DEFAULT 1024;
  DECLARE v_owned INT DEFAULT 0;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    IF v_lock=1 THEN DO RELEASE_LOCK('sporthub.rank-seasons.phase12'); END IF;
    SET SESSION group_concat_max_len=v_old_concat;
    RESIGNAL;
  END;
  SET v_old_concat=@@session.group_concat_max_len;
  IF DATABASE()<>'sporthub_j2ee_testing' OR DATABASE() IS NULL OR @@foreign_key_checks<>1
    OR COALESCE(@sporthub_season_adoption_confirm,'')<>'ADOPT_AFTER_VERIFIED_RESTORE'
    OR COALESCE(@sporthub_season_restore_verified,0)<>1 OR COALESCE(@sporthub_season_writers_stopped,0)<>1 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Adoption preconditions changed; no table comments changed.';
  END IF;
  SELECT GET_LOCK('sporthub.rank-seasons.phase12',5) INTO v_lock;
  IF COALESCE(v_lock,0)<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Concurrent Season schema operation; retry whole adoption.'; END IF;
  IF EXISTS(SELECT 1 FROM information_schema.processlist WHERE db=DATABASE() AND id<>CONNECTION_ID() AND command<>'Sleep')
    OR EXISTS(SELECT 1 FROM information_schema.innodb_trx t JOIN information_schema.processlist p ON p.id=t.trx_mysql_thread_id WHERE p.db=DATABASE() AND p.id<>CONNECTION_ID()) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Other active connection/transaction in test schema. Stop writers and retry.';
  END IF;
  SET SESSION group_concat_max_len=1048576;
  -- BEGIN SCHEMA FINGERPRINT
  SELECT SHA2(CONCAT_WS(CHAR(10),
    'tables',COALESCE((SELECT GROUP_CONCAT(CAST(JSON_ARRAY(t.table_name,t.table_type,t.engine,t.table_collation) AS CHAR) ORDER BY t.table_name SEPARATOR '\n') FROM information_schema.tables t WHERE t.table_schema=DATABASE() AND t.table_name IN('rank_seasons','user_season_rank_results','matches')),''),
    'columns',COALESCE((SELECT GROUP_CONCAT(CAST(JSON_ARRAY(c.table_name,c.column_name,c.ordinal_position,c.column_type,c.is_nullable,c.column_default,c.extra,c.character_maximum_length,c.numeric_precision,c.numeric_scale,c.datetime_precision,c.character_set_name,c.collation_name,c.generation_expression) AS CHAR) ORDER BY c.table_name,c.ordinal_position SEPARATOR '\n') FROM information_schema.columns c WHERE c.table_schema=DATABASE() AND (c.table_name IN('rank_seasons','user_season_rank_results') OR (c.table_name='matches' AND c.column_name='rank_season_id'))),''),
    'indexes',COALESCE((SELECT GROUP_CONCAT(CAST(JSON_ARRAY(s.table_name,s.index_name,s.non_unique,s.seq_in_index,s.column_name,s.collation,s.sub_part,s.index_type,s.is_visible,s.expression) AS CHAR) ORDER BY s.table_name,s.index_name,s.seq_in_index SEPARATOR '\n') FROM information_schema.statistics s WHERE s.table_schema=DATABASE() AND s.table_name IN('rank_seasons','user_season_rank_results','matches')),''),
    'foreign_keys',COALESCE((SELECT GROUP_CONCAT(CAST(JSON_ARRAY(k.table_name,k.constraint_name,k.ordinal_position,k.column_name,IF(k.referenced_table_schema=DATABASE(),'SELF',k.referenced_table_schema),k.referenced_table_name,k.referenced_column_name,r.delete_rule,r.update_rule) AS CHAR) ORDER BY k.table_name,k.constraint_name,k.ordinal_position SEPARATOR '\n') FROM information_schema.key_column_usage k JOIN information_schema.referential_constraints r ON r.constraint_schema=k.constraint_schema AND r.table_name=k.table_name AND r.constraint_name=k.constraint_name WHERE k.table_schema=DATABASE() AND k.table_name IN('rank_seasons','user_season_rank_results','matches')),''),
    'checks',COALESCE((SELECT GROUP_CONCAT(CAST(JSON_ARRAY(t.table_name,t.constraint_name,t.enforced,c.check_clause) AS CHAR) ORDER BY t.table_name,t.constraint_name SEPARATOR '\n') FROM information_schema.table_constraints t JOIN information_schema.check_constraints c ON c.constraint_schema=t.constraint_schema AND c.constraint_name=t.constraint_name WHERE t.constraint_schema=DATABASE() AND t.table_name IN('rank_seasons','user_season_rank_results','matches') AND t.constraint_type='CHECK'),'')),256) INTO @sporthub_actual_season_schema_sha256;
  -- END SCHEMA FINGERPRINT
  IF @sporthub_actual_season_schema_sha256<>'__REVIEWED_SCHEMA_SHA256__' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Schema drift since strict review/restore. No adoption or automatic repair.';
  END IF;
  IF (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN('rank_seasons','user_season_rank_results') AND table_type='BASE TABLE' AND engine='InnoDB')<>2
    OR EXISTS(SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN('rank_seasons','user_season_rank_results') AND table_comment NOT IN('','SportHub rank seasons phase12 v1; ADOPTED_EXISTING_SCHEMA')) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Unknown/fresh version marker. Refusing to overwrite origin or adopt unreviewed schema.';
  END IF;
  SELECT COUNT(*) INTO v_owned FROM information_schema.tables WHERE table_schema=DATABASE()
    AND table_name IN('rank_seasons','user_season_rank_results') AND table_comment='SportHub rank seasons phase12 v1; ADOPTED_EXISTING_SCHEMA';
  IF v_owned=2 THEN
    DO RELEASE_LOCK('sporthub.rank-seasons.phase12'); SET v_lock=0;
    SET SESSION group_concat_max_len=v_old_concat;
    SELECT 'ALREADY_ADOPTED_EXISTING_SCHEMA' migration_status;
    LEAVE adopt_body;
  END IF;
  IF EXISTS(SELECT 1 FROM rank_seasons) OR EXISTS(SELECT 1 FROM user_season_rank_results)
    OR EXISTS(SELECT 1 FROM matches WHERE rank_season_id IS NOT NULL) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Existing Season data/bindings need a separate policy review. No adoption.';
  END IF;
  -- ALL definitions were strictly compared by the renderer and re-attested above; only origin changes.
  ALTER TABLE rank_seasons COMMENT='SportHub rank seasons phase12 v1; ADOPTED_EXISTING_SCHEMA';
  ALTER TABLE user_season_rank_results COMMENT='SportHub rank seasons phase12 v1; ADOPTED_EXISTING_SCHEMA';
  DO RELEASE_LOCK('sporthub.rank-seasons.phase12'); SET v_lock=0;
  SET SESSION group_concat_max_len=v_old_concat;
  SELECT 'ADOPTED_EXISTING_SCHEMA' migration_status,IF(v_owned=1,'RECOVERED_PARTIAL_ADOPTION','UNVERSIONED_EXISTING_SCHEMA') previous_state;
END$$
DELIMITER ;
CALL sporthub_rank_seasons_adopt_v1();
DROP PROCEDURE sporthub_rank_seasons_adopt_v1;
