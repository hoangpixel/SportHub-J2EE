package com.sporthub.dto.response;

import java.time.LocalDateTime;

public record ReviewResponse(Long id, Long bookingId, Long courtId, Long userId,
                             String username, Integer rating, String comment, LocalDateTime createdAt, LocalDateTime updatedAt) {
    public ReviewResponse(Long id, Long bookingId, Long courtId, Long userId, String username, Integer rating, String comment, LocalDateTime createdAt) {
        this(id, bookingId, courtId, userId, username, rating, comment, createdAt, null);
    }
}
