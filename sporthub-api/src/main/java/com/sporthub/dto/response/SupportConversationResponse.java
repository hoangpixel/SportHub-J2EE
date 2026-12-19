package com.sporthub.dto.response;

import com.sporthub.enums.SupportStatus;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class SupportConversationResponse {

    private Long venueId;
    private Long tournamentId;
    private Long id;
    private SupportUserSummaryResponse customer;
    private SupportUserSummaryResponse assignedStaff;
    private String subject;
    private SupportStatus status;
    private LocalDateTime lastMessageAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Long initiatedByUserId;
    private LocalDateTime assignedAt;
    private LocalDateTime resolvedAt;
    private LocalDateTime closedAt;
}
