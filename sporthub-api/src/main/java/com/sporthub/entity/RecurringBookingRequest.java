package com.sporthub.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "recurring_booking_requests")
@Getter
@Setter
public class RecurringBookingRequest {
    public enum Status {
        REQUESTED,
        OFFERED,
        ACCEPTED,
        REJECTED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Court court;

    @OneToOne(fetch = FetchType.LAZY)
    private BookingGroup bookingGroup;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.REQUESTED;

    @Column(nullable = false)
    private int offerVersion;

    @Column(nullable = false, length = 60)
    private String contact;

    @Column(length = 1000)
    private String customerNote;

    @Column(length = 1000)
    private String offerNote;

    @Column(length = 1000)
    private String rejectionReason;

    @Column(nullable = false, columnDefinition = "LONGTEXT")
    private String requestedSelection;

    @Column(nullable = false, columnDefinition = "LONGTEXT")
    private String requestedQuote;

    @Column(columnDefinition = "LONGTEXT")
    private String offeredSelection;

    @Column(columnDefinition = "LONGTEXT")
    private String offeredQuote;

    @Column(nullable = false)
    private LocalDateTime expiresAt;

    @Column(nullable = false)
    private LocalDateTime createdAt;
}
