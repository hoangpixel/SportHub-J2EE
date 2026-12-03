package com.sporthub.dto.response;

import java.math.BigDecimal;

public record VoucherQuoteResponse(String code, BigDecimal subtotal, BigDecimal discountAmount,
                                   BigDecimal totalAmount) {
}
