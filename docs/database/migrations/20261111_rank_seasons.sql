-- Phase 0-2 ONLY: definitions/snapshots/nullable Match FK; NEVER reset or backfill Elo/history.
-- MySQL >= 8.0.16. Only the explicitly authorized sporthub_j2ee_testing schema is accepted.
-- Backup + TEST RESTORE before applying to a populated test schema. Stop all app/DDL writers.
-- Fresh session, no pending transaction, stop on error; never --force or disable FK checks.
-- Set @sporthub_season_migration_confirm='SEASON_SCHEMA_BACKUP_VERIFIED' after those steps.
-- DDL implicitly commits: all preflight runs first, but the WHOLE script is NOT atomic.
-- A failed later DDL may leave versioned tables; rerun verifies their structure before continuing.
SET @season_guard_sql=IF(DATABASE()='sporthub_j2ee_testing'
  AND COALESCE(@sporthub_season_migration_confirm,'')='SEASON_SCHEMA_BACKUP_VERIFIED'
  AND @@foreign_key_checks=1 AND LEFT(VERSION(),2)='8.',
  'DO 0','SELECT CAST(''STOP: only reviewed sporthub_j2ee_testing, MySQL 8, backup confirmation and FK checks enabled'' AS JSON)');
PREPARE season_guard FROM @season_guard_sql;
EXECUTE season_guard;
DEALLOCATE PREPARE season_guard;
DELIMITER $$
DROP PROCEDURE IF EXISTS sporthub_rank_seasons_phase12$$
CREATE PROCEDURE sporthub_rank_seasons_phase12()
BEGIN
  DECLARE v_count INT DEFAULT 0;
  DECLARE v_seasons BOOLEAN DEFAULT FALSE;
  DECLARE v_results BOOLEAN DEFAULT FALSE;
  DECLARE v_match_column BOOLEAN DEFAULT FALSE;
  DECLARE v_lock INT DEFAULT 0;
  DECLARE v_expression TEXT;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    IF v_lock=1 THEN DO RELEASE_LOCK('sporthub.rank-seasons.phase12'); END IF;
    RESIGNAL;
  END;
  IF DATABASE()<>'sporthub_j2ee_testing' OR DATABASE() IS NULL OR @@foreign_key_checks<>1
    OR COALESCE(@sporthub_season_migration_confirm,'')<>'SEASON_SCHEMA_BACKUP_VERIFIED' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Wrong database/confirmation/FK setting. No business table changed.';
  END IF;
  IF LEFT(VERSION(),2)<>'8.' OR (SUBSTRING_INDEX(SUBSTRING_INDEX(VERSION(),'.',2),'.',-1)='0'
    AND CAST(SUBSTRING_INDEX(SUBSTRING_INDEX(VERSION(),'.',3),'.',-1) AS UNSIGNED)<16) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='MySQL 8.0.16+ with enforced CHECK constraints is required.';
  END IF;
  SELECT GET_LOCK('sporthub.rank-seasons.phase12',5) INTO v_lock;
  IF COALESCE(v_lock,0)<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Another Season migration is running.'; END IF;

  SELECT COUNT(*) INTO v_count FROM information_schema.tables WHERE table_schema=DATABASE()
    AND table_name IN ('sports','users','matches','user_sport_ranks','match_participants')
    AND table_type='BASE TABLE' AND engine='InnoDB';
  IF v_count<>5 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='BLOCKED: prepare and review core Rank/Match/History InnoDB schema first. No business table changed.'; END IF;
  SELECT COUNT(*) INTO v_count FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name IN ('sports','users','matches','user_sport_ranks','match_participants') AND column_name='id'
    AND data_type='bigint' AND column_type NOT LIKE '%unsigned%' AND is_nullable='NO' AND column_key='PRI';
  IF v_count<>5 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Core IDs must be signed BIGINT primary keys, matching JPA. No type conversion is performed.'; END IF;
  SELECT COUNT(DISTINCT table_name) INTO v_count FROM (
    SELECT table_name,index_name FROM information_schema.statistics WHERE table_schema=DATABASE()
      AND table_name IN ('sports','users','matches') GROUP BY table_name,index_name
      HAVING COUNT(*)=1 AND MIN(non_unique)=0 AND MIN(column_name)='id' AND COUNT(sub_part)=0
  ) parent_keys;
  IF v_count<3 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Parent IDs need full single-column unique/primary indexes.'; END IF;
  SELECT COUNT(*) INTO v_count FROM (
    SELECT 'user_sport_ranks' t,'user_id' c,'users' p UNION ALL SELECT 'user_sport_ranks','sport_id','sports'
    UNION ALL SELECT 'match_participants','match_id','matches'
    UNION ALL SELECT 'match_participants','user_id','users'
    UNION ALL SELECT 'match_participants','tournament_team_id','tournament_teams'
  ) expected WHERE NOT EXISTS(SELECT 1 FROM information_schema.key_column_usage k
    WHERE k.table_schema=DATABASE() AND k.table_name=expected.t AND k.column_name=expected.c
      AND k.referenced_table_schema=DATABASE() AND k.referenced_table_name=expected.p AND k.referenced_column_name='id');
  IF v_count<>0 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Required Rank/History FKs missing. Reconcile the core schema before Season migration.'; END IF;
  IF EXISTS(SELECT 1 FROM user_sport_ranks r LEFT JOIN users u ON u.id=r.user_id LEFT JOIN sports s ON s.id=r.sport_id WHERE u.id IS NULL OR s.id IS NULL)
    OR EXISTS(SELECT 1 FROM match_participants p LEFT JOIN matches m ON m.id=p.match_id LEFT JOIN users u ON u.id=p.user_id LEFT JOIN tournament_teams t ON t.id=p.tournament_team_id WHERE m.id IS NULL OR u.id IS NULL OR t.id IS NULL) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Legacy Rank/History orphan detected. No repair, reset or backfill performed.';
  END IF;
  IF NOT EXISTS(SELECT 1 FROM (SELECT index_name FROM information_schema.statistics
    WHERE table_schema=DATABASE() AND table_name='user_sport_ranks' GROUP BY index_name
    HAVING MIN(non_unique)=0 AND GROUP_CONCAT(column_name ORDER BY seq_in_index)='user_id,sport_id') x) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Existing unique rank(user_id,sport_id) is required.';
  END IF;

  SET v_seasons=EXISTS(SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='rank_seasons');
  SET v_results=EXISTS(SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='user_season_rank_results');
  SET v_match_column=EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='matches' AND column_name='rank_season_id');
  IF (v_results AND NOT v_seasons) OR (v_match_column AND NOT v_seasons) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Unowned/partial Season schema: child exists without versioned parent. Reconcile manually.';
  END IF;
  IF EXISTS(SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE()
    AND table_name IN ('rank_seasons','user_season_rank_results')
    AND (engine<>'InnoDB' OR table_type<>'BASE TABLE' OR table_comment NOT IN('SportHub rank seasons phase12 v1','SportHub rank seasons phase12 v1; ADOPTED_EXISTING_SCHEMA'))) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Existing Season table lacks the expected version/engine. No adoption or overwrite.';
  END IF;
  -- Never finish partial adoption through the fresh CREATE path or mislabel mixed origins.
  IF EXISTS(SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE()
    AND table_name IN('rank_seasons','user_season_rank_results') AND table_comment='SportHub rank seasons phase12 v1; ADOPTED_EXISTING_SCHEMA')
    AND ((SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()
      AND table_name IN('rank_seasons','user_season_rank_results') AND table_comment='SportHub rank seasons phase12 v1; ADOPTED_EXISTING_SCHEMA')<>2 OR NOT v_match_column) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Partial/mixed adoption origin. Recover via reviewed adoption flow; no fresh CREATE.';
  END IF;
  -- Validate every existing new column, including nullable/type/default-sensitive fields.
  SELECT COUNT(*) INTO v_count FROM (
    SELECT 'rank_seasons' t,'id' c,'bigint' typ,'NO' nul,0 len,0 prec,0 scale UNION ALL
    SELECT 'rank_seasons','sport_id','bigint','NO',0,0,0 UNION ALL
    SELECT 'rank_seasons','season_number','int','NO',0,0,0 UNION ALL
    SELECT 'rank_seasons','name','varchar','NO',150,0,0 UNION ALL
    SELECT 'rank_seasons','start_at','datetime','NO',0,0,6 UNION ALL
    SELECT 'rank_seasons','end_at','datetime','NO',0,0,6 UNION ALL
    SELECT 'rank_seasons','status','varchar','NO',20,0,0 UNION ALL
    SELECT 'rank_seasons','reset_ratio','decimal','NO',0,3,2 UNION ALL
    SELECT 'rank_seasons','closed_at','datetime','YES',0,0,6 UNION ALL
    SELECT 'rank_seasons','created_at','datetime','NO',0,0,6 UNION ALL
    SELECT 'rank_seasons','updated_at','datetime','NO',0,0,6 UNION ALL
    SELECT 'rank_seasons','version','bigint','NO',0,0,0 UNION ALL
    SELECT 'rank_seasons','active_sport_id','bigint','YES',0,0,0 UNION ALL
    SELECT 'user_season_rank_results','id','bigint','NO',0,0,0 UNION ALL
    SELECT 'user_season_rank_results','season_id','bigint','NO',0,0,0 UNION ALL
    SELECT 'user_season_rank_results','user_id','bigint','NO',0,0,0 UNION ALL
    SELECT 'user_season_rank_results','final_rating','int','NO',0,0,0 UNION ALL
    SELECT 'user_season_rank_results','final_tier','varchar','NO',30,0,0 UNION ALL
    SELECT 'user_season_rank_results','final_position','int','NO',0,0,0 UNION ALL
    SELECT 'user_season_rank_results','ranked_matches','int','NO',0,0,0 UNION ALL
    SELECT 'user_season_rank_results','wins','int','NO',0,0,0 UNION ALL
    SELECT 'user_season_rank_results','losses','int','NO',0,0,0 UNION ALL
    SELECT 'user_season_rank_results','draws','int','NO',0,0,0 UNION ALL
    SELECT 'user_season_rank_results','next_season_initial_rating','int','NO',0,0,0 UNION ALL
    SELECT 'user_season_rank_results','archived_at','datetime','NO',0,0,6
  ) expected WHERE ((expected.t='rank_seasons' AND v_seasons) OR (expected.t='user_season_rank_results' AND v_results))
    AND NOT EXISTS(SELECT 1 FROM information_schema.columns c WHERE c.table_schema=DATABASE()
      AND c.table_name=expected.t AND c.column_name=expected.c AND c.data_type=expected.typ
      AND c.column_type NOT LIKE '%unsigned%' AND c.is_nullable=expected.nul
      AND (expected.len=0 OR c.character_maximum_length=expected.len)
      AND (expected.prec=0 OR c.numeric_precision=expected.prec)
      AND (expected.typ<>'decimal' OR c.numeric_scale=expected.scale)
      AND (expected.typ<>'datetime' OR c.datetime_precision=expected.scale)
      AND (expected.c<>'id' OR (c.column_key='PRI' AND c.extra LIKE '%auto_increment%')));
  IF v_count<>0 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Existing Season columns/types differ from migration v1. No table changed.'; END IF;
  IF v_seasons THEN
    IF (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='rank_seasons')<>13 THEN
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Unexpected rank_seasons columns. Review schema drift.';
    END IF;
    -- INFORMATION_SCHEMA may escape the literal quotes (one or more backslashes).
    SELECT LOWER(REGEXP_REPLACE(REPLACE(REPLACE(REPLACE(generation_expression,CHAR(92),''),'_utf8mb4',''),'_utf8mb3',''),'[[:space:]`()]+','')) INTO v_expression
      FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='rank_seasons' AND column_name='active_sport_id' AND extra LIKE '%GENERATED%';
    IF v_expression IS NULL OR v_expression<>'casewhenstatusin''active'',''closing''thensport_idelsenullend' THEN
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Live season generated key differs from v1. No duplicate-active protection assumed.';
    END IF;
    IF NOT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='rank_seasons' AND column_name='status' AND column_default='UPCOMING')
      OR NOT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='rank_seasons' AND column_name='reset_ratio' AND column_default='0.50') THEN
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Existing Season defaults differ from v1.';
    END IF;
  END IF;
  IF v_results AND (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='user_season_rank_results')<>12 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Unexpected snapshot columns. Review schema drift.';
  END IF;
  SELECT COUNT(*) INTO v_count FROM (
    SELECT 'rank_seasons' t,'version' c UNION ALL
    SELECT 'user_season_rank_results','ranked_matches' UNION ALL
    SELECT 'user_season_rank_results','wins' UNION ALL
    SELECT 'user_season_rank_results','losses' UNION ALL
    SELECT 'user_season_rank_results','draws'
  ) expected WHERE ((expected.t='rank_seasons' AND v_seasons) OR (expected.t='user_season_rank_results' AND v_results))
    AND NOT EXISTS(SELECT 1 FROM information_schema.columns c WHERE c.table_schema=DATABASE()
      AND c.table_name=expected.t AND c.column_name=expected.c AND c.column_default='0');
  IF v_count<>0 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Season version/counter defaults differ from v1.'; END IF;
  SELECT COUNT(*) INTO v_count FROM (
    SELECT 'rank_seasons' t,'uk_season_sport_number' n,'sport_id,season_number' cols,0 nu UNION ALL
    SELECT 'rank_seasons','uk_season_live_sport','active_sport_id',0 UNION ALL
    SELECT 'rank_seasons','idx_season_sport_window','sport_id,start_at,end_at',1 UNION ALL
    SELECT 'rank_seasons','idx_season_status_window','status,start_at,end_at',1 UNION ALL
    SELECT 'user_season_rank_results','uk_season_result_user','season_id,user_id',0 UNION ALL
    SELECT 'user_season_rank_results','idx_season_result_position','season_id,final_position,user_id',1 UNION ALL
    SELECT 'user_season_rank_results','idx_season_result_user','user_id,season_id',1
  ) expected WHERE ((expected.t='rank_seasons' AND v_seasons) OR (expected.t='user_season_rank_results' AND v_results))
    AND NOT EXISTS(SELECT 1 FROM information_schema.statistics s WHERE s.table_schema=DATABASE()
      AND s.table_name=expected.t AND s.index_name=expected.n GROUP BY s.index_name
      HAVING MIN(s.non_unique)=expected.nu AND GROUP_CONCAT(s.column_name ORDER BY s.seq_in_index)=expected.cols AND COUNT(s.sub_part)=0);
  IF v_count<>0 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Existing Season indexes are incomplete/different. No automatic replacement.'; END IF;
  SELECT COUNT(*) INTO v_count FROM (
    SELECT 'rank_seasons' t,'fk_rank_season_sport' n,'sport_id' c,'sports' p UNION ALL
    SELECT 'user_season_rank_results','fk_season_result_season','season_id','rank_seasons' UNION ALL
    SELECT 'user_season_rank_results','fk_season_result_user','user_id','users'
  ) expected WHERE ((expected.t='rank_seasons' AND v_seasons) OR (expected.t='user_season_rank_results' AND v_results))
    AND NOT EXISTS(SELECT 1 FROM information_schema.key_column_usage k JOIN information_schema.referential_constraints r
      ON r.constraint_schema=k.constraint_schema AND r.constraint_name=k.constraint_name AND r.table_name=k.table_name
      WHERE k.table_schema=DATABASE() AND k.table_name=expected.t AND k.constraint_name=expected.n
        AND k.column_name=expected.c AND k.referenced_table_schema=DATABASE() AND k.referenced_table_name=expected.p
        AND k.referenced_column_name='id' AND r.delete_rule IN ('RESTRICT','NO ACTION') AND r.update_rule IN ('RESTRICT','NO ACTION'));
  IF v_count<>0 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Existing Season FK differs from v1. No cascade/action replacement.'; END IF;
  IF (v_seasons AND NOT EXISTS(SELECT 1 FROM information_schema.table_constraints WHERE constraint_schema=DATABASE() AND table_name='rank_seasons' AND constraint_name='ck_rank_season_definition' AND constraint_type='CHECK' AND enforced='YES'))
    OR (v_results AND NOT EXISTS(SELECT 1 FROM information_schema.table_constraints WHERE constraint_schema=DATABASE() AND table_name='user_season_rank_results' AND constraint_name='ck_season_result_values' AND constraint_type='CHECK' AND enforced='YES')) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Enforced Season CHECK constraints missing.';
  END IF;
  IF EXISTS(SELECT 1 FROM information_schema.table_constraints WHERE constraint_schema=DATABASE()
    AND ((constraint_name IN ('fk_rank_season_sport','ck_rank_season_definition') AND NOT v_seasons)
      OR (constraint_name IN ('fk_season_result_season','fk_season_result_user','ck_season_result_values') AND NOT v_results))) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Season constraint name collision. No business table changed.';
  END IF;
  IF v_match_column THEN
    IF NOT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='matches'
      AND column_name='rank_season_id' AND column_type='bigint' AND is_nullable='YES' AND extra='') THEN
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Existing matches.rank_season_id is incompatible.';
    END IF;
    IF EXISTS(SELECT 1 FROM matches m LEFT JOIN rank_seasons s ON s.id=m.rank_season_id WHERE m.rank_season_id IS NOT NULL AND s.id IS NULL) THEN
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Orphan Match season binding. No repair/backfill performed.';
    END IF;
    IF (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema=DATABASE() AND table_name='matches'
      AND column_name='rank_season_id' AND referenced_table_name IS NOT NULL)<>1
      OR NOT EXISTS(SELECT 1 FROM information_schema.key_column_usage k JOIN information_schema.referential_constraints r
        ON r.constraint_schema=k.constraint_schema AND r.table_name=k.table_name AND r.constraint_name=k.constraint_name
        WHERE k.table_schema=DATABASE() AND k.table_name='matches' AND k.constraint_name='fk_match_rank_season'
        AND k.column_name='rank_season_id' AND k.referenced_table_schema=DATABASE() AND k.referenced_table_name='rank_seasons'
        AND k.referenced_column_name='id' AND r.delete_rule IN('RESTRICT','NO ACTION') AND r.update_rule IN('RESTRICT','NO ACTION')) THEN
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Existing Match Season column has no correct FK. Reconcile partial schema manually.';
    END IF;
    IF NOT EXISTS(SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='matches'
      AND index_name='idx_matches_rank_season' AND seq_in_index=1 AND column_name='rank_season_id' AND sub_part IS NULL) THEN
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Existing Match Season index differs from v1.';
    END IF;
  ELSE
    IF EXISTS(SELECT 1 FROM information_schema.table_constraints WHERE constraint_schema=DATABASE() AND constraint_name='fk_match_rank_season')
      OR EXISTS(SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='matches' AND index_name='idx_matches_rank_season') THEN
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Match Season FK/index name collision. No table changed.';
    END IF;
  END IF;

  -- END OF PREFLIGHT. Never CREATE/ALTER business tables above this line.
  IF NOT v_seasons THEN
    CREATE TABLE rank_seasons (
      id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
      sport_id BIGINT NOT NULL,
      season_number INT NOT NULL,
      name VARCHAR(150) NOT NULL,
      start_at DATETIME(6) NOT NULL,
      end_at DATETIME(6) NOT NULL,
      status VARCHAR(20) NOT NULL DEFAULT 'UPCOMING',
      reset_ratio DECIMAL(3,2) NOT NULL DEFAULT 0.50,
      closed_at DATETIME(6) NULL,
      created_at DATETIME(6) NOT NULL,
      updated_at DATETIME(6) NOT NULL,
      version BIGINT NOT NULL DEFAULT 0,
      active_sport_id BIGINT GENERATED ALWAYS AS (CASE WHEN status IN ('ACTIVE','CLOSING') THEN sport_id ELSE NULL END) VIRTUAL,
      CONSTRAINT uk_season_sport_number UNIQUE(sport_id,season_number),
      CONSTRAINT uk_season_live_sport UNIQUE(active_sport_id),
      INDEX idx_season_sport_window(sport_id,start_at,end_at),
      INDEX idx_season_status_window(status,start_at,end_at),
      CONSTRAINT fk_rank_season_sport FOREIGN KEY(sport_id) REFERENCES sports(id) ON DELETE RESTRICT ON UPDATE RESTRICT,
      CONSTRAINT ck_rank_season_definition CHECK(season_number>0 AND start_at<end_at AND reset_ratio=0.50 AND version>=0 AND status IN ('UPCOMING','ACTIVE','CLOSING','CLOSED') AND ((status='CLOSED' AND closed_at IS NOT NULL) OR (status<>'CLOSED' AND closed_at IS NULL)))
    ) ENGINE=InnoDB COMMENT='SportHub rank seasons phase12 v1';
  END IF;
  IF NOT v_results THEN
    CREATE TABLE user_season_rank_results (
      id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
      season_id BIGINT NOT NULL,
      user_id BIGINT NOT NULL,
      final_rating INT NOT NULL,
      final_tier VARCHAR(30) NOT NULL,
      final_position INT NOT NULL,
      ranked_matches INT NOT NULL DEFAULT 0,
      wins INT NOT NULL DEFAULT 0,
      losses INT NOT NULL DEFAULT 0,
      draws INT NOT NULL DEFAULT 0,
      next_season_initial_rating INT NOT NULL,
      archived_at DATETIME(6) NOT NULL,
      CONSTRAINT uk_season_result_user UNIQUE(season_id,user_id),
      INDEX idx_season_result_position(season_id,final_position,user_id),
      INDEX idx_season_result_user(user_id,season_id),
      CONSTRAINT fk_season_result_season FOREIGN KEY(season_id) REFERENCES rank_seasons(id) ON DELETE RESTRICT ON UPDATE RESTRICT,
      CONSTRAINT fk_season_result_user FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE RESTRICT ON UPDATE RESTRICT,
      CONSTRAINT ck_season_result_values CHECK(final_rating>=0 AND final_position>0 AND ranked_matches>=0 AND wins>=0 AND losses>=0 AND draws>=0 AND ranked_matches=wins+losses+draws AND next_season_initial_rating=FLOOR(final_rating*0.50))
    ) ENGINE=InnoDB COMMENT='SportHub rank seasons phase12 v1';
  END IF;
  IF NOT v_match_column THEN
    ALTER TABLE matches ADD COLUMN rank_season_id BIGINT NULL,
      ADD INDEX idx_matches_rank_season(rank_season_id),
      ADD CONSTRAINT fk_match_rank_season FOREIGN KEY(rank_season_id) REFERENCES rank_seasons(id) ON DELETE RESTRICT ON UPDATE RESTRICT;
  END IF;
  DO RELEASE_LOCK('sporthub.rank-seasons.phase12');
  SET v_lock=0;
  SELECT IF(v_seasons AND v_results AND v_match_column,'ALREADY_APPLIED','FRESHLY_APPLIED') migration_status,
    IF((SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN('rank_seasons','user_season_rank_results') AND table_comment='SportHub rank seasons phase12 v1; ADOPTED_EXISTING_SCHEMA')=2,
      'ADOPTED_EXISTING_SCHEMA','FRESHLY_APPLIED') schema_origin;
END$$
DELIMITER ;
CALL sporthub_rank_seasons_phase12();
DROP PROCEDURE sporthub_rank_seasons_phase12;
