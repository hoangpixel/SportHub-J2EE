CREATE TABLE bookings (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    booking_code VARCHAR(40) NOT NULL,
    booking_date DATE NOT NULL,
    subtotal DECIMAL(12,2) NOT NULL,
    discount_amount DECIMAL(12,2) NOT NULL,
    total_amount DECIMAL(12,2) NOT NULL,
    status VARCHAR(30) NOT NULL,
    booking_type VARCHAR(30) NOT NULL,
    note VARCHAR(500),
    created_at DATETIME(6),
    updated_at DATETIME(6),
    CONSTRAINT uk_bookings_booking_code UNIQUE (booking_code),
    CONSTRAINT fk_bookings_user FOREIGN KEY (user_id) REFERENCES users (id)
);

CREATE TABLE booking_details (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    booking_id BIGINT NOT NULL,
    court_id BIGINT NOT NULL,
    time_slot_id BIGINT NOT NULL,
    booking_date DATE NOT NULL,
    unit_price DECIMAL(12,2) NOT NULL,
    created_at DATETIME(6),
    INDEX idx_booking_details_court_date (court_id, booking_date),
    INDEX idx_booking_details_booking (booking_id),
    CONSTRAINT fk_booking_details_booking FOREIGN KEY (booking_id) REFERENCES bookings (id),
    CONSTRAINT fk_booking_details_court FOREIGN KEY (court_id) REFERENCES courts (id),
    CONSTRAINT fk_booking_details_time_slot FOREIGN KEY (time_slot_id) REFERENCES time_slots (id)
);
