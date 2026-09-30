package com.sporthub.dto.response;

import com.sporthub.enums.SupportStatus;
import lombok.AllArgsConstructor;
import lombok.Getter;
import java.time.LocalDateTime;

@Getter
@AllArgsConstructor
public class SupportConversationResponse {

    private Long id;
    private SupportUserSummaryResponse customer;
    private SupportUserSummaryResponse assignedStaff;
    private String subject;
    private SupportStatus status;
    private LocalDateTime lastMessageAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}