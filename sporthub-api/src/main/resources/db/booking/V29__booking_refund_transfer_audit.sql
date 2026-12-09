ALTER TABLE booking_refund_requests
    MODIFY COLUMN bank_name VARCHAR(100) NULL,
    MODIFY COLUMN account_number VARCHAR(34) NULL,
    MODIFY COLUMN account_holder VARCHAR(120) NULL,
    ADD COLUMN transfer_started_at DATETIME(6) NULL,
    ADD COLUMN confirmed_by BIGINT NULL,
    ADD COLUMN transfer_workflow BOOLEAN NULL;
