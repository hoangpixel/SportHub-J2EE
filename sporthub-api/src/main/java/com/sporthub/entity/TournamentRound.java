package com.sporthub.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(
        name = "tournament_rounds",
        uniqueConstraints =
                @UniqueConstraint(
                        name = "uk_tournament_rounds_tournament_round",
                        columnNames = {"tournament_id", "round_number"}))
@Getter
@Setter
@NoArgsConstructor
public class TournamentRound {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tournament_id", nullable = false)
    private Tournament tournament;

    @Column(name = "round_number", nullable = false)
    private Integer roundNumber;

    @Column(length = 100)
    private String name;

    @Column(name = "group_name", length = 30)
    private String groupName;

    @Column(name = "match_duration_minutes")
    private Integer matchDurationMinutes;

    @Column(length = 30)
    private String status = "PENDING";

    @Column(name = "start_date")
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;
}
