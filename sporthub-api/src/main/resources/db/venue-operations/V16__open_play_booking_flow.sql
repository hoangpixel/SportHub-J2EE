-- Existing hosts already count as one person. Existing client payloads keep this default.
ALTER TABLE open_play_sessions
    ADD COLUMN existing_group_size INT NOT NULL DEFAULT 1,
    ADD COLUMN fee_per_person_vnd BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_open_play_group CHECK (existing_group_size >= 1 AND existing_group_size <= capacity),
    ADD CONSTRAINT ck_open_play_fee CHECK (fee_per_person_vnd >= 0);
ALTER TABLE courts
    ADD COLUMN open_play_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN open_play_max_capacity INT NOT NULL DEFAULT 100,
    ADD COLUMN open_play_close_before_minutes INT NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_court_open_play_capacity CHECK (open_play_max_capacity BETWEEN 2 AND 100),
    ADD CONSTRAINT ck_court_open_play_close CHECK (open_play_close_before_minutes BETWEEN 0 AND 10080);
