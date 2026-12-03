-- V14: UTC calendar dates intersect the exact half-open Season interval.
-- Match SCHEDULE/START/RESULT still require authoritative Instant validation.
DROP TRIGGER tr_v2_tournament_period;
DROP TRIGGER tr_v2_binding_insert;
DELIMITER $$
CREATE TRIGGER tr_v2_tournament_period BEFORE UPDATE ON tournaments FOR EACH ROW PRECEDES tr_start_tournament_status
BEGIN
    IF EXISTS(SELECT 1 FROM tournament_season_bindings b JOIN rank_seasons s ON s.id=b.season_id
        WHERE b.tournament_id=OLD.id AND (NEW.sport_id<>b.sport_id OR NEW.start_date IS NULL OR NEW.end_date IS NULL
            OR NEW.start_date>NEW.end_date OR NEW.start_date<DATE(s.start_at)
            OR CAST(NEW.end_date AS DATETIME)>=s.end_at)) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Tournament dates must intersect its immutable Season';
    END IF;
END$$
CREATE TRIGGER tr_v2_binding_insert BEFORE INSERT ON tournament_season_bindings FOR EACH ROW
BEGIN
    IF NEW.close_version<>1 OR NEW.registration_closed_at IS NOT NULL OR NOT EXISTS
        (SELECT 1 FROM tournaments t JOIN rank_seasons s ON s.id=NEW.season_id AND s.sport_id=t.sport_id
        WHERE t.id=NEW.tournament_id AND t.sport_id=NEW.sport_id AND t.created_by=NEW.created_by AND s.status='ACTIVE'
            AND s.enrollment_activated_at IS NOT NULL AND t.start_date<=t.end_date
            AND t.start_date>=DATE(s.start_at) AND CAST(t.end_date AS DATETIME)<s.end_at) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Verified active Season must intersect Tournament dates';
    END IF;
END$$
DELIMITER ;
