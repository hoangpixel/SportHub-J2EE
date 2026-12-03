package com.sporthub.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import java.time.LocalDateTime;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalTime;

@Entity
@Table(name = "court_schedules", uniqueConstraints = {
    @UniqueConstraint(name = "uk_court_schedules_court_day",
        columnNames = {"court_id", "day_of_week"})
})
@Getter
@Setter
@NoArgsConstructor
public class CourtSchedule {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "court_id", nullable = false)
    private Court court;

    @Min(1)
    @Max(7)
    @Column(name = "day_of_week", nullable = false)
    private Integer dayOfWeek;

    @Column(name = "open_time", nullable = false)
    @org.hibernate.annotations.Type(CivilTimeType.class)
    private LocalTime openTime;

    @Column(name = "close_time", nullable = false)
    @org.hibernate.annotations.Type(CivilTimeType.class)
    private LocalTime closeTime;

    @Column(name = "is_active")
    private Boolean isActive = true;

    @Column(name="available") private Boolean available=true;

    @PostLoad
    private void restoreLegacyAvailability() {
        if (isActive == null) isActive = available;
    }

    @PrePersist
    @PreUpdate
    private void synchronizeAvailability() {
        available = !Boolean.FALSE.equals(isActive);
    }

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

}
