-- Additive moderation metadata; existing sessions remain open under their booking/deadline rules.
ALTER TABLE open_play_sessions ADD COLUMN closed_at DATETIME(6) NULL;
ALTER TABLE open_play_sessions ADD COLUMN closed_by BIGINT NULL;
ALTER TABLE open_play_sessions ADD COLUMN closed_reason VARCHAR(500) NULL;
ALTER TABLE open_play_sessions ADD CONSTRAINT fk_open_play_closed_by FOREIGN KEY (closed_by) REFERENCES users(id);
ALTER TABLE open_play_sessions ADD CONSTRAINT ck_open_play_closure CHECK (
    (closed_at IS NULL AND closed_by IS NULL AND closed_reason IS NULL) OR
    (closed_at IS NOT NULL AND closed_by IS NOT NULL AND closed_reason IS NOT NULL AND CHAR_LENGTH(TRIM(closed_reason)) > 0)
);
CREATE INDEX ix_open_play_start_id ON open_play_sessions(start_at,id);
CREATE INDEX ix_open_play_court_start ON open_play_sessions(court_id,start_at);
