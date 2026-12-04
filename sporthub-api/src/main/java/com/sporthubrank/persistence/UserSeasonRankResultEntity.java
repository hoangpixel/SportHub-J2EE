package com.sporthubrank.persistence;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import org.hibernate.annotations.Immutable;

@Entity
@Table(
        name = "user_season_rank_results",
        uniqueConstraints = {
            @UniqueConstraint(
                    name = "uk_season_result_user",
                    columnNames = {"season_id", "user_id"}),
            @UniqueConstraint(
                    name = "uk_season_result_position",
                    columnNames = {"season_id", "final_position"})
        })
@Immutable
@Getter
public class UserSeasonRankResultEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "season_id", nullable = false, updatable = false)
    private long seasonId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private long userId;

    @Column(name = "final_rating", nullable = false, updatable = false)
    private int finalRating;

    @Column(name = "final_tier", nullable = false, updatable = false, length = 30)
    private String finalTier;

    @Column(name = "final_position", nullable = false, updatable = false)
    private int finalPosition;

    @Column(name = "ranked_matches", nullable = false, updatable = false)
    private int rankedMatches;

    @Column(name = "wins", nullable = false, updatable = false)
    private int wins;

    @Column(name = "losses", nullable = false, updatable = false)
    private int losses;

    @Column(name = "draws", nullable = false, updatable = false)
    private int draws;

    @Column(name = "next_season_initial_rating", nullable = false, updatable = false)
    private int nextSeasonInitialRating;

    @Convert(converter = UtcInstantConverter.class)
    @Column(
            name = "archived_at",
            nullable = false,
            updatable = false,
            columnDefinition = "datetime(6)")
    private Instant archivedAt;

    protected UserSeasonRankResultEntity() {}

    public record Data(
            long seasonId,
            long userId,
            int finalRating,
            String finalTier,
            int finalPosition,
            int rankedMatches,
            int wins,
            int losses,
            int draws,
            int nextSeasonInitialRating,
            Instant archivedAt) {}

    public static UserSeasonRankResultEntity from(Data data) {
        java.util.Objects.requireNonNull(data);
        var entity = new UserSeasonRankResultEntity();
        entity.seasonId = data.seasonId();
        entity.userId = data.userId();
        entity.finalRating = data.finalRating();
        entity.finalTier = data.finalTier();
        entity.finalPosition = data.finalPosition();
        entity.rankedMatches = data.rankedMatches();
        entity.wins = data.wins();
        entity.losses = data.losses();
        entity.draws = data.draws();
        entity.nextSeasonInitialRating = data.nextSeasonInitialRating();
        entity.archivedAt = data.archivedAt();
        return entity;
    }
}
