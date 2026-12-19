package com.sporthub.entity;

import com.sporthub.enums.SupportMessageType;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(
        name = "support_messages",
        indexes = {
            @Index(name = "idx_support_message_conversation", columnList = "conversation_id"),
            @Index(name = "idx_support_message_sender", columnList = "sender_id"),
            @Index(name = "idx_support_message_sent_at", columnList = "sent_at")
        })
@Getter
@Setter
@NoArgsConstructor
public class SupportMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "conversation_id", nullable = false)
    private SupportConversation conversation;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sender_id", nullable = false)
    private User sender;

    @Lob
    @Column(nullable = false)
    private String content;

    @Enumerated(EnumType.STRING)
    @Column(name = "message_type", nullable = false, length = 30)
    private SupportMessageType messageType = SupportMessageType.TEXT;

    @Column(name = "sent_at", nullable = false, updatable = false)
    private LocalDateTime sentAt;

    @Column(name = "edited_at")
    private LocalDateTime editedAt;

    @Column(name = "is_deleted", nullable = false)
    private Boolean deleted = false;

    @PrePersist
    public void prePersist() {
        sentAt = LocalDateTime.now();

        if (messageType == null) {
            messageType = SupportMessageType.TEXT;
        }

        if (deleted == null) {
            deleted = false;
        }
    }
}
