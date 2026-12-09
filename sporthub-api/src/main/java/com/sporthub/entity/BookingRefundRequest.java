package com.sporthub.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class BookingRefundRequest {
    public enum Status { PENDING, PROCESSING, NEEDS_DETAILS, RECONCILING, REFUNDED }

    private Long bookingId;
    private Long paymentId;
    private BigDecimal amount;
    private int percentage;
    private String policyVersion;
    private boolean usedFreeWindow;
    private Status status;
    private String bankName;
    private String accountNumber;
    private String accountHolder;
    private String customerNote;
    private String correctionNote;
    private LocalDateTime requestedAt;
    private LocalDateTime dueAt;
    private LocalDateTime correctionRequestedAt;
    private Long handledBy;
    private LocalDateTime transferStartedAt;
    private LocalDateTime confirmedAt;
    private Long confirmedBy;
    private String billType;
    private boolean legacyTransfer;
}
