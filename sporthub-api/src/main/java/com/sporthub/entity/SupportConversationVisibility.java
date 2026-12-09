package com.sporthub.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import java.io.Serializable;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.Subselect;

// Read projection. The lineage guard validates the table on schemas that support V30.
@Entity
@Immutable
@Subselect("select conversation_id, user_id, hidden from support_conversation_visibility")
@IdClass(SupportConversationVisibility.Key.class)
public class SupportConversationVisibility {
    @Id private Long conversationId;
    @Id private Long userId;
    private boolean hidden;

    @EqualsAndHashCode
    @NoArgsConstructor
    public static class Key implements Serializable {
        private Long conversationId;
        private Long userId;
    }
}
