package com.sporthub.dto.response;

public record VenueRatingResponse(
        Long venueId, long reviewCount, Double averageRating, long publicReviewCount) {}
