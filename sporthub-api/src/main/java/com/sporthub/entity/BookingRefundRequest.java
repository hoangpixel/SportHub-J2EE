package com.sporthub.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "booking_refund_requests")
@Getter
@Setter
public class BookingRefundRequest {
    public enum Status { PENDING, PROCESSING, NEEDS_DETAILS, REFUNDED }

    @Id
    private Long bookingId;

    @Column(nullable = false, unique = true)
    private Long paymentId;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    private int percentage;

    @Column(nullable = false, length = 30)
    private String policyVersion;

    private boolean usedFreeWindow;

    @Enumerated(EnumType.STRING)
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.VARCHAR)
    @Column(nullable = false, length = 24)
    private Status status;

    @Column(nullable = false, length = 100)
    private String bankName;

    @Column(nullable = false, length = 34)
    private String accountNumber;

    @Column(nullable = false, length = 120)
    private String accountHolder;

    @Column(length = 500)
    private String customerNote;

    @Column(length = 500)
    private String correctionNote;

    private LocalDateTime requestedAt;
    private LocalDateTime dueAt;
    private LocalDateTime correctionRequestedAt;
    private Long handledBy;
    private LocalDateTime confirmedAt;

    @Column(length = 40)
    private String billType;

    @Lob
    @Column(columnDefinition = "MEDIUMBLOB")
    private byte[] bill;
}
