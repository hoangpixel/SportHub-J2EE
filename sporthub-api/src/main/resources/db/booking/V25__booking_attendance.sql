CREATE TABLE booking_attendance (
    booking_detail_id BIGINT NOT NULL,
    checked_in_at DATETIME(6) NULL,
    checked_in_by BIGINT NULL,
    checked_out_at DATETIME(6) NULL,
    checked_out_by BIGINT NULL,
    no_show_at DATETIME(6) NULL,
    no_show_by BIGINT NULL,
    PRIMARY KEY (booking_detail_id),
    INDEX idx_attendance_check_in_actor (checked_in_by),
    INDEX idx_attendance_check_out_actor (checked_out_by),
    INDEX idx_attendance_no_show_actor (no_show_by),
    CONSTRAINT fk_attendance_detail FOREIGN KEY (booking_detail_id) REFERENCES booking_details(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_attendance_check_in_actor FOREIGN KEY (checked_in_by) REFERENCES users(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_attendance_check_out_actor FOREIGN KEY (checked_out_by) REFERENCES users(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_attendance_no_show_actor FOREIGN KEY (no_show_by) REFERENCES users(id) ON UPDATE RESTRICT ON DELETE RESTRICT
);
