package com.sporthubrank.persistence;

import com.sporthub.domain.tournament.TournamentRegistrationEligibility.Snapshot;
import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import org.hibernate.annotations.Immutable;

@Entity
@Table(name = "tournament_team_members")
@Getter
@Immutable
public class TournamentRosterMemberEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tournament_team_id", nullable = false, updatable = false)
    private long entryId;

    @Column(name = "tournament_id", nullable = false, updatable = false)
    private long tournamentId;

    @Column(name = "team_id", nullable = false, updatable = false)
    private long teamId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private long userId;

    @Column(name = "team_member_id", nullable = false, updatable = false)
    private long membershipId;

    @Column(name = "membership_generation", nullable = false, updatable = false)
    private long membershipGeneration;

    @Column(name = "rating_points_snapshot", nullable = false, updatable = false)
    private int rating;

    @Column(name = "rank_tier_snapshot", nullable = false, updatable = false, length = 30)
    private String tier;

    @Convert(converter = UtcInstantConverter.class)
    @Column(
            name = "registered_at",
            nullable = false,
            updatable = false,
            columnDefinition = "datetime(6)")
    private Instant registeredAt;

    protected TournamentRosterMemberEntity() {}

    static TournamentRosterMemberEntity capture(TournamentRosterCaptureEntity h, Snapshot s) {
        var r = new TournamentRosterMemberEntity();
        r.entryId = h.getEntryId();
        r.tournamentId = h.getTournamentId();
        r.teamId = h.getTeamId();
        r.userId = s.userId();
        r.membershipId = s.membershipId();
        r.membershipGeneration = s.membershipGeneration();
        r.rating = s.rating();
        r.tier = s.tier();
        r.registeredAt = h.getSubmittedAt();
        return r;
    }
}
