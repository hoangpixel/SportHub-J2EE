package com.sporthub.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(
        name = "courts",
        indexes = {
            @Index(name = "idx_courts_venue", columnList = "venue_id"),
            @Index(name = "idx_courts_sport", columnList = "sport_id")
        })
@Getter
@Setter
@NoArgsConstructor
public class Court {
    @Column(nullable = false)
    private boolean recurringEnabled;

    @Column(nullable = false)
    private int recurringDiscountOne;

    @Column(nullable = false)
    private int recurringDiscountTwo;

    @Column(nullable = false)
    private int recurringDiscountThree;

    @Column(nullable = false)
    private int recurringMinSessions = 4;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "venue_id", nullable = false)
    private Venue venue;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sport_id", nullable = false)
    private Sport sport;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "image_url", length = 500)
    private String imageUrl;

    @Column(name = "court_type", length = 100)
    private String courtType;

    private Integer capacity;

    @Column(name = "open_play_enabled", nullable = false)
    private boolean openPlayEnabled = true;

    @Column(name = "open_play_max_capacity", nullable = false)
    private int openPlayMaxCapacity = 100;

    @Column(name = "open_play_close_before_minutes", nullable = false)
    private int openPlayCloseBeforeMinutes = 0;

    @Column(name = "price_per_hour", nullable = false, precision = 12, scale = 2)
    private BigDecimal pricePerHour = BigDecimal.ZERO;

    @Column(name = "peak_price_per_hour", precision = 12, scale = 2)
    private BigDecimal peakPricePerHour;

    @Column(name = "peak_start_time")
    @org.hibernate.annotations.Type(CivilTimeType.class)
    private java.time.LocalTime peakStartTime = java.time.LocalTime.of(17, 0);

    @Column(name = "peak_end_time")
    @org.hibernate.annotations.Type(CivilTimeType.class)
    private java.time.LocalTime peakEndTime = java.time.LocalTime.of(21, 0);

    @Column(length = 30)
    private String status = "AVAILABLE";

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @OneToMany(mappedBy = "court")
    private List<CourtSchedule> schedules = new ArrayList<>();

    @OneToMany(mappedBy = "court")
    private List<CourtPrice> prices = new ArrayList<>();
}
