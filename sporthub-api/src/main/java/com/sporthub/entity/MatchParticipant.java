package com.sporthub.entity;

import com.sporthub.enums.MatchResult;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(
        name = "match_participants",
        uniqueConstraints = {
            @UniqueConstraint(
                    name = "uk_match_participant_match_user",
                    columnNames = {"match_id", "user_id"})
        },
        indexes = {
            @Index(name = "idx_match_participant_user", columnList = "user_id"),
            @Index(name = "idx_match_participant_team", columnList = "tournament_team_id")
        })
@Getter
@Setter
@NoArgsConstructor
public class MatchParticipant {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "match_id", nullable = false)
    private Long matchId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "match_id",
            nullable = false,
            insertable = false,
            updatable = false,
            foreignKey = @ForeignKey(name = "fk_match_participants_match"))
    private Match match;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "tournament_team_id", nullable = false)
    private Long tournamentTeamId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "tournament_team_id",
            nullable = false,
            insertable = false,
            updatable = false,
            foreignKey = @ForeignKey(name = "fk_match_participants_tournament_team"))
    private TournamentTeam tournamentTeam;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MatchResult result;

    @Column(name = "rating_before")
    private Integer ratingBefore;

    @Column(name = "rating_change", nullable = false)
    private Integer ratingChange = 0;

    @Column(name = "rating_after")
    private Integer ratingAfter;

    @Column(name = "rank_tier_before", length = 30)
    private String rankTierBefore;

    @Column(name = "rank_tier_after", length = 30)
    private String rankTierAfter;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    public void prePersist() {
        if (ratingChange == null) ratingChange = 0;
        if (createdAt == null) createdAt = LocalDateTime.now();
    }
}
