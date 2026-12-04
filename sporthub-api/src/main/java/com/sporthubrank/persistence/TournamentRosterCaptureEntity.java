package com.sporthubrank.persistence;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import org.hibernate.annotations.DynamicUpdate;

@Entity
@Table(name = "tournament_roster_submissions")
@Getter
@DynamicUpdate
public class TournamentRosterCaptureEntity {
    @Id
    @Column(name = "tournament_team_id")
    private long entryId;

    @Column(name = "tournament_id", nullable = false, updatable = false)
    private long tournamentId;

    @Column(name = "team_id", nullable = false, updatable = false)
    private long teamId;

    @Column(name = "sport_id", nullable = false, updatable = false)
    private long sportId;

    @Column(name = "submitted_by_user_id", nullable = false, updatable = false)
    private long submittedBy;

    @Convert(converter = UtcInstantConverter.class)
    @Column(
            name = "submitted_at",
            nullable = false,
            updatable = false,
            columnDefinition = "datetime(6)")
    private Instant submittedAt;

    @Column(name = "expected_member_count", nullable = false, updatable = false)
    private int expectedCount;

    @Column(name = "capture_state", nullable = false, length = 20)
    private String captureState;

    @Convert(converter = UtcInstantConverter.class)
    @Column(name = "frozen_at", columnDefinition = "datetime(6)")
    private Instant frozenAt;

    protected TournamentRosterCaptureEntity() {}

    static TournamentRosterCaptureEntity capturing(
            long entry,
            long tournament,
            long team,
            long sport,
            long actor,
            int count,
            Instant now) {
        var r = new TournamentRosterCaptureEntity();
        r.entryId = entry;
        r.tournamentId = tournament;
        r.teamId = team;
        r.sportId = sport;
        r.submittedBy = actor;
        r.expectedCount = count;
        r.submittedAt = now;
        r.captureState = "CAPTURING";
        return r;
    }

    void freeze() {
        if (!"CAPTURING".equals(captureState) || frozenAt != null)
            throw new com.sporthub.exception.ConflictException("INVALID_CAPTURE_TRANSITION");
        captureState = "FROZEN";
        frozenAt = submittedAt;
    }
}
