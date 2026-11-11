package com.sporthub.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import java.time.LocalDateTime;

@Entity
@Table(name = "user_sport_ranks", uniqueConstraints = @UniqueConstraint(name = "uk_rank_user_sport", columnNames = {"user_id", "sport_id"}),
    indexes = {@Index(name = "idx_rank_leaderboard", columnList = "sport_id,rating_points"),
        @Index(name = "idx_rank_current_season", columnList = "rank_season_id")})
@Getter @Setter
public class UserSportRank {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "user_id", nullable = false)
    private User user;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "sport_id", nullable = false)
    private Sport sport;
    // NULL retains legacy or a new zero rank awaiting the next season; never auto-backfilled.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "rank_season_id", foreignKey = @ForeignKey(name = "fk_rank_current_season"))
    private RankSeason rankSeason;
    @Column(name = "rating_points", nullable = false) private int ratingPoints;
    @Column(name = "rank_tier", nullable = false, length = 30) private String rankTier = "IRON";
    @Column(name = "ranked_matches", nullable = false) private int rankedMatches;
    @Column(nullable = false) private int wins;
    @Column(nullable = false) private int losses;
    @Column(nullable = false) private int draws;
    @CreationTimestamp @Column(name = "created_at", updatable = false) private LocalDateTime createdAt;
    @UpdateTimestamp @Column(name = "updated_at") private LocalDateTime updatedAt;
}
