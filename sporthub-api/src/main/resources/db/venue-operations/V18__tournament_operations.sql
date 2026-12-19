CREATE TABLE tournament_operation_events (
 command_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
 tournament_id BIGINT NOT NULL,
 revision BIGINT NOT NULL,
 operation VARCHAR(10) NOT NULL,
 actor_user_id BIGINT NOT NULL,
 reason VARCHAR(500) NOT NULL,
 previous_end_date DATE NOT NULL,
 resulting_end_date DATE NOT NULL,
 occurred_at DATETIME(6) NOT NULL,
 CONSTRAINT uq_tournament_operation_revision UNIQUE(tournament_id,revision),
 CONSTRAINT fk_tournament_operation_tournament FOREIGN KEY(tournament_id) REFERENCES tournaments(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
 CONSTRAINT fk_tournament_operation_actor FOREIGN KEY(actor_user_id) REFERENCES users(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
 CONSTRAINT ck_tournament_operation_revision CHECK(revision>0),
 CONSTRAINT ck_tournament_operation_type CHECK(operation IN ('EXTEND','STOP')),
 CONSTRAINT ck_tournament_operation_reason CHECK(CHAR_LENGTH(TRIM(reason))>0),
 CONSTRAINT ck_tournament_operation_dates CHECK((operation='EXTEND' AND resulting_end_date>previous_end_date) OR (operation='STOP' AND resulting_end_date=previous_end_date))
) ENGINE=InnoDB;
DELIMITER $$
CREATE TRIGGER tr_tournament_operation_update BEFORE UPDATE ON tournament_operation_events FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Tournament operation history is immutable'; END$$
CREATE TRIGGER tr_tournament_operation_delete BEFORE DELETE ON tournament_operation_events FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Tournament operation history is immutable'; END$$
DELIMITER ;
