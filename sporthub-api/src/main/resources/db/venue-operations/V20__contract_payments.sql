-- Preserve installed contracts and immutable payment history; legacy acceptance remains effective.
ALTER TABLE owner_platform_contracts
 ADD COLUMN plan_name_snapshot VARCHAR(150) NULL,
 ADD COLUMN rejected_by BIGINT NULL,
 ADD COLUMN rejected_at DATETIME(6) NULL,
 ADD COLUMN terminated_by BIGINT NULL,
 ADD COLUMN terminated_at DATETIME(6) NULL;
UPDATE owner_platform_contracts c JOIN platform_plans p ON p.id=c.plan_id SET c.plan_name_snapshot=p.name;
ALTER TABLE owner_staff_contracts ADD COLUMN owner_activated_at DATETIME(6) NULL;
ALTER TABLE platform_invoices
 ADD COLUMN due_at DATETIME(6) NULL,
 ADD COLUMN transfer_reference VARCHAR(40) NULL,
 ADD COLUMN bank_bin VARCHAR(6) NULL,
 ADD COLUMN bank_account VARCHAR(34) NULL,
 ADD COLUMN bank_holder VARCHAR(150) NULL,
 ADD COLUMN qr_issued_at DATETIME(6) NULL;
UPDATE platform_invoices SET due_at=period_start_at,transfer_reference=CONCAT('SHPHI',id);
ALTER TABLE platform_invoices ADD CONSTRAINT uq_platform_transfer_reference UNIQUE(transfer_reference);
CREATE TABLE contract_receiving_accounts (
 user_id BIGINT NOT NULL PRIMARY KEY,
 bank_bin VARCHAR(6) NOT NULL,
 account_number VARCHAR(34) NOT NULL,
 account_holder VARCHAR(150) NOT NULL,
 updated_at DATETIME(6) NOT NULL,
 CONSTRAINT fk_contract_bank_user FOREIGN KEY(user_id) REFERENCES users(id)
);
