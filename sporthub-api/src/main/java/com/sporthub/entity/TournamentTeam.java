package com.sporthub.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "tournament_teams",
    uniqueConstraints = @UniqueConstraint(
        name = "uk_tournament_teams_tournament_team",
        columnNames = {"tournament_id", "team_id"}
    )
)
@Getter
@Setter
@NoArgsConstructor
public class TournamentTeam {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tournament_id", nullable = false)
    private Tournament tournament;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "team_id", nullable = false)
    private Team team;

    @Column(name = "registration_status", length = 30)
    private String registrationStatus = "PENDING";

    @Column(name = "seed_number")
    private Integer seedNumber;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "submitted_by", updatable = false)
    private User submittedBy;

    @Column(name = "team_name_snapshot", length = 150, updatable = false)
    private String teamNameSnapshot;

    @Column(name = "registration_policy_version", length = 100, updatable = false)
    private String registrationPolicyVersion;

    @Column(name = "roster_locked_at", updatable = false)
    private Instant rosterLockedAt;

    @Column(name = "reviewed_by")
    private Long reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "decision_reason", length = 500)
    private String decisionReason;

    @OneToMany(mappedBy = "registration", cascade = CascadeType.PERSIST)
    private List<TournamentTeamMember> roster = new ArrayList<>();

    @CreationTimestamp
    @Column(name = "registered_at", updatable = false)
    private LocalDateTime registeredAt;
}
