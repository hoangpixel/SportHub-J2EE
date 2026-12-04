package com.sporthub.dto.response;

import java.math.BigDecimal;
import java.time.LocalTime;

public record BookingDetailResponse(
        Long courtId,
        String courtName,
        Long timeSlotId,
        LocalTime startTime,
        LocalTime endTime,
        BigDecimal unitPrice) {}
