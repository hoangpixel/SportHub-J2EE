package com.sporthub.repository;

import com.sporthub.entity.SupportConversation;
import com.sporthub.enums.SupportStatus;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SupportConversationRepository
        extends JpaRepository<SupportConversation, Long>,
                org.springframework.data.jpa.repository.JpaSpecificationExecutor<
                        SupportConversation> {

    @org.springframework.data.jpa.repository.Lock(
            jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query(
            "select c from SupportConversation c where c.id=:id")
    Optional<SupportConversation> findLockedById(
            @org.springframework.data.repository.query.Param("id") Long id);

    Page<SupportConversation> findByCustomerUser_IdOrderByLastMessageAtDesc(
            Long customerUserId, Pageable pageable);

    Optional<SupportConversation> findByIdAndCustomerUser_Id(
            Long conversationId, Long customerUserId);

    Page<SupportConversation> findByAssignedStaff_IdOrderByLastMessageAtDesc(
            Long staffId, Pageable pageable);

    Page<SupportConversation> findByAssignedStaff_IdAndStatusOrderByLastMessageAtDesc(
            Long staffId, SupportStatus status, Pageable pageable);

    Page<SupportConversation> findByStatusOrderByLastMessageAtDesc(
            SupportStatus status, Pageable pageable);

    boolean existsByIdAndCustomerUser_Username(Long id, String username);
}
