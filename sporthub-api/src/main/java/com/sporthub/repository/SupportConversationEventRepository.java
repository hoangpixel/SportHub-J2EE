package com.sporthub.repository;

import com.sporthub.entity.SupportConversationEvent;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SupportConversationEventRepository
        extends JpaRepository<SupportConversationEvent, Long> {
    Page<SupportConversationEvent> findByConversation_IdOrderByIdDesc(Long id, Pageable page);
}
