package com.sporthub.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Entity
@Table(name = "matches",
    uniqueConstraints = @UniqueConstraint(
        name = "uk_matches_round_match_number",
        columnNames = {"round_id", "match_number"}
    ),
    indexes = {
        @Index(name = "idx_matches_court_schedule", columnList = "court_id, scheduled_start_at, scheduled_end_at"),
        @Index(name = "idx_matches_tournament", columnList = "tournament_id"),
        @Index(name = "idx_matches_round", columnList = "round_id"),
        @Index(name = "idx_matches_next_match", columnList = "next_match_id"),
        @Index(name = "idx_matches_rank_season", columnList = "rank_season_id"),
        @Index(name = "idx_matches_start_sport", columnList = "start_sport_id")
    }
)
@Getter
@Setter
@NoArgsConstructor
public class Match {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tournament_id", nullable = false)
    private Tournament tournament;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "round_id", nullable = false)
    private TournamentRound round;

    // Written once by START. NULL on existing legacy/unranked matches is never backfilled.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "rank_season_id", foreignKey = @ForeignKey(name = "fk_match_rank_season"))
    private RankSeason rankSeason;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "start_sport_id", foreignKey = @ForeignKey(name = "fk_match_start_sport"))
    private Sport startSport;

    @Column(name = "ranked_at_start")
    private Boolean rankedAtStart;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "court_id")
    private Court court;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tournament_team1_id")
    private TournamentTeam team1TournamentTeam;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tournament_team2_id")
    private TournamentTeam team2TournamentTeam;

    @Column(name = "match_number", nullable = false)
    private Integer matchNumber;

    @Column(name = "scheduled_start_at")
    private LocalDateTime scheduledStartAt;

    @Column(name = "scheduled_end_at")
    private LocalDateTime scheduledEndAt;

    @Column(name = "actual_start_at")
    private LocalDateTime actualStartAt;

    @Column(name = "actual_end_at")
    private LocalDateTime actualEndAt;

    @Column(name = "team1_score")
    private Integer team1Score = 0;

    @Column(name = "team2_score")
    private Integer team2Score = 0;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "winner_tournament_team_id")
    private TournamentTeam winnerTournamentTeam;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "next_match_id")
    private Match nextMatch;

    @Column(name = "next_match_slot", length = 20)
    private String nextMatchSlot;

    @Column(length = 30)
    private String status = "SCHEDULED";

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "result_recorded_by")
    private User resultEnteredBy;

    @Column(name = "result_recorded_at")
    private LocalDateTime resultEnteredAt;

    @Column(name = "rating_processed_at")
    private LocalDateTime ratingProcessedAt;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
