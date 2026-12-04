package com.sporthub.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Entity
@Table(
        name = "tournament_teams",
        uniqueConstraints =
                @UniqueConstraint(
                        name = "uk_tournament_teams_tournament_team",
                        columnNames = {"tournament_id", "team_id"}))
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

    @Column(name = "draw_lot")
    private Integer drawLot;

    @CreationTimestamp
    @Column(name = "registered_at", updatable = false)
    private LocalDateTime registeredAt;
}
