package com.sporthub.dto.response;

public record StaffVenueResponse(
        Long id,
        String name,
        String address,
        String city,
        String district,
        String ward,
        String status) {}
