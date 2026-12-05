package com.sporthub.dto.response;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import java.time.LocalDateTime;

public record AdminRankResponse(
        @JsonSerialize(using = ToStringSerializer.class) Long id,
        @JsonSerialize(using = ToStringSerializer.class) Long userId,
        String username,
        String email,
        String fullName,
        String avatarUrl,
        @JsonSerialize(using = ToStringSerializer.class) Long sportId,
        String sportName,
        int ratingPoints,
        String rankTier,
        int rankedMatches,
        int wins,
        int losses,
        int draws,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {}
