ALTER TABLE tournaments
    ADD COLUMN format_options TEXT,
    ADD COLUMN cancellation_reason VARCHAR(500);

ALTER TABLE tournament_rounds ADD COLUMN group_name VARCHAR(30);
ALTER TABLE tournament_teams ADD COLUMN draw_lot INT;
