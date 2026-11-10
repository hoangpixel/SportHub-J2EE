-- Manual MySQL 8 migration. Run on a backed-up NON-production clone first.
-- Existing Hibernate schema uses signed BIGINT IDs (same requirement as 20261104_google_support.sql).
-- DBML uses int conceptually; do not apply this script to INT-ID schemas without adapting ALL FK types.
-- No rows are removed. DDL implicitly commits. Stop application writers before applying.
-- Canonical Match column names follow sporthub.dbml; Java property/JSON names remain compatible.
-- Preflight ALL column pairs, ID types and required constraints BEFORE any table DDL.
-- Renames use ONE atomic InnoDB ALTER. The entire script is NOT one transaction.
DELIMITER $$
DROP PROCEDURE IF EXISTS sporthub_prepare_rank_match$$
CREATE PROCEDURE sporthub_prepare_rank_match()
BEGIN
  DECLARE invalid_count INT DEFAULT 0;
  IF DATABASE() IS NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Select the intended database before migration.';
  END IF;

  SELECT COUNT(*) INTO invalid_count FROM (
    SELECT 'team1_tournament_team_id' legacy_name, 'tournament_team1_id' canonical_name
    UNION ALL SELECT 'team2_tournament_team_id', 'tournament_team2_id'
    UNION ALL SELECT 'result_entered_by', 'result_recorded_by'
    UNION ALL SELECT 'result_entered_at', 'result_recorded_at'
  ) pairs WHERE (SELECT COUNT(*) FROM information_schema.columns c
    WHERE c.table_schema = DATABASE() AND c.table_name = 'matches'
      AND c.column_name IN (pairs.legacy_name, pairs.canonical_name)) <> 1;
  IF invalid_count <> 0 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Each Match column pair must have exactly one legacy or canonical column. No table changed.';
  END IF;

  SELECT COUNT(*) INTO invalid_count FROM information_schema.tables
    WHERE table_schema = DATABASE() AND table_name IN ('users','sports','matches') AND engine = 'InnoDB';
  IF invalid_count <> 3 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'users, sports and matches must exist and use InnoDB. No table changed.';
  END IF;
  SELECT COUNT(*) INTO invalid_count FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name IN ('users','sports') AND column_name = 'id'
      AND data_type = 'bigint' AND column_type NOT LIKE '%unsigned%' AND column_key = 'PRI' AND is_nullable = 'NO';
  IF invalid_count <> 2 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Parent IDs must be signed BIGINT primary keys. Adapt FK types explicitly for INT schemas.';
  END IF;

  SELECT COUNT(*) INTO invalid_count FROM (
    SELECT 'tournament_id' child_name, 'tournament_id' alternate_name, 'tournaments' parent_name
    UNION ALL SELECT 'round_id','round_id','tournament_rounds'
    UNION ALL SELECT 'court_id','court_id','courts'
    UNION ALL SELECT 'team1_tournament_team_id','tournament_team1_id','tournament_teams'
    UNION ALL SELECT 'team2_tournament_team_id','tournament_team2_id','tournament_teams'
    UNION ALL SELECT 'winner_tournament_team_id','winner_tournament_team_id','tournament_teams'
    UNION ALL SELECT 'next_match_id','next_match_id','matches'
    UNION ALL SELECT 'result_entered_by','result_recorded_by','users'
  ) expected WHERE NOT EXISTS (SELECT 1 FROM information_schema.key_column_usage k
    WHERE k.table_schema = DATABASE() AND k.table_name = 'matches'
      AND k.column_name IN (expected.child_name, expected.alternate_name)
      AND k.referenced_table_schema = DATABASE() AND k.referenced_table_name = expected.parent_name
      AND k.referenced_column_name = 'id');
  IF invalid_count <> 0 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Expected Match foreign keys are missing. Reconcile schema before migration.';
  END IF;
  SELECT COUNT(*) INTO invalid_count FROM (
    SELECT index_name FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'matches'
    GROUP BY index_name HAVING MIN(non_unique) = 0
      AND GROUP_CONCAT(column_name ORDER BY seq_in_index) = 'round_id,match_number'
  ) match_unique;
  IF invalid_count = 0 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Match unique(round_id,match_number) is missing. No table changed.';
  END IF;
  SELECT COUNT(*) INTO invalid_count FROM (
    SELECT index_name FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'matches'
    GROUP BY index_name HAVING GROUP_CONCAT(column_name ORDER BY seq_in_index) = 'court_id,scheduled_start_at,scheduled_end_at'
      OR GROUP_CONCAT(column_name ORDER BY seq_in_index) LIKE 'court_id,scheduled_start_at,scheduled_end_at,%'
  ) match_schedule_index;
  IF invalid_count = 0 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Match court schedule index is missing. No table changed.';
  END IF;

  IF EXISTS (SELECT 1 FROM information_schema.tables
      WHERE table_schema = DATABASE() AND table_name = 'user_sport_ranks') THEN
    IF NOT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema = DATABASE()
        AND table_name = 'user_sport_ranks' AND engine = 'InnoDB') THEN
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Existing ranks must use InnoDB for transactional updates.';
    END IF;
    SELECT COUNT(*) INTO invalid_count FROM (
      SELECT 'id' column_name, 'bigint' column_type, 'NO' nullable_value
      UNION ALL SELECT 'user_id','bigint','NO'
      UNION ALL SELECT 'sport_id','bigint','NO'
      UNION ALL SELECT 'rating_points','int','NO'
      UNION ALL SELECT 'rank_tier','varchar','NO'
      UNION ALL SELECT 'ranked_matches','int','NO'
      UNION ALL SELECT 'wins','int','NO'
      UNION ALL SELECT 'losses','int','NO'
      UNION ALL SELECT 'draws','int','NO'
      UNION ALL SELECT 'created_at','datetime','ANY'
      UNION ALL SELECT 'updated_at','datetime','ANY'
    ) expected WHERE NOT EXISTS (SELECT 1 FROM information_schema.columns c
      WHERE c.table_schema = DATABASE() AND c.table_name = 'user_sport_ranks'
        AND c.column_name = expected.column_name AND c.data_type = expected.column_type
        AND (c.is_nullable = expected.nullable_value OR expected.nullable_value = 'ANY')
        AND c.column_type NOT LIKE '%unsigned%'
        AND (expected.column_name <> 'rank_tier' OR c.character_maximum_length >= 30)
        AND (expected.column_name <> 'id' OR (c.column_key = 'PRI' AND c.extra LIKE '%auto_increment%')));
    IF invalid_count <> 0 THEN
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Existing rank columns are incompatible. No data or columns changed.';
    END IF;
    SELECT COUNT(*) INTO invalid_count FROM (
      SELECT index_name FROM information_schema.statistics
      WHERE table_schema = DATABASE() AND table_name = 'user_sport_ranks'
      GROUP BY index_name HAVING MIN(non_unique) = 0
        AND GROUP_CONCAT(column_name ORDER BY seq_in_index) IN ('user_id,sport_id','sport_id,user_id')
    ) rank_unique;
    IF invalid_count = 0 THEN
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Existing ranks need unique(user_id,sport_id). Reconcile duplicate data manually.';
    END IF;
    SELECT COUNT(*) INTO invalid_count FROM (
      SELECT 'user_id' child_name, 'users' parent_name UNION ALL SELECT 'sport_id','sports'
    ) expected WHERE NOT EXISTS (SELECT 1 FROM information_schema.key_column_usage k
      WHERE k.table_schema = DATABASE() AND k.table_name = 'user_sport_ranks'
        AND k.column_name = expected.child_name AND k.referenced_table_schema = DATABASE()
        AND k.referenced_table_name = expected.parent_name AND k.referenced_column_name = 'id');
    IF invalid_count <> 0 THEN
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Existing rank user/sport foreign keys are missing. No table changed.';
    END IF;
    SELECT COUNT(*) INTO invalid_count FROM (
      SELECT index_name FROM information_schema.statistics
      WHERE table_schema = DATABASE() AND table_name = 'user_sport_ranks'
      GROUP BY index_name HAVING GROUP_CONCAT(column_name ORDER BY seq_in_index) = 'sport_id,rating_points'
        OR GROUP_CONCAT(column_name ORDER BY seq_in_index) LIKE 'sport_id,rating_points,%'
    ) rank_leaderboard_index;
    IF invalid_count = 0 THEN
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Existing rank leaderboard index is missing. No table changed.';
    END IF;
  END IF;

  SELECT GROUP_CONCAT(CONCAT('RENAME COLUMN `', pairs.legacy_name, '` TO `', pairs.canonical_name, '`')
    ORDER BY pairs.ordinal_value SEPARATOR ', ') INTO @rank_match_renames FROM (
      SELECT 1 ordinal_value, 'team1_tournament_team_id' legacy_name, 'tournament_team1_id' canonical_name
      UNION ALL SELECT 2,'team2_tournament_team_id','tournament_team2_id'
      UNION ALL SELECT 3,'result_entered_by','result_recorded_by'
      UNION ALL SELECT 4,'result_entered_at','result_recorded_at'
    ) pairs JOIN information_schema.columns c ON c.table_schema = DATABASE()
      AND c.table_name = 'matches' AND c.column_name = pairs.legacy_name;
  IF @rank_match_renames IS NOT NULL THEN
    SET @rank_match_sql = CONCAT('ALTER TABLE matches ', @rank_match_renames);
    PREPARE rank_match_stmt FROM @rank_match_sql;
    EXECUTE rank_match_stmt;
    DEALLOCATE PREPARE rank_match_stmt;
  END IF;

CREATE TABLE IF NOT EXISTS user_sport_ranks (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 user_id BIGINT NOT NULL,
 sport_id BIGINT NOT NULL,
 rating_points INT NOT NULL DEFAULT 0,
 rank_tier VARCHAR(30) NOT NULL DEFAULT 'IRON',
 ranked_matches INT NOT NULL DEFAULT 0,
 wins INT NOT NULL DEFAULT 0,
 losses INT NOT NULL DEFAULT 0,
 draws INT NOT NULL DEFAULT 0,
 created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 updated_at DATETIME(6),
 CONSTRAINT uk_rank_user_sport UNIQUE(user_id, sport_id),
 CONSTRAINT fk_rank_user FOREIGN KEY(user_id) REFERENCES users(id),
 CONSTRAINT fk_rank_sport FOREIGN KEY(sport_id) REFERENCES sports(id),
 INDEX idx_rank_leaderboard(sport_id, rating_points),
 CONSTRAINT chk_rank_nonnegative CHECK(rating_points >= 0)
) ENGINE=InnoDB;
END$$
DELIMITER ;
CALL sporthub_prepare_rank_match();
DROP PROCEDURE sporthub_prepare_rank_match;
-- Existing rank defaults/checks/data are preserved, not rewritten or silently repaired.
-- If preflight fails, reconcile the schema/data explicitly and rerun without --force.
-- Disk/DDL/runtime errors can still leave a completed ALTER but no new rank table;
-- inspect SHOW CREATE TABLE and rerun after repair. Do not claim whole-script rollback.
