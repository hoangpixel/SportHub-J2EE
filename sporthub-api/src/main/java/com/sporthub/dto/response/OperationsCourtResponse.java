package com.sporthub.dto.response;

public record OperationsCourtResponse(
        Long id,
        String name,
        Long venueId,
        String venueName,
        Long sportId,
        String configuredStatus,
        String status) {}
