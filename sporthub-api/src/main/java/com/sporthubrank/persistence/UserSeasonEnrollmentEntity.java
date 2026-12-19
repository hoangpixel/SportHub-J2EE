package com.sporthubrank.persistence;

import com.sporthub.domain.ranking.RankCreationPolicy.Enrollment;
import com.sporthub.domain.ranking.RankCreationPolicy.EnrollmentSource;
import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "user_season_enrollments")
@Immutable
@Getter
public class UserSeasonEnrollmentEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "season_id", nullable = false, updatable = false)
    private long seasonId;

    @Column(name = "sport_id", nullable = false, updatable = false)
    private long sportId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private long userId;

    @Column(name = "user_sport_rank_id", nullable = false, updatable = false)
    private long userSportRankId;

    @Column(name = "activation_version", nullable = false, updatable = false)
    private int activationVersion;

    @Column(name = "initial_rating", nullable = false, updatable = false)
    private int initialRating;

    @Column(name = "initial_rank_tier", nullable = false, updatable = false, length = 30)
    private String initialRankTier;

    @Column(name = "baseline_ranked_matches", nullable = false, updatable = false)
    private int baselineRankedMatches;

    @Column(name = "baseline_wins", nullable = false, updatable = false)
    private int baselineWins;

    @Column(name = "baseline_losses", nullable = false, updatable = false)
    private int baselineLosses;

    @Column(name = "baseline_draws", nullable = false, updatable = false)
    private int baselineDraws;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "enrollment_source", nullable = false, updatable = false, length = 30)
    private EnrollmentSource enrollmentSource;

    @Convert(converter = UtcInstantConverter.class)
    @Column(
            name = "enrolled_at",
            nullable = false,
            updatable = false,
            columnDefinition = "datetime(6)")
    private Instant enrolledAt;

    @Convert(converter = UtcInstantConverter.class)
    @Column(
            name = "created_at",
            nullable = false,
            updatable = false,
            columnDefinition = "datetime(6)")
    private Instant createdAt;

    protected UserSeasonEnrollmentEntity() {}

    public static UserSeasonEnrollmentEntity from(Enrollment e) {
        var entity = new UserSeasonEnrollmentEntity();
        entity.seasonId = e.seasonId();
        entity.sportId = e.sportId();
        entity.userId = e.userId();
        entity.userSportRankId = e.userSportRankId();
        entity.activationVersion = e.activationVersion();
        entity.initialRating = e.initialRating();
        entity.initialRankTier = e.initialRankTier();
        entity.baselineRankedMatches = e.baselineRankedMatches();
        entity.baselineWins = e.baselineWins();
        entity.baselineLosses = e.baselineLosses();
        entity.baselineDraws = e.baselineDraws();
        entity.enrollmentSource = e.enrollmentSource();
        entity.enrolledAt = e.enrolledAt();
        entity.createdAt = e.createdAt();
        return entity;
    }

    public Enrollment snapshot() {
        return new Enrollment(
                seasonId,
                sportId,
                userId,
                userSportRankId,
                activationVersion,
                initialRating,
                initialRankTier,
                baselineRankedMatches,
                baselineWins,
                baselineLosses,
                baselineDraws,
                enrollmentSource,
                enrolledAt,
                createdAt);
    }
}
