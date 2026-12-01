-- CANONICAL v1 Email-only execution artifact; PREPARED IN C1, NOT EXECUTED.
-- Supersedes the unexecuted pre-C1 revision; do not keep a second runnable copy.
-- Read 20261116_password_reset_README.md and obtain separate Stage C2 approval.
-- Exact localhost:3306 / UUID / MySQL 8.0.46 / empty Stage A core only.
-- Owner must verify artifact hash, restore evidence, local socket ownership and stopped writers.
-- Set reviewed session acknowledgments ONLY after fresh preflight and stop-on-first-error proof.
-- Outer failure is a prepared invalid-JSON error; client must stop, with reconnect/continue disabled.
-- Helper is retained intentionally. Rerun/partial states REFUSE before business DDL; no automatic recovery.
-- The operator must be fresh/autocommit without BEGIN; its own COUNT reads can create a transient read transaction.
SET @password_reset_guard=IF(COALESCE((
 DATABASE()='sporthub_j2ee_email_testing'
 AND @@server_uuid='24841f12-98af-11f1-b17e-047c16aa0506' AND @@port=3306 AND VERSION()='8.0.46'
 AND @@foreign_key_checks=1 AND @@unique_checks=1 AND @@autocommit=1
 AND (FIND_IN_SET('STRICT_TRANS_TABLES',@@sql_mode)>0 OR FIND_IN_SET('STRICT_ALL_TABLES',@@sql_mode)>0)
 AND FIND_IN_SET('NO_ENGINE_SUBSTITUTION',@@sql_mode)>0
 AND @sporthub_password_reset_operator_id=CONNECTION_ID()
 AND @sporthub_password_reset_helper_id>0 AND @sporthub_password_reset_helper_id<>CONNECTION_ID()
 AND @sporthub_password_reset_ack='C2_APPROVED_EMAIL_EMPTY_CORE_BACKUP_RESTORE_WRITERS_STOPPED'
 AND @sporthub_password_reset_restore_evidence='B514C91A111E60C0978DBC75A6325DCF522A134A1CA887BC03E62AD15D595E69'
 AND (SELECT COUNT(*) FROM information_schema.schemata WHERE schema_name='sporthub_j2ee_email_testing'
      AND default_character_set_name='utf8mb4' AND default_collation_name='utf8mb4_0900_ai_ci')=1
 AND (SELECT COUNT(*) FROM information_schema.user_privileges WHERE privilege_type='PROCESS'
      AND grantee=CONCAT(QUOTE(SUBSTRING_INDEX(CURRENT_USER(),'@',1)),'@',QUOTE(SUBSTRING_INDEX(CURRENT_USER(),'@',-1))))=1
 AND (SELECT COUNT(*) FROM information_schema.user_privileges WHERE privilege_type='SHOW DATABASES'
      AND grantee=CONCAT(QUOTE(SUBSTRING_INDEX(CURRENT_USER(),'@',1)),'@',QUOTE(SUBSTRING_INDEX(CURRENT_USER(),'@',-1))))=1
 AND (SELECT COUNT(*) FROM performance_schema.setup_instruments WHERE name='wait/lock/metadata/sql/mdl' AND enabled='YES')=1
 AND NOT EXISTS(SELECT 1 FROM information_schema.PROCESSLIST p WHERE p.DB='sporthub_j2ee_email_testing'
      AND p.ID<>CONNECTION_ID() AND NOT (p.ID=@sporthub_password_reset_helper_id AND p.COMMAND='Sleep'
      AND p.USER=SUBSTRING_INDEX(CURRENT_USER(),'@',1)))
 AND EXISTS(SELECT 1 FROM information_schema.PROCESSLIST p WHERE p.ID=@sporthub_password_reset_helper_id
      AND p.COMMAND='Sleep' AND p.USER=SUBSTRING_INDEX(CURRENT_USER(),'@',1)
      AND (p.DB IS NULL OR p.DB='sporthub_j2ee_email_testing'))
 AND NOT EXISTS(SELECT 1 FROM information_schema.innodb_trx tx JOIN information_schema.PROCESSLIST p ON p.ID=tx.trx_mysql_thread_id
      WHERE p.DB='sporthub_j2ee_email_testing' AND p.ID<>CONNECTION_ID())
 AND NOT EXISTS(SELECT 1 FROM performance_schema.metadata_locks ml JOIN performance_schema.threads th ON th.THREAD_ID=ml.OWNER_THREAD_ID
      WHERE ml.OBJECT_SCHEMA='sporthub_j2ee_email_testing' AND th.PROCESSLIST_ID<>CONNECTION_ID())
 AND (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='sporthub_j2ee_email_testing')=24
 AND (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='sporthub_j2ee_email_testing')=220
 AND (SELECT COUNT(*) FROM information_schema.table_constraints WHERE constraint_schema='sporthub_j2ee_email_testing' AND constraint_type='FOREIGN KEY')=47
 AND NOT EXISTS(SELECT 1 FROM information_schema.views WHERE table_schema='sporthub_j2ee_email_testing')
 AND NOT EXISTS(SELECT 1 FROM information_schema.events WHERE event_schema='sporthub_j2ee_email_testing')
 AND NOT EXISTS(SELECT 1 FROM information_schema.triggers WHERE trigger_schema='sporthub_j2ee_email_testing')
 AND NOT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema='sporthub_j2ee_email_testing' AND table_name='users' AND column_name='credential_version')
 AND NOT EXISTS(SELECT 1 FROM information_schema.tables WHERE table_schema='sporthub_j2ee_email_testing' AND table_name IN ('password_reset_challenges','password_reset_rate_buckets'))
 AND UPPER((SELECT digest FROM (
 SELECT SHA2(CAST(JSON_ARRAYAGG(token) OVER (ORDER BY token COLLATE utf8mb4_bin ROWS BETWEEN UNBOUNDED PRECEDING AND UNBOUNDED FOLLOWING) AS CHAR CHARACTER SET utf8mb4),256) AS digest
 FROM (
SELECT CAST(JSON_ARRAY('table',table_name,table_type,engine,table_collation,table_comment,auto_increment) AS CHAR CHARACTER SET utf8mb4) AS token FROM information_schema.tables WHERE table_schema='sporthub_j2ee_email_testing'
UNION ALL
SELECT CAST(JSON_ARRAY('column',table_name,ordinal_position,column_name,column_type,is_nullable,column_default,extra,character_set_name,collation_name,generation_expression,column_comment) AS CHAR CHARACTER SET utf8mb4) AS token FROM information_schema.columns WHERE table_schema='sporthub_j2ee_email_testing'
UNION ALL
SELECT CAST(JSON_ARRAY('index',table_name,index_name,seq_in_index,column_name,non_unique,sub_part,index_type,is_visible,expression,collation) AS CHAR CHARACTER SET utf8mb4) AS token FROM information_schema.statistics WHERE table_schema='sporthub_j2ee_email_testing'
UNION ALL
SELECT CAST(JSON_ARRAY('key',table_name,constraint_name,constraint_type,enforced) AS CHAR CHARACTER SET utf8mb4) AS token FROM information_schema.table_constraints WHERE constraint_schema='sporthub_j2ee_email_testing'
UNION ALL
SELECT CAST(JSON_ARRAY('fk',k.table_name,k.constraint_name,k.ordinal_position,k.column_name,k.referenced_table_schema,k.referenced_table_name,k.referenced_column_name,r.delete_rule,r.update_rule,r.match_option) AS CHAR CHARACTER SET utf8mb4) AS token FROM information_schema.key_column_usage k JOIN information_schema.referential_constraints r ON r.constraint_schema=k.constraint_schema AND r.table_name=k.table_name AND r.constraint_name=k.constraint_name WHERE k.table_schema='sporthub_j2ee_email_testing' AND k.referenced_table_name IS NOT NULL
UNION ALL
SELECT CAST(JSON_ARRAY('check',tc.table_name,tc.constraint_name,tc.enforced,cc.check_clause) AS CHAR CHARACTER SET utf8mb4) AS token FROM information_schema.table_constraints tc JOIN information_schema.check_constraints cc ON cc.constraint_schema=tc.constraint_schema AND cc.constraint_name=tc.constraint_name WHERE tc.constraint_schema='sporthub_j2ee_email_testing' AND tc.constraint_type='CHECK'
 ) schema_tokens
) schema_fingerprint LIMIT 1))='9BAA44B932DFCAD71C4F2A25CEBDFD13000DD05CCC67CC12A25D3369EC6FF115'
 AND (SELECT SUM(n) FROM (
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.court_prices
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.court_schedules
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.courts
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.match_participants
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.matches
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.permissions
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.role_permissions
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.roles
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.sports
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.support_contact_grants
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.support_conversation_events
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.support_conversations
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.support_messages
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.teams
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.time_slots
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.tournament_rounds
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.tournament_teams
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.tournaments
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.user_auth_providers
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.user_profiles
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.user_roles
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.user_sport_ranks
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.users
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.venues
) exact_core_counts)=0
 AND NOT EXISTS(SELECT 1 FROM information_schema.routines WHERE routine_schema='sporthub_j2ee_email_testing')
 AND IS_USED_LOCK('sporthub.email.password-reset.v1') IS NULL
),0)=1,'DO 0','SELECT CAST(''STOP_PASSWORD_RESET_EMAIL_GATE_NOT_PRISTINE_OR_UNAPPROVED'' AS JSON)');
PREPARE password_reset_guard FROM @password_reset_guard;
EXECUTE password_reset_guard;
DEALLOCATE PREPARE password_reset_guard;
DELIMITER $$
CREATE PROCEDURE sporthub_j2ee_email_testing.sporthub_password_reset_email_v1()
SQL SECURITY INVOKER
COMMENT 'SportHub password reset Email v1; one-shot guarded helper; not an apply receipt'
migration: BEGIN
  DECLARE held INT DEFAULT 0;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN
    IF held=1 THEN DO RELEASE_LOCK('sporthub.email.password-reset.v1'); END IF;
    RESIGNAL;
  END;
  SELECT GET_LOCK('sporthub.email.password-reset.v1',0) INTO held;
  IF COALESCE(held,0)<>1 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='STOP: another Email password-reset migration holds the lock';
  END IF;
  -- Recompute metadata and writer gates under the migration lock, not from an acknowledgment alone.
  IF COALESCE((
 DATABASE()='sporthub_j2ee_email_testing'
 AND @@server_uuid='24841f12-98af-11f1-b17e-047c16aa0506' AND @@port=3306 AND VERSION()='8.0.46'
 AND @@foreign_key_checks=1 AND @@unique_checks=1 AND @@autocommit=1
 AND (FIND_IN_SET('STRICT_TRANS_TABLES',@@sql_mode)>0 OR FIND_IN_SET('STRICT_ALL_TABLES',@@sql_mode)>0)
 AND FIND_IN_SET('NO_ENGINE_SUBSTITUTION',@@sql_mode)>0
 AND @sporthub_password_reset_operator_id=CONNECTION_ID()
 AND @sporthub_password_reset_helper_id>0 AND @sporthub_password_reset_helper_id<>CONNECTION_ID()
 AND @sporthub_password_reset_ack='C2_APPROVED_EMAIL_EMPTY_CORE_BACKUP_RESTORE_WRITERS_STOPPED'
 AND @sporthub_password_reset_restore_evidence='B514C91A111E60C0978DBC75A6325DCF522A134A1CA887BC03E62AD15D595E69'
 AND (SELECT COUNT(*) FROM information_schema.schemata WHERE schema_name='sporthub_j2ee_email_testing'
      AND default_character_set_name='utf8mb4' AND default_collation_name='utf8mb4_0900_ai_ci')=1
 AND (SELECT COUNT(*) FROM information_schema.user_privileges WHERE privilege_type='PROCESS'
      AND grantee=CONCAT(QUOTE(SUBSTRING_INDEX(CURRENT_USER(),'@',1)),'@',QUOTE(SUBSTRING_INDEX(CURRENT_USER(),'@',-1))))=1
 AND (SELECT COUNT(*) FROM information_schema.user_privileges WHERE privilege_type='SHOW DATABASES'
      AND grantee=CONCAT(QUOTE(SUBSTRING_INDEX(CURRENT_USER(),'@',1)),'@',QUOTE(SUBSTRING_INDEX(CURRENT_USER(),'@',-1))))=1
 AND (SELECT COUNT(*) FROM performance_schema.setup_instruments WHERE name='wait/lock/metadata/sql/mdl' AND enabled='YES')=1
 AND NOT EXISTS(SELECT 1 FROM information_schema.PROCESSLIST p WHERE p.DB='sporthub_j2ee_email_testing'
      AND p.ID<>CONNECTION_ID() AND NOT (p.ID=@sporthub_password_reset_helper_id AND p.COMMAND='Sleep'
      AND p.USER=SUBSTRING_INDEX(CURRENT_USER(),'@',1)))
 AND EXISTS(SELECT 1 FROM information_schema.PROCESSLIST p WHERE p.ID=@sporthub_password_reset_helper_id
      AND p.COMMAND='Sleep' AND p.USER=SUBSTRING_INDEX(CURRENT_USER(),'@',1)
      AND (p.DB IS NULL OR p.DB='sporthub_j2ee_email_testing'))
 AND NOT EXISTS(SELECT 1 FROM information_schema.innodb_trx tx JOIN information_schema.PROCESSLIST p ON p.ID=tx.trx_mysql_thread_id
      WHERE p.DB='sporthub_j2ee_email_testing' AND p.ID<>CONNECTION_ID())
 AND NOT EXISTS(SELECT 1 FROM performance_schema.metadata_locks ml JOIN performance_schema.threads th ON th.THREAD_ID=ml.OWNER_THREAD_ID
      WHERE ml.OBJECT_SCHEMA='sporthub_j2ee_email_testing' AND th.PROCESSLIST_ID<>CONNECTION_ID())
 AND (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='sporthub_j2ee_email_testing')=24
 AND (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='sporthub_j2ee_email_testing')=220
 AND (SELECT COUNT(*) FROM information_schema.table_constraints WHERE constraint_schema='sporthub_j2ee_email_testing' AND constraint_type='FOREIGN KEY')=47
 AND NOT EXISTS(SELECT 1 FROM information_schema.views WHERE table_schema='sporthub_j2ee_email_testing')
 AND NOT EXISTS(SELECT 1 FROM information_schema.events WHERE event_schema='sporthub_j2ee_email_testing')
 AND NOT EXISTS(SELECT 1 FROM information_schema.triggers WHERE trigger_schema='sporthub_j2ee_email_testing')
 AND NOT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema='sporthub_j2ee_email_testing' AND table_name='users' AND column_name='credential_version')
 AND NOT EXISTS(SELECT 1 FROM information_schema.tables WHERE table_schema='sporthub_j2ee_email_testing' AND table_name IN ('password_reset_challenges','password_reset_rate_buckets'))
 AND UPPER((SELECT digest FROM (
 SELECT SHA2(CAST(JSON_ARRAYAGG(token) OVER (ORDER BY token COLLATE utf8mb4_bin ROWS BETWEEN UNBOUNDED PRECEDING AND UNBOUNDED FOLLOWING) AS CHAR CHARACTER SET utf8mb4),256) AS digest
 FROM (
SELECT CAST(JSON_ARRAY('table',table_name,table_type,engine,table_collation,table_comment,auto_increment) AS CHAR CHARACTER SET utf8mb4) AS token FROM information_schema.tables WHERE table_schema='sporthub_j2ee_email_testing'
UNION ALL
SELECT CAST(JSON_ARRAY('column',table_name,ordinal_position,column_name,column_type,is_nullable,column_default,extra,character_set_name,collation_name,generation_expression,column_comment) AS CHAR CHARACTER SET utf8mb4) AS token FROM information_schema.columns WHERE table_schema='sporthub_j2ee_email_testing'
UNION ALL
SELECT CAST(JSON_ARRAY('index',table_name,index_name,seq_in_index,column_name,non_unique,sub_part,index_type,is_visible,expression,collation) AS CHAR CHARACTER SET utf8mb4) AS token FROM information_schema.statistics WHERE table_schema='sporthub_j2ee_email_testing'
UNION ALL
SELECT CAST(JSON_ARRAY('key',table_name,constraint_name,constraint_type,enforced) AS CHAR CHARACTER SET utf8mb4) AS token FROM information_schema.table_constraints WHERE constraint_schema='sporthub_j2ee_email_testing'
UNION ALL
SELECT CAST(JSON_ARRAY('fk',k.table_name,k.constraint_name,k.ordinal_position,k.column_name,k.referenced_table_schema,k.referenced_table_name,k.referenced_column_name,r.delete_rule,r.update_rule,r.match_option) AS CHAR CHARACTER SET utf8mb4) AS token FROM information_schema.key_column_usage k JOIN information_schema.referential_constraints r ON r.constraint_schema=k.constraint_schema AND r.table_name=k.table_name AND r.constraint_name=k.constraint_name WHERE k.table_schema='sporthub_j2ee_email_testing' AND k.referenced_table_name IS NOT NULL
UNION ALL
SELECT CAST(JSON_ARRAY('check',tc.table_name,tc.constraint_name,tc.enforced,cc.check_clause) AS CHAR CHARACTER SET utf8mb4) AS token FROM information_schema.table_constraints tc JOIN information_schema.check_constraints cc ON cc.constraint_schema=tc.constraint_schema AND cc.constraint_name=tc.constraint_name WHERE tc.constraint_schema='sporthub_j2ee_email_testing' AND tc.constraint_type='CHECK'
 ) schema_tokens
) schema_fingerprint LIMIT 1))='9BAA44B932DFCAD71C4F2A25CEBDFD13000DD05CCC67CC12A25D3369EC6FF115'
 AND (SELECT SUM(n) FROM (
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.court_prices
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.court_schedules
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.courts
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.match_participants
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.matches
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.permissions
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.role_permissions
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.roles
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.sports
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.support_contact_grants
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.support_conversation_events
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.support_conversations
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.support_messages
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.teams
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.time_slots
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.tournament_rounds
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.tournament_teams
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.tournaments
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.user_auth_providers
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.user_profiles
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.user_roles
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.user_sport_ranks
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.users
 UNION ALL
 SELECT COUNT(*) AS n FROM sporthub_j2ee_email_testing.venues
) exact_core_counts)=0
 AND (SELECT COUNT(*) FROM information_schema.routines WHERE routine_schema='sporthub_j2ee_email_testing')=1
 AND EXISTS(SELECT 1 FROM information_schema.routines WHERE routine_schema='sporthub_j2ee_email_testing'
      AND routine_name='sporthub_password_reset_email_v1' AND routine_type='PROCEDURE' AND security_type='INVOKER')
  ),0)<>1 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='STOP: Email safety gate, schema drift, rerun or partial DDL; review evidence';
  END IF;
  -- Only the next three business DDL statements may change tables. They commit independently.
  ALTER TABLE users ADD COLUMN credential_version BIGINT NOT NULL DEFAULT 0,
      ADD CONSTRAINT ck_users_credential_version CHECK(credential_version>=0);
  CREATE TABLE password_reset_challenges (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    nonce VARCHAR(36) NOT NULL,
    email_mac VARCHAR(64) NOT NULL,
    otp_mac VARCHAR(64) NULL,
    grant_hash VARCHAR(64) NULL,
    expires_at DATETIME(6) NOT NULL,
    grant_expires_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    consumed_at DATETIME(6) NULL,
    revoked_at DATETIME(6) NULL,
    attempts INT NOT NULL,
    credential_version BIGINT NOT NULL,
    state VARCHAR(12) NOT NULL,
    CONSTRAINT uk_password_reset_user UNIQUE(user_id),
    INDEX idx_password_reset_expiry(expires_at),
    CONSTRAINT fk_password_reset_user FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_password_reset_values CHECK(attempts BETWEEN 0 AND 5 AND credential_version>=0 AND expires_at>created_at
      AND state IN('PENDING','SENT','VERIFIED','CONSUMED','REVOKED')
      AND (state NOT IN('PENDING','SENT') OR (otp_mac IS NOT NULL AND grant_hash IS NULL))
      AND (state<>'VERIFIED' OR (otp_mac IS NULL AND grant_hash IS NOT NULL AND grant_expires_at IS NOT NULL))
      AND (state NOT IN('CONSUMED','REVOKED') OR (otp_mac IS NULL AND grant_hash IS NULL)))
  ) ENGINE=InnoDB COMMENT='SportHub password reset v1';
  CREATE TABLE password_reset_rate_buckets (
    bucket_key VARCHAR(64) NOT NULL PRIMARY KEY,
    window_start DATETIME(6) NOT NULL,
    next_request_at DATETIME(6) NULL,
    request_count INT NOT NULL,
    verify_count INT NOT NULL,
    reset_count INT NOT NULL,
    INDEX idx_password_reset_rate_window(window_start),
    CONSTRAINT ck_password_reset_rate_values CHECK(request_count>=0 AND verify_count>=0 AND reset_count>=0)
  ) ENGINE=InnoDB COMMENT='SportHub password reset v1';

  DO RELEASE_LOCK('sporthub.email.password-reset.v1'); SET held=0;
  SELECT 'APPLIED_PASSWORD_RESET_EMAIL_V1' AS migration_status,UTC_TIMESTAMP(6) AS applied_at_utc;
END$$
DELIMITER ;
CALL sporthub_j2ee_email_testing.sporthub_password_reset_email_v1();
