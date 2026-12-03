-- CANDIDATE ONLY: not selected by RuntimeMigrationSelection.
-- Base: official team V1-V15, including Tournament V14 and Spring Batch V15.
-- V16-V18 are occupied on origin/feat/venue-court-schedule; reserve V19 with owners before promotion.
-- Never apply to the historical Booking V14/V15 test lineage.

DELIMITER $$
CREATE PROCEDURE sporthub_booking_v19_preflight()
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE()
        AND table_name IN ('vouchers','payments','reviews','voucher_usages','payos_webhook_events')) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Booking V19 requires official team schema; unexpected financial/review tables';
    END IF;
    IF EXISTS (SELECT 1 FROM bookings
        WHERE status NOT IN ('PENDING','CONFIRMED','COMPLETED','CANCELLED','EXPIRED')
        OR booking_type NOT IN ('PRIVATE','OPEN_PLAY')) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Booking V19: unsupported historical booking status/type';
    END IF;
    IF EXISTS (SELECT 1 FROM bookings b WHERE b.created_at IS NULL AND b.updated_at IS NULL
        AND NOT EXISTS (SELECT 1 FROM booking_details d WHERE d.booking_id=b.id AND d.created_at IS NOT NULL)) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Booking V19: creation time requires explicit reconciliation';
    END IF;
END$$
CALL sporthub_booking_v19_preflight()$$
DROP PROCEDURE sporthub_booking_v19_preflight$$
DELIMITER ;

CREATE TABLE vouchers (
    id BIGINT NOT NULL AUTO_INCREMENT,
    code VARCHAR(50) NOT NULL,
    name VARCHAR(150) NULL,
    description VARCHAR(500) NULL,
    discount_type ENUM('PERCENTAGE','FIXED') NOT NULL,
    discount_value DECIMAL(12,2) NOT NULL,
    min_order_amount DECIMAL(12,2) NULL,
    max_discount_amount DECIMAL(12,2) NULL,
    start_at DATETIME(6) NOT NULL,
    end_at DATETIME(6) NOT NULL,
    usage_limit INT NULL,
    per_user_limit INT NULL,
    status VARCHAR(30) NULL,
    created_by BIGINT NULL,
    created_at DATETIME(6) NULL,
    updated_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_vouchers_code UNIQUE (code),
    INDEX idx_vouchers_created_by (created_by),
    CONSTRAINT fk_vouchers_created_by FOREIGN KEY (created_by) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- V4 already owns bookings, booking_details, their primary keys and base foreign keys.
ALTER TABLE bookings
    ADD COLUMN voucher_id BIGINT NULL,
    ADD COLUMN min_players INT NULL,
    ADD COLUMN max_players INT NULL,
    ADD COLUMN join_deadline DATETIME(6) NULL,
    ADD COLUMN cancelled_by BIGINT NULL,
    ADD COLUMN cancelled_at DATETIME(6) NULL,
    ADD COLUMN cancellation_source ENUM('CUSTOMER','COURT') NULL,
    ADD COLUMN cancellation_reason VARCHAR(500) NULL,
    ADD COLUMN request_fingerprint VARCHAR(64) NULL,
    ADD COLUMN quote_revision VARCHAR(64) NULL,
    ADD COLUMN created_by BIGINT NULL,
    ADD CONSTRAINT fk_bookings_voucher FOREIGN KEY (voucher_id) REFERENCES vouchers(id);

-- Only recover from timestamps already present. Never invent timestamps, identities or receipts.
UPDATE bookings b
SET b.created_at=COALESCE((SELECT MIN(d.created_at) FROM booking_details d WHERE d.booking_id=b.id),b.updated_at)
WHERE b.created_at IS NULL;
ALTER TABLE bookings
    MODIFY booking_code VARCHAR(50) NOT NULL,
    MODIFY status ENUM('PENDING','CONFIRMED','COMPLETED','CANCELLED','EXPIRED') NOT NULL,
    MODIFY booking_type ENUM('PRIVATE','OPEN_PLAY') NOT NULL,
    MODIFY created_at DATETIME(6) NOT NULL;
CREATE INDEX idx_booking_detail_occupancy ON booking_details(court_id,booking_date,time_slot_id);

CREATE TABLE payments (
    id BIGINT NOT NULL AUTO_INCREMENT,
    booking_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    payment_method ENUM('CASH','BANK_TRANSFER','MOMO','VNPAY') NOT NULL,
    transaction_code VARCHAR(100) NULL,
    amount DECIMAL(12,2) NOT NULL,
    refunded_amount DECIMAL(12,2) NOT NULL DEFAULT 0,
    refunded_at DATETIME(6) NULL,
    refund_transaction_code VARCHAR(100) NULL,
    status ENUM('PENDING','COMPLETED','FAILED','PARTIALLY_REFUNDED','REFUNDED') NOT NULL,
    paid_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NULL,
    order_code BIGINT NULL,
    payment_link_id VARCHAR(100) NULL,
    checkout_url VARCHAR(1000) NULL,
    qr_code TEXT NULL,
    provider_expires_at DATETIME(6) NULL,
    reconciliation_reason VARCHAR(40) NULL,
    received_amount DECIMAL(12,2) NOT NULL DEFAULT 0,
    revenue_owner_id BIGINT NULL,
    revenue_venue_id BIGINT NULL,
    refund_requested_amount DECIMAL(12,2) NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT uk_payments_booking UNIQUE (booking_id),
    CONSTRAINT uk_payments_transaction_code UNIQUE (transaction_code),
    CONSTRAINT uk_payments_refund_transaction_code UNIQUE (refund_transaction_code),
    CONSTRAINT uk_payos_order_code UNIQUE (order_code),
    INDEX idx_payments_user (user_id),
    CONSTRAINT fk_payments_booking FOREIGN KEY (booking_id) REFERENCES bookings(id),
    CONSTRAINT fk_payments_user FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE reviews (
    id BIGINT NOT NULL AUTO_INCREMENT,
    booking_id BIGINT NOT NULL,
    court_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    rating INT NOT NULL,
    comment TEXT NULL,
    status VARCHAR(30) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_reviews_booking UNIQUE (booking_id),
    INDEX idx_reviews_court (court_id),
    INDEX idx_reviews_user (user_id),
    CONSTRAINT fk_reviews_booking FOREIGN KEY (booking_id) REFERENCES bookings(id),
    CONSTRAINT fk_reviews_court FOREIGN KEY (court_id) REFERENCES courts(id),
    CONSTRAINT fk_reviews_user FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE voucher_usages (
    id BIGINT NOT NULL AUTO_INCREMENT,
    voucher_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    booking_id BIGINT NOT NULL,
    discount_amount DECIMAL(12,2) NOT NULL,
    used_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_voucher_user_booking UNIQUE (voucher_id,user_id,booking_id),
    INDEX idx_voucher_usages_user (user_id),
    INDEX idx_voucher_usages_booking (booking_id),
    CONSTRAINT fk_voucher_usages_voucher FOREIGN KEY (voucher_id) REFERENCES vouchers(id),
    CONSTRAINT fk_voucher_usages_user FOREIGN KEY (user_id) REFERENCES users(id),
    CONSTRAINT fk_voucher_usages_booking FOREIGN KEY (booking_id) REFERENCES bookings(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Raw reconciliation identifiers intentionally have no FK or fabricated Owner attribution.
CREATE TABLE payos_webhook_events (
    id VARCHAR(64) NOT NULL,
    payment_id BIGINT NULL,
    order_code BIGINT NULL,
    reference VARCHAR(100) NULL,
    amount DECIMAL(12,2) NULL,
    outcome VARCHAR(40) NULL,
    received_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    INDEX ix_payos_event_reference (payment_id,reference)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
