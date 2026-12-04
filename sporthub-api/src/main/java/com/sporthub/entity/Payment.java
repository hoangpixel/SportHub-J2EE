package com.sporthub.entity;

import com.sporthub.enums.PaymentMethod;
import com.sporthub.enums.PaymentStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "payments")
@Getter
@Setter
@NoArgsConstructor
public class Payment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "booking_id", unique = true)
    private Booking booking;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "booking_group_id", unique = true)
    private BookingGroup bookingGroup;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", nullable = false, length = 50)
    private PaymentMethod paymentMethod;

    @Column(name = "transaction_code", unique = true, length = 100)
    private String transactionCode;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal refundedAmount = new BigDecimal("0.00");

    private LocalDateTime refundedAt;

    @Column(unique = true, length = 100)
    private String refundTransactionCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private PaymentStatus status;

    private LocalDateTime paidAt;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @Column(unique = true)
    private Long orderCode;

    @Column(length = 100)
    private String paymentLinkId;

    @Column(length = 1000)
    private String checkoutUrl;

    @Column(columnDefinition = "TEXT")
    private String qrCode;

    private LocalDateTime providerExpiresAt;

    @Column(length = 40)
    private String reconciliationReason;

    @Column(precision = 12, scale = 2)
    private BigDecimal receivedAmount = BigDecimal.ZERO;

    private Long revenueOwnerId;
    private Long revenueVenueId;

    @Column(precision = 12, scale = 2)
    private BigDecimal refundRequestedAmount = BigDecimal.ZERO;
}
