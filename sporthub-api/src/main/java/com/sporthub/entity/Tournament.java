package com.sporthub.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(
        name = "tournaments",
        indexes = {
            @Index(name = "idx_tournaments_sport", columnList = "sport_id"),
            @Index(name = "idx_tournaments_venue", columnList = "venue_id"),
            @Index(name = "idx_tournaments_status", columnList = "status")
        })
@Getter
@Setter
@NoArgsConstructor
public class Tournament {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sport_id", nullable = false)
    private Sport sport;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "venue_id")
    private Venue venue;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "created_by", nullable = false)
    private User createdBy;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Column(name = "registration_start")
    private LocalDate registrationStart;

    @Column(name = "registration_end")
    private LocalDate registrationEnd;

    @Column(name = "max_teams")
    private Integer maxTeams;

    @Column(name = "entry_fee", precision = 12, scale = 2)
    private BigDecimal entryFee = BigDecimal.ZERO;

    @Column(name = "bracket_type", nullable = false, length = 30)
    private String bracketType = "SINGLE_ELIMINATION";

    @Column(name = "auto_generate_bracket", nullable = false)
    private Boolean autoGenerateBracket = true;

    @Column(name = "min_players_per_team")
    private Integer minPlayersPerTeam;

    @Column(name = "max_players_per_team")
    private Integer maxPlayersPerTeam;

    @Column(name = "match_duration_minutes")
    private Integer matchDurationMinutes;

    @Column(name = "break_duration_minutes", nullable = false)
    private Integer breakDurationMinutes = 5;

    @Column(name = "is_ranked", nullable = false)
    private Boolean ranked = true;

    @Column(name = "min_rating_points")
    private Integer minRatingPoints;

    @Column(name = "max_rating_points")
    private Integer maxRatingPoints;

    @Column(name = "rank_eligibility_rule", nullable = false, length = 30)
    private String rankEligibilityRule = "ALL_MEMBERS";

    @Column(length = 30)
    private String status = "UPCOMING";

    @Column(name = "format_options", columnDefinition = "TEXT")
    private String formatOptions;

    @Column(name = "cancellation_reason", length = 500)
    private String cancellationReason;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
