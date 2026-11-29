package com.sporthub.dto.response;

import java.math.BigDecimal;
import java.util.List;

public record DashboardResponse(long bookingCount, long completedBookingCount, BigDecimal revenue,
                                long reviewCount, Double averageRating,
                                List<MonthlyRevenueResponse> monthlyRevenue,
                                BigDecimal grossRevenue, BigDecimal refundedAmount) {
}
