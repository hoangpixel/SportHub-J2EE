package com.sporthub.repository;

import com.sporthub.entity.SupportMessage;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SupportMessageRepository
        extends JpaRepository<SupportMessage, Long> {

    @org.springframework.data.jpa.repository.Query(
        "select min(m.id) from SupportMessage m where m.conversation.id=:conversationId")
    Long findFirstMessageId(@org.springframework.data.repository.query.Param("conversationId") Long conversationId);

    Page<SupportMessage>
    findByConversation_IdAndDeletedFalseOrderBySentAtDesc(
            Long conversationId,
            Pageable pageable
    );
}
