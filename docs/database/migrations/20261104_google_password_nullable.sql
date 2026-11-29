-- Safe to repeat. Use when Hibernate ddl-auto=update already created the new
-- authentication tables but left the legacy password_hash NOT NULL constraint.
-- Existing password hashes and all user rows remain unchanged.
ALTER TABLE users MODIFY COLUMN password_hash VARCHAR(255) NULL;
