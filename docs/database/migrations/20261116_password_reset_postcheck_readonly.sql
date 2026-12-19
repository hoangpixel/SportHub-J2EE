-- POSTCHECK ONLY AFTER APPROVED C2 MIGRATION; NOT EXECUTED IN C1. SELECT ONLY.
-- Expected: 26 tables / 241 columns / 48 FK / 26 PK / 17 UNIQUE / 42 nonunique indexes / 5 ENFORCED CHECK / 23 identity.
-- Expect one retained INVOKER helper, zero triggers/events/views, 26 exact zero row counts.
-- Core-only before fingerprint will differ after users gains its new column/CHECK; do not expect the old fingerprint.
-- Read-only evidence query: metadata and exact counts ONLY, not a dump/backup.
SELECT 'context' AS kind,'context' AS object_name,CAST(JSON_OBJECT(
 'serverUuid',@@server_uuid,'port',@@port,'version',VERSION(),'database',DATABASE(),
 'connectionId',CONNECTION_ID(),'checkedAtUtc',CAST(UTC_TIMESTAMP(6) AS CHAR),
 'foreignKeyChecks',@@foreign_key_checks,'uniqueChecks',@@unique_checks,
 'strictMode',(FIND_IN_SET('STRICT_TRANS_TABLES',@@sql_mode)>0 OR FIND_IN_SET('STRICT_ALL_TABLES',@@sql_mode)>0),
 'charset',(SELECT default_character_set_name FROM information_schema.schemata WHERE schema_name='sporthub_j2ee_email_testing'),
 'collation',(SELECT default_collation_name FROM information_schema.schemata WHERE schema_name='sporthub_j2ee_email_testing'),
 'metadataVisibility',(SELECT COUNT(*) FROM information_schema.user_privileges WHERE privilege_type='SHOW DATABASES' AND grantee=CONCAT(QUOTE(SUBSTRING_INDEX(CURRENT_USER(),'@',1)),'@',QUOTE(SUBSTRING_INDEX(CURRENT_USER(),'@',-1)))),
 'processVisibility',(SELECT COUNT(*) FROM information_schema.user_privileges WHERE privilege_type='PROCESS' AND grantee=CONCAT(QUOTE(SUBSTRING_INDEX(CURRENT_USER(),'@',1)),'@',QUOTE(SUBSTRING_INDEX(CURRENT_USER(),'@',-1)))),
 'foreignSchemaLocks',(SELECT COUNT(*) FROM performance_schema.metadata_locks ml JOIN performance_schema.threads th ON th.THREAD_ID=ml.OWNER_THREAD_ID WHERE ml.OBJECT_SCHEMA='sporthub_j2ee_email_testing' AND th.PROCESSLIST_ID<>CONNECTION_ID()),
 'sourceOtherTransactions',(SELECT COUNT(*) FROM information_schema.innodb_trx tx JOIN information_schema.PROCESSLIST pr ON pr.ID=tx.trx_mysql_thread_id WHERE pr.DB='sporthub_j2ee_email_testing' AND pr.ID<>CONNECTION_ID()),
 'metrics',JSON_OBJECT('tables',(SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='sporthub_j2ee_email_testing' AND table_type='BASE TABLE'),
'columns',(SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='sporthub_j2ee_email_testing'),
'primaryKeys',(SELECT COUNT(*) FROM information_schema.table_constraints WHERE constraint_schema='sporthub_j2ee_email_testing' AND constraint_type='PRIMARY KEY'),
'uniqueKeys',(SELECT COUNT(*) FROM information_schema.table_constraints WHERE constraint_schema='sporthub_j2ee_email_testing' AND constraint_type='UNIQUE'),
'nonuniqueIndexes',(SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema='sporthub_j2ee_email_testing' AND seq_in_index=1 AND non_unique=1),
'foreignKeys',(SELECT COUNT(*) FROM information_schema.table_constraints WHERE constraint_schema='sporthub_j2ee_email_testing' AND constraint_type='FOREIGN KEY'),
'checks',(SELECT COUNT(*) FROM information_schema.table_constraints WHERE constraint_schema='sporthub_j2ee_email_testing' AND constraint_type='CHECK'),
'enforcedChecks',(SELECT COUNT(*) FROM information_schema.table_constraints WHERE constraint_schema='sporthub_j2ee_email_testing' AND constraint_type='CHECK' AND enforced='YES'),
'identities',(SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='sporthub_j2ee_email_testing' AND extra LIKE '%auto_increment%'),
'views',(SELECT COUNT(*) FROM information_schema.views WHERE table_schema='sporthub_j2ee_email_testing'),
'routines',(SELECT COUNT(*) FROM information_schema.routines WHERE routine_schema='sporthub_j2ee_email_testing'),
'events',(SELECT COUNT(*) FROM information_schema.events WHERE event_schema='sporthub_j2ee_email_testing'),
'triggers',(SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema='sporthub_j2ee_email_testing'),
'crossSchemaFks',(SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema='sporthub_j2ee_email_testing' AND referenced_table_schema IS NOT NULL AND referenced_table_schema<>'sporthub_j2ee_email_testing'),
'resetSeedTables',(SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='sporthub_j2ee_email_testing' AND table_name IN ('password_reset_challenges','password_reset_rate_buckets','sh_dev_seed_rows')),
'credentialVersion',(SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='sporthub_j2ee_email_testing' AND table_name='users' AND column_name='credential_version')),
 'sessions',COALESCE((SELECT JSON_ARRAYAGG(JSON_OBJECT('ID',p.ID,'USER',p.USER,'HOST',p.HOST,'DB',p.DB,'COMMAND',p.COMMAND,'TIME',p.TIME,'STATE',p.STATE)) FROM information_schema.PROCESSLIST p WHERE p.DB='sporthub_j2ee_email_testing' OR p.ID=CONNECTION_ID() OR (p.DB IS NULL AND p.USER=SUBSTRING_INDEX(CURRENT_USER(),'@',1))),JSON_ARRAY())
 ) AS CHAR CHARACTER SET utf8mb4) AS payload
UNION ALL
SELECT 'table',t.table_name,CAST(JSON_OBJECT(
 'engine',t.engine,'collation',t.table_collation,'comment',t.table_comment,'type',t.table_type,'autoIncrement',t.auto_increment,
 'columns',COALESCE((SELECT JSON_ARRAYAGG(JSON_OBJECT('name',c.column_name,'ordinal',c.ordinal_position,'sqlType',c.column_type,'nullable',c.is_nullable,'default',c.column_default,'extra',c.extra,'charset',c.character_set_name,'collation',c.collation_name,'generated',c.generation_expression,'comment',c.column_comment)) FROM information_schema.columns c WHERE c.table_schema=t.table_schema AND c.table_name=t.table_name),JSON_ARRAY()),
 'indexes',COALESCE((SELECT JSON_ARRAYAGG(JSON_OBJECT('name',s.index_name,'ordinal',s.seq_in_index,'column',s.column_name,'nonUnique',s.non_unique,'subPart',s.sub_part,'indexType',s.index_type,'visible',s.is_visible,'expression',s.expression,'collation',s.collation)) FROM information_schema.statistics s WHERE s.table_schema=t.table_schema AND s.table_name=t.table_name),JSON_ARRAY()),
 'foreignKeys',COALESCE((SELECT JSON_ARRAYAGG(JSON_OBJECT('name',k.constraint_name,'column',k.column_name,'ordinal',k.ordinal_position,'parentSchema',k.referenced_table_schema,'parent',k.referenced_table_name,'parentColumn',k.referenced_column_name,'deleteRule',r.delete_rule,'updateRule',r.update_rule)) FROM information_schema.key_column_usage k JOIN information_schema.referential_constraints r ON r.constraint_schema=k.constraint_schema AND r.table_name=k.table_name AND r.constraint_name=k.constraint_name WHERE k.table_schema=t.table_schema AND k.table_name=t.table_name AND k.referenced_table_name IS NOT NULL),JSON_ARRAY()),
 'checks',COALESCE((SELECT JSON_ARRAYAGG(JSON_OBJECT('name',tc.constraint_name,'expression',cc.check_clause,'enforced',tc.enforced)) FROM information_schema.table_constraints tc JOIN information_schema.check_constraints cc ON cc.constraint_schema=tc.constraint_schema AND cc.constraint_name=tc.constraint_name WHERE tc.constraint_schema=t.table_schema AND tc.table_name=t.table_name AND tc.constraint_type='CHECK'),JSON_ARRAY())
 ) AS CHAR CHARACTER SET utf8mb4)
 FROM information_schema.tables t WHERE t.table_schema='sporthub_j2ee_email_testing' AND t.table_type='BASE TABLE'
UNION ALL
SELECT 'rows','court_prices',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.court_prices
UNION ALL
SELECT 'rows','court_schedules',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.court_schedules
UNION ALL
SELECT 'rows','courts',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.courts
UNION ALL
SELECT 'rows','match_participants',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.match_participants
UNION ALL
SELECT 'rows','matches',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.matches
UNION ALL
SELECT 'rows','permissions',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.permissions
UNION ALL
SELECT 'rows','role_permissions',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.role_permissions
UNION ALL
SELECT 'rows','roles',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.roles
UNION ALL
SELECT 'rows','sports',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.sports
UNION ALL
SELECT 'rows','support_contact_grants',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.support_contact_grants
UNION ALL
SELECT 'rows','support_conversation_events',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.support_conversation_events
UNION ALL
SELECT 'rows','support_conversations',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.support_conversations
UNION ALL
SELECT 'rows','support_messages',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.support_messages
UNION ALL
SELECT 'rows','teams',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.teams
UNION ALL
SELECT 'rows','time_slots',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.time_slots
UNION ALL
SELECT 'rows','tournament_rounds',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.tournament_rounds
UNION ALL
SELECT 'rows','tournament_teams',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.tournament_teams
UNION ALL
SELECT 'rows','tournaments',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.tournaments
UNION ALL
SELECT 'rows','user_auth_providers',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.user_auth_providers
UNION ALL
SELECT 'rows','user_profiles',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.user_profiles
UNION ALL
SELECT 'rows','user_roles',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.user_roles
UNION ALL
SELECT 'rows','user_sport_ranks',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.user_sport_ranks
UNION ALL
SELECT 'rows','users',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.users
UNION ALL
SELECT 'rows','venues',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.venues
UNION ALL
SELECT 'fingerprint','core',CAST(JSON_OBJECT('sha256',(SELECT digest FROM (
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
) schema_fingerprint LIMIT 1)) AS CHAR CHARACTER SET utf8mb4)
UNION ALL
SELECT 'health','migration_readiness',CAST(JSON_OBJECT(
 'autocommit',@@autocommit,'sqlMode',@@sql_mode,
 'metadataLockInstrumentation',(SELECT COUNT(*) FROM performance_schema.setup_instruments WHERE name='wait/lock/metadata/sql/mdl' AND enabled='YES'),
 'helperRoutines',(SELECT COUNT(*) FROM information_schema.routines WHERE routine_schema='sporthub_j2ee_email_testing'),
 'advisoryLockOwner',IS_USED_LOCK('sporthub.email.password-reset.v1'),
 'credentialVersion',(SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='sporthub_j2ee_email_testing' AND table_name='users' AND column_name='credential_version'),
 'challenges',(SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='sporthub_j2ee_email_testing' AND table_name='password_reset_challenges'),
 'rateBuckets',(SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='sporthub_j2ee_email_testing' AND table_name='password_reset_rate_buckets')
) AS CHAR CHARACTER SET utf8mb4)
UNION ALL
SELECT 'rows','password_reset_challenges',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.password_reset_challenges
UNION ALL
SELECT 'rows','password_reset_rate_buckets',CAST(JSON_OBJECT('count',COUNT(*)) AS CHAR CHARACTER SET utf8mb4) FROM sporthub_j2ee_email_testing.password_reset_rate_buckets
ORDER BY kind,object_name;

-- Separate definition resultsets; no data or credentials.
SHOW CREATE TABLE sporthub_j2ee_email_testing.users;
SHOW CREATE TABLE sporthub_j2ee_email_testing.password_reset_challenges;
SHOW CREATE TABLE sporthub_j2ee_email_testing.password_reset_rate_buckets;
SHOW CREATE PROCEDURE sporthub_j2ee_email_testing.sporthub_password_reset_email_v1;
