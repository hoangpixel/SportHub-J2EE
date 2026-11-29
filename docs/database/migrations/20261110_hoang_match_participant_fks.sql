-- Manual MySQL 8 / InnoDB migration. No business row is inserted, updated or deleted.
-- Backup and reconcile a TEST clone first; stop application/DDL writers before running.
-- Do not apply to the main database without its owner's explicit approval.
-- Run in a fresh SQL session, stop on error (never --force), no pending transaction.
-- Set @sporthub_history_fk_database to the EXACT reviewed database name and
-- @sporthub_history_fk_confirm='MATCH_HISTORY_FK_BACKUP_VERIFIED' in that session.
-- This confirmation is an operator prerequisite, not an automatic backup/approval.
-- Helper procedure DDL implicitly commits; table changes use ONE atomic InnoDB ALTER.
-- Existing equivalent FKs (under any name/action) and compatible indexes are preserved.
SET @sh_history_guard = IF(DATABASE() IS NOT NULL
  AND DATABASE() NOT IN ('mysql','sys','information_schema','performance_schema')
  AND BINARY DATABASE() = BINARY COALESCE(@sporthub_history_fk_database,'')
  AND COALESCE(@sporthub_history_fk_confirm,'')='MATCH_HISTORY_FK_BACKUP_VERIFIED'
  AND @@foreign_key_checks=1,
  'DO 0',
  'SELECT CAST(''STOP: select the reviewed database, set both history FK confirmation variables, keep FK checks enabled'' AS JSON)');
PREPARE sh_history_guard FROM @sh_history_guard;
EXECUTE sh_history_guard;
DEALLOCATE PREPARE sh_history_guard;

DELIMITER $$
DROP PROCEDURE IF EXISTS sporthub_add_match_history_fks_20261110$$
CREATE PROCEDURE sporthub_add_match_history_fks_20261110()
BEGIN
  DECLARE v_done BOOLEAN DEFAULT FALSE;
  DECLARE v_column VARCHAR(64);
  DECLARE v_parent VARCHAR(64);
  DECLARE v_fk VARCHAR(64);
  DECLARE v_index VARCHAR(64);
  DECLARE v_count INT DEFAULT 0;
  DECLARE v_any INT DEFAULT 0;
  DECLARE v_valid INT DEFAULT 0;
  DECLARE v_lock INT DEFAULT 0;
  DECLARE v_lock_name VARCHAR(64);
  DECLARE v_actions TEXT DEFAULT '';
  DECLARE v_message VARCHAR(128);
  DECLARE relations CURSOR FOR
    SELECT 'match_id', 'matches', 'fk_match_participants_match', 'idx_match_participant_match'
    UNION ALL SELECT 'tournament_team_id', 'tournament_teams',
      'fk_match_participants_tournament_team', 'idx_match_participant_team';
  DECLARE CONTINUE HANDLER FOR NOT FOUND SET v_done=TRUE;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    IF v_lock=1 THEN DO RELEASE_LOCK(v_lock_name); END IF;
    RESIGNAL;
  END;

  IF DATABASE() IS NULL OR BINARY DATABASE()<>BINARY COALESCE(@sporthub_history_fk_database,'')
    OR COALESCE(@sporthub_history_fk_confirm,'')<>'MATCH_HISTORY_FK_BACKUP_VERIFIED'
    OR @@foreign_key_checks<>1 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Database confirmation/FK checks changed; migration refused.';
  END IF;
  SET v_lock_name=CONCAT('sporthub.history-fk:',LEFT(SHA2(DATABASE(),256),32));
  SELECT GET_LOCK(v_lock_name,5) INTO v_lock;
  IF COALESCE(v_lock,0)<>1 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Another History FK migration is running; retry the entire script.';
  END IF;

  SELECT COUNT(*) INTO v_count FROM information_schema.tables
    WHERE table_schema=DATABASE() AND table_name IN ('match_participants','matches','tournament_teams')
      AND table_type='BASE TABLE' AND engine='InnoDB';
  IF v_count<>3 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='All three tables must exist as InnoDB BASE TABLEs. No table changed.';
  END IF;

  -- Long IDs in current JPA schema are signed BIGINT, NOT the conceptual DBML INT.
  -- Reject INT/unsigned/nullability drift; never coerce existing data/column types.
  SELECT COUNT(*) INTO v_count FROM information_schema.columns
    WHERE table_schema=DATABASE() AND data_type='bigint' AND column_type NOT LIKE '%unsigned%'
      AND is_nullable='NO' AND extra NOT LIKE '%GENERATED%'
      AND ((table_name='match_participants' AND column_name IN ('match_id','tournament_team_id'))
        OR (table_name IN ('matches','tournament_teams') AND column_name='id'));
  IF v_count<>4 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Required columns must be NOT NULL signed BIGINT, non-generated, matching current JPA. No table changed.';
  END IF;

  OPEN relations;
  preflight: LOOP
    FETCH relations INTO v_column,v_parent,v_fk,v_index;
    IF v_done THEN LEAVE preflight; END IF;

    -- Parent ID must have its own full single-column unique/primary BTREE index.
    SELECT COUNT(*) INTO v_count FROM (
      SELECT index_name FROM information_schema.statistics
      WHERE table_schema=DATABASE() AND table_name=v_parent
      GROUP BY index_name HAVING COUNT(*)=1 AND MIN(non_unique)=0
        AND MIN(column_name)='id' AND MIN(index_type)='BTREE'
        AND COUNT(sub_part)=0 AND MIN(is_visible)='YES'
    ) parent_keys;
    IF v_count=0 THEN
      SET v_message=CONCAT(v_parent,'.id requires a single-column full unique index. No table changed.');
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT=v_message;
    END IF;

    SELECT COUNT(DISTINCT constraint_name) INTO v_any
      FROM information_schema.key_column_usage
      WHERE table_schema=DATABASE() AND table_name='match_participants'
        AND column_name=v_column AND referenced_table_name IS NOT NULL;
    SELECT COUNT(*) INTO v_valid FROM information_schema.key_column_usage k
      WHERE k.table_schema=DATABASE() AND k.table_name='match_participants' AND k.column_name=v_column
        AND k.ordinal_position=1 AND k.referenced_table_schema=DATABASE()
        AND k.referenced_table_name=v_parent AND k.referenced_column_name='id'
        AND NOT EXISTS (SELECT 1 FROM information_schema.key_column_usage more
          WHERE more.constraint_schema=k.constraint_schema AND more.table_name=k.table_name
            AND more.constraint_name=k.constraint_name AND more.ordinal_position<>1);
    IF v_any<>v_valid OR v_valid>1 THEN
      SET v_message=CONCAT('Conflicting/composite/duplicate FK on ',v_column,'. Reconcile manually; no table changed.');
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT=v_message;
    END IF;

    -- Check even when an FK already exists (e.g. historical import with checks off).
    SET @sh_history_sql=CONCAT('SELECT COUNT(*) INTO @sh_history_orphans FROM match_participants p LEFT JOIN ',
      v_parent,' parent ON parent.id=p.',v_column,' WHERE parent.id IS NULL');
    PREPARE sh_history_stmt FROM @sh_history_sql;
    EXECUTE sh_history_stmt;
    DEALLOCATE PREPARE sh_history_stmt;
    IF @sh_history_orphans<>0 THEN
      SET v_message=CONCAT('Orphan data on ',v_column,': ',@sh_history_orphans,'. No rows repaired; no table changed.');
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT=v_message;
    END IF;

    SELECT COUNT(*) INTO v_count FROM information_schema.statistics
      WHERE table_schema=DATABASE() AND table_name='match_participants'
        AND seq_in_index=1 AND column_name=v_column AND sub_part IS NULL
        AND index_type='BTREE' AND is_visible='YES';
    IF v_count=0 THEN
      IF EXISTS(SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE()
        AND table_name='match_participants' AND LOWER(index_name)=LOWER(v_index)) THEN
        SET v_message=CONCAT('Index name collision: ',v_index,'. No table changed.');
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT=v_message;
      END IF;
      SET v_actions=CONCAT_WS(', ',NULLIF(v_actions,''),CONCAT('ADD INDEX `',v_index,'` (`',v_column,'`)'));
    END IF;
    IF v_valid=0 THEN
      IF EXISTS(SELECT 1 FROM information_schema.table_constraints
        WHERE constraint_schema=DATABASE() AND LOWER(constraint_name)=LOWER(v_fk)) THEN
        SET v_message=CONCAT('Constraint name collision: ',v_fk,'. No table changed.');
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT=v_message;
      END IF;
      SET v_actions=CONCAT_WS(', ',NULLIF(v_actions,''),CONCAT('ADD CONSTRAINT `',v_fk,
        '` FOREIGN KEY (`',v_column,'`) REFERENCES `',v_parent,'` (`id`) ON DELETE RESTRICT ON UPDATE RESTRICT'));
    END IF;
  END LOOP;
  CLOSE relations;

  -- ALL relations passed before the first business-table DDL.
  IF v_actions<>'' THEN
    SET @sh_history_sql=CONCAT('ALTER TABLE match_participants ',v_actions);
    PREPARE sh_history_stmt FROM @sh_history_sql;
    EXECUTE sh_history_stmt;
    DEALLOCATE PREPARE sh_history_stmt;
    SELECT 'APPLIED_MATCH_HISTORY_FKS' migration_status;
  ELSE
    SELECT 'ALREADY_PRESENT_MATCH_HISTORY_FKS' migration_status;
  END IF;
  SELECT k.constraint_name,k.column_name,k.referenced_table_name,k.referenced_column_name,
    r.delete_rule,r.update_rule FROM information_schema.key_column_usage k
    JOIN information_schema.referential_constraints r
      ON r.constraint_schema=k.constraint_schema AND r.constraint_name=k.constraint_name AND r.table_name=k.table_name
    WHERE k.table_schema=DATABASE() AND k.table_name='match_participants'
      AND k.column_name IN ('match_id','tournament_team_id') AND k.referenced_table_name IS NOT NULL;
  DO RELEASE_LOCK(v_lock_name);
  SET v_lock=0;
END$$
DELIMITER ;
CALL sporthub_add_match_history_fks_20261110();
DROP PROCEDURE sporthub_add_match_history_fks_20261110;
