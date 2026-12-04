package com.sporthub.dto.response;

import java.time.LocalDateTime;

public record ReviewResponse(
        Long id,
        Long bookingId,
        Long courtId,
        Long userId,
        String username,
        Integer rating,
        String comment,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        String author) {
    public ReviewResponse(
            Long id,
            Long bookingId,
            Long courtId,
            Long userId,
            String username,
            Integer rating,
            String comment,
            LocalDateTime createdAt,
            LocalDateTime updatedAt) {
        this(
                id, bookingId, courtId, userId, username, rating, comment, createdAt, updatedAt,
                username);
    }

    public ReviewResponse(
            Long id,
            Long bookingId,
            Long courtId,
            Long userId,
            String username,
            Integer rating,
            String comment,
            LocalDateTime createdAt) {
        this(id, bookingId, courtId, userId, username, rating, comment, createdAt, null);
    }
}
