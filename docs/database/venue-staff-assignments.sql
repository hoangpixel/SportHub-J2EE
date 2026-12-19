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
