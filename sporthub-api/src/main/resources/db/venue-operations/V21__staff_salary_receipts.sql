-- Receipt acknowledgements do not change immutable salary payments or the remaining payroll budget.
CREATE TABLE staff_salary_receipt_events (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 payment_id BIGINT NOT NULL,
 staff_user_id BIGINT NOT NULL,
 status VARCHAR(12) NOT NULL,
 note VARCHAR(500) NOT NULL,
 occurred_at DATETIME(6) NOT NULL,
 CONSTRAINT uq_salary_receipt_state UNIQUE(payment_id,status),
 CONSTRAINT fk_salary_receipt_payment FOREIGN KEY(payment_id) REFERENCES staff_salary_payments(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
 CONSTRAINT fk_salary_receipt_staff FOREIGN KEY(staff_user_id) REFERENCES users(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
 CONSTRAINT ck_salary_receipt_status CHECK(status IN ('CONFIRMED','DISPUTED')),
 CONSTRAINT ck_salary_receipt_note CHECK(status='CONFIRMED' OR CHAR_LENGTH(TRIM(note))>0)
) ENGINE=InnoDB;
DELIMITER $$
CREATE TRIGGER tr_salary_receipt_update BEFORE UPDATE ON staff_salary_receipt_events FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Salary receipt history is immutable'; END$$
CREATE TRIGGER tr_salary_receipt_delete BEFORE DELETE ON staff_salary_receipt_events FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Salary receipt history is immutable'; END$$
DELIMITER ;
