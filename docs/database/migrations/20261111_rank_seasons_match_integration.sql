-- Phase 3B1, additive ONLY. Existing rows retain NULL admission/current-season fields.
-- Only sporthub_j2ee_testing; backup + successful restore evidence and stopped writers required.
-- No DML/backfill/reset, DROP business table, FK toggle or ddl-auto. DDL commits separately.
SET @season_match_guard_sql=IF(DATABASE()='sporthub_j2ee_testing' AND @@foreign_key_checks=1
 AND @sporthub_season_match_confirm='BACKUP_RESTORE_VERIFIED_WRITERS_STOPPED',
 'DO 0','SELECT CAST(''STOP: wrong test database/FK setting or missing reviewed backup/restore/writer confirmation'' AS JSON)');
PREPARE season_match_guard FROM @season_match_guard_sql;
EXECUTE season_match_guard;
DEALLOCATE PREPARE season_match_guard;
DELIMITER $$
DROP PROCEDURE IF EXISTS sporthub_season_match_v1$$
CREATE PROCEDURE sporthub_season_match_v1()
BEGIN
 DECLARE v_lock INT DEFAULT 0;
 DECLARE v_match INT DEFAULT 0;
 DECLARE v_rank INT DEFAULT 0;
 DECLARE v_receipt INT DEFAULT 0;
 DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN
  IF v_lock=1 THEN DO RELEASE_LOCK('sporthub.rank-seasons.phase12'); END IF;
  RESIGNAL;
 END;
 IF DATABASE()<>'sporthub_j2ee_testing' OR DATABASE() IS NULL OR @@foreign_key_checks<>1
  OR COALESCE(@sporthub_season_match_confirm,'')<>'BACKUP_RESTORE_VERIFIED_WRITERS_STOPPED'
  OR LEFT(VERSION(),2)<>'8.' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Wrong target/confirmation/MySQL version; no business DDL.'; END IF;
 SELECT GET_LOCK('sporthub.rank-seasons.phase12',5) INTO v_lock;
 IF COALESCE(v_lock,0)<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Another Season schema runner is active.'; END IF;
 IF EXISTS(SELECT 1 FROM information_schema.processlist WHERE db=DATABASE() AND id<>CONNECTION_ID() AND command<>'Sleep')
 OR EXISTS(SELECT 1 FROM information_schema.innodb_trx t JOIN information_schema.processlist p ON p.id=t.trx_mysql_thread_id WHERE p.db=DATABASE() AND p.id<>CONNECTION_ID()) THEN
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Other active writer/transaction; stop and recheck.';
 END IF;
 IF (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN('matches','user_sport_ranks','rank_seasons','user_season_rank_results','sports','tournament_teams') AND engine='InnoDB' AND table_type='BASE TABLE')<>6 THEN
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Core InnoDB schema is missing; no bootstrap or conversion allowed.';
 END IF;
 IF (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN('rank_seasons','user_season_rank_results') AND table_comment IN('SportHub rank seasons phase12 v1','SportHub rank seasons phase12 v1; ADOPTED_EXISTING_SCHEMA'))<>2 THEN
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Phase 2 schema has not been reviewed/versioned.';
 END IF;
 IF (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name IN('matches','user_sport_ranks','rank_seasons','sports','tournament_teams') AND column_name='id' AND column_type='bigint' AND column_key='PRI' AND is_nullable='NO')<>5 THEN
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Parent keys must be signed BIGINT PKs.';
 END IF;
 SELECT COUNT(*) INTO v_match FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='matches' AND column_name IN('start_sport_id','ranked_at_start');
 SELECT COUNT(*) INTO v_rank FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='user_sport_ranks' AND column_name='rank_season_id';
 SELECT COUNT(*) INTO v_receipt FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='rank_season_match_results';
 IF v_match NOT IN(0,2) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Partial Match admission columns; review, never overwrite.'; END IF;
 IF EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND ((table_name='matches' AND column_name IN('start_sport_id','ranked_at_start')) OR (table_name='user_sport_ranks' AND column_name='rank_season_id')) AND (is_nullable<>'YES' OR column_default IS NOT NULL OR extra<>'' OR (column_name='ranked_at_start' AND column_type NOT IN('bit(1)','tinyint(1)')) OR (column_name<>'ranked_at_start' AND column_type<>'bigint'))) THEN
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Existing admission/current-season column definition differs.';
 END IF;
 IF EXISTS(SELECT 1 FROM information_schema.table_constraints WHERE constraint_schema=DATABASE() AND ((constraint_name='fk_match_start_sport' AND (table_name<>'matches' OR v_match=0)) OR (constraint_name='fk_rank_current_season' AND (table_name<>'user_sport_ranks' OR v_rank=0)))) THEN
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Constraint name collision.';
 END IF;
 IF (v_match=0 AND EXISTS(SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='matches' AND index_name='idx_matches_start_sport'))
 OR (v_rank=0 AND EXISTS(SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='user_sport_ranks' AND index_name='idx_rank_current_season')) THEN
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Index name collision.';
 END IF;
 IF EXISTS(SELECT 1 FROM (
  SELECT 'matches' t,'start_sport_id' c,'sports' p,'fk_match_start_sport' fk,'idx_matches_start_sport' idx,v_match n
  UNION ALL SELECT 'user_sport_ranks','rank_season_id','rank_seasons','fk_rank_current_season','idx_rank_current_season',v_rank
 ) x WHERE x.n>0 AND (NOT EXISTS(SELECT 1 FROM information_schema.key_column_usage k JOIN information_schema.referential_constraints r ON r.constraint_schema=k.constraint_schema AND r.table_name=k.table_name AND r.constraint_name=k.constraint_name WHERE k.table_schema=DATABASE() AND k.table_name=x.t AND k.constraint_name=x.fk AND k.column_name=x.c AND k.referenced_table_schema=DATABASE() AND k.referenced_table_name=x.p AND k.referenced_column_name='id' AND r.delete_rule IN('RESTRICT','NO ACTION') AND r.update_rule IN('RESTRICT','NO ACTION')) OR NOT EXISTS(SELECT 1 FROM information_schema.statistics st WHERE st.table_schema=DATABASE() AND st.table_name=x.t AND st.index_name=x.idx GROUP BY st.index_name HAVING COUNT(*)=1 AND MIN(st.column_name)=x.c AND MIN(st.non_unique)=1 AND COUNT(st.sub_part)=0))) THEN
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Existing new FK/index differs or is partial; review required.';
 END IF;
 IF v_receipt=1 THEN
  IF NOT EXISTS(SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='rank_season_match_results' AND engine='InnoDB' AND table_type='BASE TABLE' AND table_comment='SportHub season match receipts v1') OR (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='rank_season_match_results')<>10 THEN
   SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Unknown/partial receipt schema; no adoption or overwrite.';
  END IF;
  IF EXISTS(SELECT 1 FROM (
   SELECT 'id' c,'bigint' typ UNION ALL SELECT 'match_id','bigint' UNION ALL SELECT 'season_id','bigint'
   UNION ALL SELECT 'team1_tournament_team_id','bigint' UNION ALL SELECT 'team2_tournament_team_id','bigint'
   UNION ALL SELECT 'team1_score','int' UNION ALL SELECT 'team2_score','int'
   UNION ALL SELECT 'team1_player_ids','json' UNION ALL SELECT 'team2_player_ids','json' UNION ALL SELECT 'recorded_at','datetime(6)'
  ) x WHERE NOT EXISTS(SELECT 1 FROM information_schema.columns c WHERE c.table_schema=DATABASE() AND c.table_name='rank_season_match_results' AND c.column_name=x.c AND c.column_type=x.typ AND c.is_nullable='NO' AND c.column_default IS NULL AND (x.c<>'id' OR (c.extra='auto_increment' AND c.column_key='PRI')))) THEN
   SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Receipt columns differ from reviewed v1.';
  END IF;
  -- Strict Java metadata attestation also verifies full index/FK/CHECK definitions before rerun.
  IF (SELECT COUNT(*) FROM information_schema.referential_constraints WHERE constraint_schema=DATABASE() AND table_name='rank_season_match_results')<>4 OR NOT EXISTS(SELECT 1 FROM information_schema.table_constraints WHERE constraint_schema=DATABASE() AND table_name='rank_season_match_results' AND constraint_name='ck_season_match_score' AND constraint_type='CHECK' AND enforced='YES') THEN
   SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Receipt constraints are missing/not enforced.';
  END IF;
 END IF;
 -- END PREFLIGHT. Each following DDL is atomic, the entire script is not.
 IF v_match=0 THEN
  ALTER TABLE matches ADD COLUMN start_sport_id BIGINT NULL, ADD COLUMN ranked_at_start BIT(1) NULL,
   ADD INDEX idx_matches_start_sport(start_sport_id),
   ADD CONSTRAINT fk_match_start_sport FOREIGN KEY(start_sport_id) REFERENCES sports(id) ON DELETE RESTRICT ON UPDATE RESTRICT;
 END IF;
 IF v_rank=0 THEN
  ALTER TABLE user_sport_ranks ADD COLUMN rank_season_id BIGINT NULL,
   ADD INDEX idx_rank_current_season(rank_season_id),
   ADD CONSTRAINT fk_rank_current_season FOREIGN KEY(rank_season_id) REFERENCES rank_seasons(id) ON DELETE RESTRICT ON UPDATE RESTRICT;
 END IF;
 IF v_receipt=0 THEN
  CREATE TABLE rank_season_match_results (
   id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
   match_id BIGINT NOT NULL,
   season_id BIGINT NOT NULL,
   team1_tournament_team_id BIGINT NOT NULL,
   team2_tournament_team_id BIGINT NOT NULL,
   team1_score INT NOT NULL,
   team2_score INT NOT NULL,
   team1_player_ids JSON NOT NULL,
   team2_player_ids JSON NOT NULL,
   recorded_at DATETIME(6) NOT NULL,
   CONSTRAINT uk_season_match_receipt UNIQUE(match_id),
   INDEX idx_season_match_replay(season_id,id),
   INDEX idx_season_receipt_team1(team1_tournament_team_id),
   INDEX idx_season_receipt_team2(team2_tournament_team_id),
   CONSTRAINT fk_season_receipt_match FOREIGN KEY(match_id) REFERENCES matches(id) ON DELETE RESTRICT ON UPDATE RESTRICT,
   CONSTRAINT fk_season_receipt_season FOREIGN KEY(season_id) REFERENCES rank_seasons(id) ON DELETE RESTRICT ON UPDATE RESTRICT,
   CONSTRAINT fk_season_receipt_team1 FOREIGN KEY(team1_tournament_team_id) REFERENCES tournament_teams(id) ON DELETE RESTRICT ON UPDATE RESTRICT,
   CONSTRAINT fk_season_receipt_team2 FOREIGN KEY(team2_tournament_team_id) REFERENCES tournament_teams(id) ON DELETE RESTRICT ON UPDATE RESTRICT,
   CONSTRAINT ck_season_match_score CHECK(team1_tournament_team_id<>team2_tournament_team_id AND team1_score>=0 AND team2_score>=0 AND team1_score<>team2_score)
  ) ENGINE=InnoDB COMMENT='SportHub season match receipts v1';
 END IF;
 DO RELEASE_LOCK('sporthub.rank-seasons.phase12');SET v_lock=0;
 SELECT IF(v_match=2 AND v_rank=1 AND v_receipt=1,'ALREADY_APPLIED_MATCH_INTEGRATION_V1','APPLIED_MATCH_INTEGRATION_V1') migration_status;
END$$
DELIMITER ;
CALL sporthub_season_match_v1();
DROP PROCEDURE sporthub_season_match_v1;
