CREATE TABLE support_conversation_visibility (
    conversation_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    hidden BOOLEAN NOT NULL,
    PRIMARY KEY (conversation_id, user_id),
    KEY idx_support_visibility_inbox (user_id, hidden, conversation_id),
    CONSTRAINT fk_support_visibility_conversation FOREIGN KEY (conversation_id) REFERENCES support_conversations (id),
    CONSTRAINT fk_support_visibility_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
