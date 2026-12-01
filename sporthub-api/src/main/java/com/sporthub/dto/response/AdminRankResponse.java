package com.sporthub.dto.response;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import java.time.LocalDateTime;

/** Bounded projection of persisted values; decimal IDs preserve BIGINT precision in browsers. */
public record AdminRankResponse(
        @JsonSerialize(using = ToStringSerializer.class) Long id,
        @JsonSerialize(using = ToStringSerializer.class) Long userId,
        String username, String email, String fullName,
        @JsonSerialize(using = ToStringSerializer.class) Long sportId,
        String sportName, int ratingPoints, String rankTier,
        int rankedMatches, int wins, int losses, int draws,
        LocalDateTime createdAt, LocalDateTime updatedAt) {}
