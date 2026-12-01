-- Canonical v1 business schema semantics, reviewed for a fresh target.
-- Original canonical guards/helpers remain unchanged; original file is NOT executed.
-- Target authorization is enforced by SafeFlywayConfiguration BEFORE migrate/history creation.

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

