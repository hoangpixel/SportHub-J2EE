CREATE TABLE booking_groups (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    court_id BIGINT NOT NULL,
    request_id CHAR(36) COLLATE ascii_bin NOT NULL,
    request_fingerprint CHAR(64) COLLATE ascii_bin NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    months INT NOT NULL,
    weekdays VARCHAR(13) NOT NULL,
    fixed_slot_ids VARCHAR(1000) NOT NULL,
    status ENUM('PENDING','CONFIRMED','COMPLETED','CANCELLED','EXPIRED') NOT NULL,
    subtotal DECIMAL(12,2) NOT NULL,
    discount_percent INT NOT NULL,
    discount_amount DECIMAL(12,2) NOT NULL,
    total_amount DECIMAL(12,2) NOT NULL,
    total_minutes INT NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_booking_group_request (user_id, request_id),
    INDEX idx_booking_group_court (court_id),
    INDEX idx_booking_group_expiry (status, expires_at),
    CONSTRAINT fk_booking_group_user FOREIGN KEY (user_id) REFERENCES users(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_booking_group_court FOREIGN KEY (court_id) REFERENCES courts(id) ON UPDATE RESTRICT ON DELETE RESTRICT
);

ALTER TABLE courts
    ADD COLUMN recurring_enabled BOOLEAN NOT NULL DEFAULT 0,
    ADD COLUMN recurring_discount_one INT NOT NULL DEFAULT 5,
    ADD COLUMN recurring_discount_two INT NOT NULL DEFAULT 10,
    ADD COLUMN recurring_discount_three INT NOT NULL DEFAULT 15,
    ADD COLUMN recurring_min_sessions INT NOT NULL DEFAULT 4;

ALTER TABLE bookings
    ADD COLUMN booking_group_id BIGINT NULL,
    ADD INDEX idx_bookings_group (booking_group_id),
    ADD CONSTRAINT fk_bookings_group FOREIGN KEY (booking_group_id) REFERENCES booking_groups(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    ADD CONSTRAINT chk_bookings_group_private CHECK (booking_group_id IS NULL OR booking_type = 'PRIVATE');

ALTER TABLE payments
    MODIFY COLUMN booking_id BIGINT NULL,
    ADD COLUMN booking_group_id BIGINT NULL,
    ADD UNIQUE KEY uq_payments_group (booking_group_id),
    ADD CONSTRAINT fk_payments_group FOREIGN KEY (booking_group_id) REFERENCES booking_groups(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    ADD CONSTRAINT chk_payments_target CHECK ((booking_id IS NOT NULL AND booking_group_id IS NULL) OR (booking_id IS NULL AND booking_group_id IS NOT NULL));
