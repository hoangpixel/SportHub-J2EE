package com.sporthub.dto.response;

import java.math.BigDecimal;

public record CourtCatalogResponse(
        Long id,
        Long venueId,
        String venueName,
        String address,
        String city,
        String district,
        String ward,
        Long sportId,
        String sportName,
        String name,
        String description,
        String imageUrl,
        String courtType,
        Integer capacity,
        String status,
        BigDecimal minPrice) {}
