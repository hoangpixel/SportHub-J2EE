-- READ-ONLY probe; never append migration SQL or acknowledgments.
SELECT 'CLI_3141_BEFORE' AS marker,CONNECTION_ID() AS operator_id,
       @@server_uuid AS server_uuid,VERSION() AS mysql_version,
       DATABASE() AS target_schema,UTC_TIMESTAMP(6) AS checked_at_utc;
SET @cli_3141_probe='SELECT CAST(''CLI_INTENTIONAL_INVALID_JSON'' AS JSON)';
PREPARE cli_3141_probe FROM @cli_3141_probe;
EXECUTE cli_3141_probe;
SELECT 'CLI_3141_SENTINEL_MUST_NOT_RUN' AS sentinel;
