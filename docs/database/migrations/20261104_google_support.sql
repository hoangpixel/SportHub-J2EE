-- Apply ONCE before starting this release, on the existing Hibernate-created MySQL schema.
-- Take a backup first. MySQL DDL commits implicitly. No rows or existing tables are deleted.
-- Existing users.id and support_conversations.id must be signed BIGINT (Java Long).
ALTER TABLE users MODIFY password_hash VARCHAR(255) NULL;
CREATE TABLE user_auth_providers (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 user_id BIGINT NOT NULL,
 provider VARCHAR(20) NOT NULL,
 provider_subject VARCHAR(255) NOT NULL,
 created_at DATETIME(6) NOT NULL,
 CONSTRAINT uk_auth_provider_subject UNIQUE(provider,provider_subject),
 CONSTRAINT uk_auth_user_provider UNIQUE(user_id,provider),
 CONSTRAINT fk_auth_user FOREIGN KEY(user_id) REFERENCES users(id)
);
ALTER TABLE support_conversations ADD COLUMN initiated_by_user_id BIGINT NULL;
ALTER TABLE support_conversations ADD COLUMN assigned_at DATETIME(6) NULL;
ALTER TABLE support_conversations ADD COLUMN resolved_at DATETIME(6) NULL;
ALTER TABLE support_conversations ADD COLUMN closed_at DATETIME(6) NULL;
ALTER TABLE support_conversations ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE support_conversations ADD COLUMN venue_id BIGINT NULL;
ALTER TABLE support_conversations ADD COLUMN tournament_id BIGINT NULL;
ALTER TABLE support_conversations ADD CONSTRAINT fk_support_initiator FOREIGN KEY(initiated_by_user_id) REFERENCES users(id);
ALTER TABLE support_conversations ADD CONSTRAINT fk_support_venue FOREIGN KEY(venue_id) REFERENCES venues(id);
ALTER TABLE support_conversations ADD CONSTRAINT fk_support_tournament FOREIGN KEY(tournament_id) REFERENCES tournaments(id);
-- Existing initiator/assignment timestamps are unknown; do not fabricate historical events.
CREATE TABLE support_conversation_events (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 conversation_id BIGINT NOT NULL,
 actor_user_id BIGINT NOT NULL,
 event_type VARCHAR(30) NOT NULL,
 old_status VARCHAR(30), new_status VARCHAR(30),
 old_assignee_id BIGINT, new_assignee_id BIGINT,
 note VARCHAR(500), created_at DATETIME(6) NOT NULL,
 CONSTRAINT fk_support_event_conversation FOREIGN KEY(conversation_id) REFERENCES support_conversations(id),
 CONSTRAINT fk_support_event_actor FOREIGN KEY(actor_user_id) REFERENCES users(id)
);
CREATE INDEX idx_support_event_conversation ON support_conversation_events(conversation_id,id);
CREATE TABLE support_contact_grants (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 operator_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, granted_by BIGINT NOT NULL,
 venue_id BIGINT NULL, tournament_id BIGINT NULL,
 reason VARCHAR(500) NOT NULL, created_at DATETIME(6) NOT NULL,
 CONSTRAINT fk_grant_venue FOREIGN KEY(venue_id) REFERENCES venues(id),
 CONSTRAINT fk_grant_tournament FOREIGN KEY(tournament_id) REFERENCES tournaments(id),
 CONSTRAINT uk_support_contact UNIQUE(operator_id,customer_id),
 CONSTRAINT fk_support_grant_operator FOREIGN KEY(operator_id) REFERENCES users(id),
 CONSTRAINT fk_support_grant_customer FOREIGN KEY(customer_id) REFERENCES users(id),
 CONSTRAINT fk_support_grant_actor FOREIGN KEY(granted_by) REFERENCES users(id)
);
