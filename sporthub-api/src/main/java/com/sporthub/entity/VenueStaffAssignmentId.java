package com.sporthub.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;

@Embeddable
@Getter
@Setter
@NoArgsConstructor
@EqualsAndHashCode
public class VenueStaffAssignmentId implements Serializable {
    @Column(name = "venue_id")
    private Long venueId;

    @Column(name = "user_id")
    private Long userId;

    public VenueStaffAssignmentId(Long venueId, Long userId) {
        this.venueId = venueId;
        this.userId = userId;
    }
}
