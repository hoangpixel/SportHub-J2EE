package com.sporthub.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDateTime;

public record VenueStaffResponse(
        Long userId,
        String username,
        String fullName,
        @JsonProperty("isActive") boolean active,
        LocalDateTime assignedAt,
        LocalDateTime revokedAt,
        boolean canOperate) {}
