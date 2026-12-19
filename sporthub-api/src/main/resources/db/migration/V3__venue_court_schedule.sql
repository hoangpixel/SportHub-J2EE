ALTER TABLE courts
    ADD COLUMN price_per_hour DECIMAL(12,2) NOT NULL DEFAULT 0,
    ADD COLUMN peak_price_per_hour DECIMAL(12,2) NULL,
    ADD COLUMN peak_start_time TIME(6) NULL,
    ADD COLUMN peak_end_time TIME(6) NULL;

ALTER TABLE court_schedules
    ADD COLUMN available BIT(1) NOT NULL DEFAULT b'1';

UPDATE court_schedules SET available = is_active WHERE is_active IS NOT NULL;
CREATE TABLE IF NOT EXISTS venue_staff_assignments (
    venue_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    is_active BIT(1) NOT NULL,
    assigned_at DATETIME(6) NOT NULL,
    revoked_at DATETIME(6) NULL,
    PRIMARY KEY (venue_id, user_id),
    INDEX idx_venue_staff_user_active (user_id, is_active),
    CONSTRAINT fk_venue_staff_venue FOREIGN KEY (venue_id) REFERENCES venues (id),
    CONSTRAINT fk_venue_staff_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB;

