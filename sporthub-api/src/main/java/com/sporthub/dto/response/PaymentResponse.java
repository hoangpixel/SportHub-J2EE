package com.sporthub.dto.response;

import com.sporthub.enums.PaymentMethod;
import com.sporthub.enums.PaymentStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record PaymentResponse(Long id, Long bookingId, PaymentMethod paymentMethod,
                              String transactionCode, BigDecimal amount, PaymentStatus status,
                              LocalDateTime paidAt, boolean mock, BigDecimal refundedAmount,
                              BigDecimal netAmount, LocalDateTime refundedAt, String refundTransactionCode,
                              Long orderCode, String reconciliationReason, BigDecimal receivedAmount,
                              BigDecimal refundRequestedAmount, Long bookingGroupId) {
}
