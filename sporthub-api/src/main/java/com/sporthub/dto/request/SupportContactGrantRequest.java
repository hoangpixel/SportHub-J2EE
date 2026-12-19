package com.sporthub.dto.request;

import jakarta.validation.constraints.*;

public record SupportContactGrantRequest(
        @NotNull Long operatorId,
        @NotNull Long customerUserId,
        @NotBlank @Size(max = 500) String reason,
        Long venueId,
        Long tournamentId) {
    public SupportContactGrantRequest(Long operatorId, Long customerUserId, String reason) {
        this(operatorId, customerUserId, reason, null, null);
    }
}
