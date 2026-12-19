package com.sporthub.dto.response;

import java.math.BigDecimal;

public record BookingReceiptResponse(
        Long id, String bookingCode, String status, BigDecimal totalAmount) {}
