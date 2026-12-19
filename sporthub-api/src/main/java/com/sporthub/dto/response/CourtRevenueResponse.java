package com.sporthub.dto.response;

import java.math.BigDecimal;

public record CourtRevenueResponse(
        Long courtId,
        String courtName,
        Long venueId,
        String venueName,
        Long paidBookingCount,
        BigDecimal grossRevenue,
        BigDecimal refundedAmount,
        BigDecimal revenue) {}
