package com.sporthub.dto.response;

import java.math.BigDecimal;

public record MonthlyRevenueResponse(
        Integer year,
        Integer month,
        BigDecimal revenue,
        Long paymentCount,
        BigDecimal grossRevenue,
        BigDecimal refundedAmount) {}
