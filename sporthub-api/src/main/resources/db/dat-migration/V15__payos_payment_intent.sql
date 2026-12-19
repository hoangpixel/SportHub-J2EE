-- Additive only; existing migration bytes and historical financial rows are retained.
ALTER TABLE bookings ADD COLUMN created_by BIGINT NULL;
ALTER TABLE payments
 ADD COLUMN order_code BIGINT NULL,
 ADD COLUMN payment_link_id VARCHAR(100) NULL,
 ADD COLUMN checkout_url VARCHAR(1000) NULL,
 ADD COLUMN qr_code TEXT NULL,
 ADD COLUMN provider_expires_at DATETIME(6) NULL,
 ADD COLUMN reconciliation_reason VARCHAR(40) NULL,
 ADD COLUMN received_amount DECIMAL(12,2) NOT NULL DEFAULT 0,
 ADD COLUMN revenue_owner_id BIGINT NULL,
 ADD COLUMN revenue_venue_id BIGINT NULL,
 ADD COLUMN refund_requested_amount DECIMAL(12,2) NOT NULL DEFAULT 0,
 ADD UNIQUE KEY uk_payos_order_code (order_code);
CREATE TABLE payos_webhook_events (
 id VARCHAR(64) NOT NULL PRIMARY KEY,
 payment_id BIGINT NULL,
 order_code BIGINT NULL,
 reference VARCHAR(100) NULL,
 amount DECIMAL(12,2) NULL,
 outcome VARCHAR(40) NULL,
 received_at DATETIME(6) NULL,
 INDEX ix_payos_event_reference (payment_id, reference)
) ENGINE=InnoDB;
