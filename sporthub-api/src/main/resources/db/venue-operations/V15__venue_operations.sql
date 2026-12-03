-- V3 and V4 already provide venues, courts, bookings and reservation details.
CREATE TABLE open_play_sessions (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    booking_id BIGINT NOT NULL UNIQUE,
    court_id BIGINT NOT NULL,
    title VARCHAR(150) NOT NULL,
    description VARCHAR(500),
    level VARCHAR(30) NOT NULL,
    capacity INT NOT NULL,
    start_at DATETIME(6) NOT NULL,
    end_at DATETIME(6) NOT NULL,
    join_deadline DATETIME(6) NOT NULL,
    FOREIGN KEY (booking_id) REFERENCES bookings(id),
    FOREIGN KEY (court_id) REFERENCES courts(id),
    INDEX idx_open_play_start (start_at,id)
);
CREATE TABLE booking_participants (
    booking_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    joined_at DATETIME(6) NOT NULL,
    PRIMARY KEY (booking_id,user_id),
    FOREIGN KEY (booking_id) REFERENCES bookings(id),
    FOREIGN KEY (user_id) REFERENCES users(id)
);

CREATE TABLE platform_plans (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    code VARCHAR(40) NOT NULL UNIQUE,
    name VARCHAR(150) NOT NULL,
    fee_amount DECIMAL(18,2) NOT NULL,
    billing_cycle VARCHAR(10) NOT NULL,
    currency CHAR(3) NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE owner_platform_contracts (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_user_id BIGINT NOT NULL,
    plan_id BIGINT NOT NULL,
    term_start_at DATETIME(6) NOT NULL,
    term_end_at DATETIME(6) NOT NULL,
    agreed_fee DECIMAL(18,2) NOT NULL,
    currency CHAR(3) NOT NULL,
    billing_cycle VARCHAR(10) NOT NULL,
    status VARCHAR(24) NOT NULL,
    owner_accepted_at DATETIME(6) NOT NULL,
    approved_by_admin_id BIGINT,
    admin_approved_at DATETIME(6),
    FOREIGN KEY (owner_user_id) REFERENCES users(id),
    FOREIGN KEY (plan_id) REFERENCES platform_plans(id),
    FOREIGN KEY (approved_by_admin_id) REFERENCES users(id),
    INDEX idx_platform_contract_owner (owner_user_id, status, term_start_at, term_end_at)
);

CREATE TABLE platform_invoices (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    contract_id BIGINT NOT NULL,
    period_start_at DATETIME(6) NOT NULL,
    period_end_at DATETIME(6) NOT NULL,
    amount_due DECIMAL(18,2) NOT NULL,
    status VARCHAR(20) NOT NULL,
    FOREIGN KEY (contract_id) REFERENCES owner_platform_contracts(id),
    UNIQUE (contract_id, period_start_at)
);

CREATE TABLE platform_payments (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    invoice_id BIGINT NOT NULL UNIQUE,
    amount DECIMAL(18,2) NOT NULL,
    currency CHAR(3) NOT NULL,
    provider_ref VARCHAR(100) NOT NULL UNIQUE,
    verified_by BIGINT NOT NULL,
    verified_at DATETIME(6) NOT NULL,
    FOREIGN KEY (invoice_id) REFERENCES platform_invoices(id),
    FOREIGN KEY (verified_by) REFERENCES users(id)
);

CREATE TABLE owner_staff_contracts (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_user_id BIGINT NOT NULL,
    staff_user_id BIGINT NOT NULL,
    start_at DATETIME(6) NOT NULL,
    end_at DATETIME(6) NOT NULL,
    agreed_rate DECIMAL(18,2) NOT NULL,
    currency CHAR(3) NOT NULL,
    terms VARCHAR(2000) NOT NULL,
    status VARCHAR(20) NOT NULL,
    owner_signed_at DATETIME(6) NOT NULL,
    staff_signed_at DATETIME(6),
    terminated_at DATETIME(6),
    active_staff_id BIGINT GENERATED ALWAYS AS
        (CASE WHEN status='ACTIVE' THEN staff_user_id ELSE NULL END) VIRTUAL,
    UNIQUE (active_staff_id),
    FOREIGN KEY (owner_user_id) REFERENCES users(id),
    FOREIGN KEY (staff_user_id) REFERENCES users(id),
    INDEX idx_staff_contract_interval (staff_user_id,status,start_at,end_at),
    CHECK (start_at < end_at),
    CHECK (owner_user_id <> staff_user_id)
);

ALTER TABLE venue_staff_assignments ADD COLUMN staff_contract_id BIGINT;
ALTER TABLE venue_staff_assignments ADD FOREIGN KEY (staff_contract_id) REFERENCES owner_staff_contracts(id);
ALTER TABLE support_contact_grants ADD COLUMN staff_contract_id BIGINT;
ALTER TABLE support_contact_grants ADD FOREIGN KEY (staff_contract_id) REFERENCES owner_staff_contracts(id);
ALTER TABLE support_contact_grants
    ADD COLUMN grant_scope_key VARCHAR(64) GENERATED ALWAYS AS
        (CONCAT(COALESCE(venue_id,0),':',COALESCE(tournament_id,0),':',COALESCE(staff_contract_id,0))) VIRTUAL,
    ADD UNIQUE KEY uk_support_contact_scope (operator_id,customer_id,grant_scope_key);
ALTER TABLE support_contact_grants DROP INDEX uk_support_contact;

CREATE TABLE staff_payroll_periods (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    staff_contract_id BIGINT NOT NULL,
    period_start_at DATETIME(6) NOT NULL,
    period_end_at DATETIME(6) NOT NULL,
    gross_amount DECIMAL(18,2) NOT NULL,
    adjustment_amount DECIMAL(18,2) NOT NULL,
    net_amount DECIMAL(18,2) NOT NULL,
    due_at DATETIME(6) NOT NULL,
    finalized_by BIGINT NOT NULL,
    finalized_at DATETIME(6) NOT NULL,
    UNIQUE (staff_contract_id,period_start_at),
    FOREIGN KEY (staff_contract_id) REFERENCES owner_staff_contracts(id),
    FOREIGN KEY (finalized_by) REFERENCES users(id)
);

CREATE TABLE staff_salary_payments (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    payroll_period_id BIGINT NOT NULL,
    amount DECIMAL(18,2) NOT NULL,
    external_ref VARCHAR(100) NOT NULL UNIQUE,
    verified_by BIGINT NOT NULL,
    verified_at DATETIME(6) NOT NULL,
    FOREIGN KEY (payroll_period_id) REFERENCES staff_payroll_periods(id),
    FOREIGN KEY (verified_by) REFERENCES users(id)
);

ALTER TABLE platform_plans
    ADD COLUMN terms TEXT NULL,
    ADD COLUMN terms_version VARCHAR(40) NULL,
    ADD COLUMN terms_hash CHAR(64) NULL,
    ADD COLUMN max_venues INT NULL,
    ADD COLUMN max_staff INT NULL;


ALTER TABLE owner_platform_contracts
    ADD COLUMN terms_snapshot TEXT NULL,
    ADD COLUMN terms_version VARCHAR(40) NULL,
    ADD COLUMN terms_hash CHAR(64) NULL,
    ADD COLUMN terms_accepted_at DATETIME(6) NULL,
    ADD COLUMN max_venues INT NULL,
    ADD COLUMN max_staff INT NULL;

-- Existing contracts retain their actual acceptance history. Do not fabricate consent.
-- NULL limits mean unlimited, preserving the previously agreed legacy entitlements.
ALTER TABLE platform_plans
    ADD CONSTRAINT ck_plan_limits CHECK ((max_venues IS NULL OR max_venues>=0) AND (max_staff IS NULL OR max_staff>=0));
ALTER TABLE owner_platform_contracts
    ADD CONSTRAINT ck_contract_limits CHECK ((max_venues IS NULL OR max_venues>=0) AND (max_staff IS NULL OR max_staff>=0));

ALTER TABLE tournaments
    ADD COLUMN format_options TEXT,
    ADD COLUMN cancellation_reason VARCHAR(500);

ALTER TABLE tournament_rounds ADD COLUMN group_name VARCHAR(30);
ALTER TABLE tournament_teams ADD COLUMN draw_lot INT;

ALTER TABLE matches
    ADD COLUMN loser_next_match_id BIGINT,
    ADD COLUMN loser_next_match_slot VARCHAR(20),
    ADD COLUMN is_third_place BOOLEAN NOT NULL DEFAULT FALSE,
    ADD CONSTRAINT fk_matches_loser_next FOREIGN KEY (loser_next_match_id) REFERENCES matches (id);

ALTER TABLE matches ADD COLUMN competitive_score TEXT;

ALTER TABLE matches
    ADD COLUMN result_kind VARCHAR(30),
    ADD COLUMN result_reason VARCHAR(500),
    ADD COLUMN forfeiting_team_id BIGINT,
    ADD COLUMN rating_policy VARCHAR(50),
    ADD FOREIGN KEY (forfeiting_team_id) REFERENCES tournament_teams(id);
