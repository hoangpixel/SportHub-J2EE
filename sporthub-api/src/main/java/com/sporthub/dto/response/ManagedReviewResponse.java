package com.sporthub.dto.response;

import java.time.LocalDateTime;

public record ManagedReviewResponse(
        Long id,
        Long bookingId,
        Long courtId,
        Long userId,
        String username,
        Integer rating,
        String comment,
        String status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        Long venueId,
        String venueName,
        String courtName,
        String bookingCode) {}
