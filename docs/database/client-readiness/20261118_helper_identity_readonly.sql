SELECT 'C2_HELPER_IDENTITY' AS marker,CONNECTION_ID() AS connection_id,
       @@server_uuid AS server_uuid,VERSION() AS mysql_version,
       DATABASE() AS target_schema,UTC_TIMESTAMP(6) AS checked_at_utc;
