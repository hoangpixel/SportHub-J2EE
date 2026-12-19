package com.sporthubrank.workflow;

import jakarta.persistence.*;
import java.time.Instant;
import com.sporthubrank.persistence.UtcInstantConverter;
import lombok.Getter;

@Entity
@Table(name = "tournament_approved_players")
@Getter
@IdClass(WorkflowFrozenPlayerEntity.Key.class)
public class WorkflowFrozenPlayerEntity {
    @Id
    @Column(name = "request_id", nullable = false)
    private Long requestId;

    @Column(name = "tournament_id", nullable = false)
    private Long tournamentId;

    @Column(name = "team_id", nullable = false)
    private Long teamId;

    @Column(name = "sport_id", nullable = false)
    private Long sportId;

    @Column(name = "season_id", nullable = false)
    private Long seasonId;

    @Id
    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "membership_id", nullable = false)
    private Long membershipId;

    @Column(name = "membership_generation", nullable = false)
    private Long membershipGeneration;

    @Column(name = "is_ranked", nullable = false)
    private Boolean isRanked;

    @Column(name = "rank_id", nullable = true)
    private Long rankId;

    @Column(name = "enrollment_id", nullable = true)
    private Long enrollmentId;

    @Column(name = "rating_points", nullable = true)
    private Integer ratingPoints;

    @Column(name = "rank_tier", nullable = true, length = 30)
    private String rankTier;

    protected WorkflowFrozenPlayerEntity() {}

    @lombok.NoArgsConstructor
    @lombok.EqualsAndHashCode
    public static class Key implements java.io.Serializable {
        private Long requestId;
        private Long userId;
    }
}
