SELECT 'C2_OPERATOR_FENCE_A' AS marker,CONNECTION_ID() AS connection_id,
       @@server_uuid AS server_uuid,VERSION() AS mysql_version,
       DATABASE() AS target_schema,UTC_TIMESTAMP(6) AS checked_at_utc,
       @sporthub_password_reset_ack IS NULL AS migration_ack_absent;
SELECT ID,USER,HOST,DB,COMMAND,TIME,STATE
FROM information_schema.PROCESSLIST
WHERE DB='sporthub_j2ee_email_testing' OR ID=CONNECTION_ID();
