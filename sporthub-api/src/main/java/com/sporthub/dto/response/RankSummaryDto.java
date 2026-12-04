package com.sporthub.dto.response;

import java.time.LocalDateTime;

public record RankSummaryDto(
        Long userId,
        String username,
        String fullName,
        String avatarUrl,
        Long sportId,
        String sportName,
        int ratingPoints,
        String rankTier,
        int rankedMatches,
        int wins,
        int losses,
        int draws,
        Long id,
        LocalDateTime updatedAt) {}
