package com.sporthub.repository;

import com.sporthub.config.SupportVisibilityMigration;
import com.sporthub.entity.SupportConversation;
import com.sporthub.entity.SupportConversationVisibility;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class SupportVisibilityRepository {
    private final JdbcTemplate jdbc;
    private final Environment environment;

    public boolean available() {
        return SupportVisibilityMigration.available(environment);
    }

    public Specification<SupportConversation> visibleInInbox(long userId) {
        if (!available()) return (conversation, query, cb) -> cb.conjunction();
        return (conversation, query, cb) -> {
            var hidden = query.subquery(Integer.class);
            var visibility = hidden.from(SupportConversationVisibility.class);
            hidden.select(cb.literal(1)).where(
                    cb.equal(visibility.get("conversationId"), conversation.get("id")),
                    cb.equal(visibility.get("userId"), userId),
                    cb.isTrue(visibility.get("hidden")));
            return cb.not(cb.exists(hidden));
        };
    }

    // Both writes run under the same conversation row lock as sendMessage.
    public void hide(long conversationId, long userId) {
        if (jdbc.update("""
                UPDATE support_conversation_visibility SET hidden = TRUE
                WHERE conversation_id = ? AND user_id = ?
                """, conversationId, userId) == 0
                && !Boolean.TRUE.equals(jdbc.queryForObject("""
                        SELECT EXISTS (SELECT 1 FROM support_conversation_visibility
                        WHERE conversation_id = ? AND user_id = ?)
                        """, Boolean.class, conversationId, userId))) {
            jdbc.update("""
                    INSERT INTO support_conversation_visibility (conversation_id, user_id, hidden)
                    VALUES (?, ?, TRUE)
                    """, conversationId, userId);
        }
    }

    public void showToRecipients(long conversationId, long senderId) {
        if (!available()) return;
        jdbc.update("""
                UPDATE support_conversation_visibility SET hidden = FALSE
                WHERE conversation_id = ? AND user_id <> ? AND hidden = TRUE
                """, conversationId, senderId);
    }
}
