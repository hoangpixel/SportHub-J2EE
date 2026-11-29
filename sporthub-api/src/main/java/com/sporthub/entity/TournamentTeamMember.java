package com.sporthub.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.time.Instant;

@Entity
@Table(name = "tournament_team_members", uniqueConstraints = @UniqueConstraint(
        name = "uk_tournament_roster_user", columnNames = {"tournament_team_id", "user_id"}))
@Getter
@Setter
@NoArgsConstructor
public class TournamentTeamMember {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tournament_team_id", nullable = false, updatable = false)
    private TournamentTeam registration;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    @Column(name = "username_snapshot", nullable = false, length = 50, updatable = false)
    private String usernameSnapshot;

    @Column(name = "rating_points_snapshot", nullable = false, updatable = false)
    private Integer ratingPointsSnapshot;

    @Column(name = "rank_code_snapshot", nullable = false, length = 50, updatable = false)
    private String rankCodeSnapshot;

    @Column(name = "rank_version_snapshot", nullable = false, length = 100, updatable = false)
    private String rankVersionSnapshot;

    @Column(name = "rank_calculated_at", nullable = false, updatable = false)
    private Instant rankCalculatedAt;
}
