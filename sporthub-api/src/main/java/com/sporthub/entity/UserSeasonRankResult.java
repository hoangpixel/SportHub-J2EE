package com.sporthub.entity;

import jakarta.persistence.*;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Check;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.Immutable;

/** Append-only ORM snapshot; the lifecycle writer only inserts, never merges an archive. */
@Entity @Immutable
@Table(name = "user_season_rank_results", uniqueConstraints =
    @UniqueConstraint(name = "uk_season_result_user", columnNames = {"season_id", "user_id"}), indexes = {
    @Index(name = "idx_season_result_position", columnList = "season_id,final_position,user_id"),
    @Index(name = "idx_season_result_user", columnList = "user_id,season_id")
})
@Check(name = "ck_season_result_values", constraints = "final_rating >= 0 AND final_position > 0 AND ranked_matches >= 0 AND wins >= 0 AND losses >= 0 AND draws >= 0 AND ranked_matches = wins + losses + draws AND next_season_initial_rating = floor(final_rating * 0.50)")
@Getter @NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserSeasonRankResult {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "season_id", nullable = false, updatable = false, foreignKey = @ForeignKey(name = "fk_season_result_season"))
    private RankSeason season;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false, foreignKey = @ForeignKey(name = "fk_season_result_user"))
    private User user;
    @Column(name = "final_rating", nullable = false, updatable = false)
    private int finalRating;
    @Column(name = "final_tier", nullable = false, updatable = false, length = 30)
    private String finalTier;
    @Column(name = "final_position", nullable = false, updatable = false)
    private int finalPosition;
    @Column(name = "ranked_matches", nullable = false, updatable = false) @ColumnDefault("0")
    private int rankedMatches;
    @Column(nullable = false, updatable = false) @ColumnDefault("0") private int wins;
    @Column(nullable = false, updatable = false) @ColumnDefault("0") private int losses;
    @Column(nullable = false, updatable = false) @ColumnDefault("0") private int draws;
    @Column(name = "next_season_initial_rating", nullable = false, updatable = false)
    private int nextSeasonInitialRating;
    @Column(name = "archived_at", nullable = false, updatable = false, columnDefinition = "datetime(6)")
    private LocalDateTime archivedAt;

    public UserSeasonRankResult(RankSeason season, User user, int rating, String tier, int position,
            int matches, int wins, int losses, int draws, int nextRating) {
        this.season = season; this.user = user; finalRating = rating; finalTier = tier; finalPosition = position;
        rankedMatches = matches; this.wins = wins; this.losses = losses; this.draws = draws;
        nextSeasonInitialRating = nextRating;
    }
    public UserSeasonRankResult(RankSeason season, User user, int rating, String tier, int position,
            int matches, int wins, int losses, int draws, int nextRating, LocalDateTime archivedAt) {
        this(season,user,rating,tier,position,matches,wins,losses,draws,nextRating);
        this.archivedAt = java.util.Objects.requireNonNull(archivedAt);
    }
    @PrePersist void archiveAudit() { if (archivedAt == null) archivedAt = LocalDateTime.now(Clock.systemUTC()); }
}
