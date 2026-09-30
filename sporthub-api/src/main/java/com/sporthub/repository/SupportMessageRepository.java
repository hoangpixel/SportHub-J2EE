package com.sporthub.repository;

import com.sporthub.entity.SupportMessage;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SupportMessageRepository
        extends JpaRepository<SupportMessage, Long> {

    Page<SupportMessage>
    findByConversation_IdAndDeletedFalseOrderBySentAtDesc(
            Long conversationId,
            Pageable pageable
    );
}