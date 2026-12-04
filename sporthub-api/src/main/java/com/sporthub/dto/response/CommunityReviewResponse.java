package com.sporthub.dto.response;

public record CommunityReviewResponse(
        Long id,
        String author,
        Integer rating,
        String comment,
        String courtName,
        String venueName,
        String avatarUrl) {}
