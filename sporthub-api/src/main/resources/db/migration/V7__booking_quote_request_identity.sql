-- Existing booking codes already provide the unique request namespace (SH + UUID).
-- Old bookings remain readable and legacy reservation replay is checked from saved details.
ALTER TABLE bookings
    ADD COLUMN request_fingerprint VARCHAR(64) NULL,
    ADD COLUMN quote_revision VARCHAR(64) NULL;
