package com.sporthub.dto.response;

public record TopCourtResponse(
        Long courtId,
        String courtName,
        Long venueId,
        String venueName,
        Long completedBookingCount) {}
