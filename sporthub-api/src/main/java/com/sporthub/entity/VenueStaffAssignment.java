package com.sporthub.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;
import jakarta.persistence.Index;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(
        name = "venue_staff_assignments",
        indexes = {@Index(name = "idx_venue_staff_user_active", columnList = "user_id, is_active")})
@Getter
@Setter
@NoArgsConstructor
public class VenueStaffAssignment {
    @EmbeddedId private VenueStaffAssignmentId id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @MapsId("venueId")
    @JoinColumn(name = "venue_id", nullable = false)
    private Venue venue;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @MapsId("userId")
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "assigned_at", nullable = false)
    private LocalDateTime assignedAt;

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    @Column(name = "staff_contract_id")
    private Long staffContractId;
}
