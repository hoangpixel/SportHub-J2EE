package com.sporthub.dto.response;

import java.time.LocalDateTime;

public record SupportEventResponse(
        Long id,
        SupportUserSummaryResponse actor,
        String eventType,
        String oldStatus,
        String newStatus,
        Long oldAssigneeId,
        Long newAssigneeId,
        String note,
        LocalDateTime createdAt) {}
