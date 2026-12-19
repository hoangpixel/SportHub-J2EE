package com.sporthubrank.persistence;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import org.hibernate.annotations.Immutable;

@Entity
@Table(name = "tournament_registration_audits")
@Getter
@Immutable
public class TournamentRegistrationAuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tournament_team_id", nullable = false, updatable = false)
    private long entryId;

    @Column(name = "tournament_id", nullable = false, updatable = false)
    private long tournamentId;

    @Column(name = "team_id", nullable = false, updatable = false)
    private long teamId;

    @Column(name = "actor_user_id", nullable = false, updatable = false)
    private long actorId;

    @Column(nullable = false, updatable = false, length = 20)
    private String event;

    @Column(name = "command_id", nullable = false, updatable = false, length = 100)
    private String commandId;

    @Column(name = "command_fingerprint", nullable = false, updatable = false, length = 64)
    private String commandFingerprint;

    @Column(name = "expected_version", nullable = false, updatable = false)
    private long expectedVersion;

    @Column(name = "new_version", nullable = false, updatable = false)
    private long newVersion;

    @Column(name = "previous_status", updatable = false, length = 30)
    private String previousStatus;

    @Column(name = "new_status", nullable = false, updatable = false, length = 30)
    private String newStatus;

    @Convert(converter = UtcInstantConverter.class)
    @Column(
            name = "occurred_at",
            nullable = false,
            updatable = false,
            columnDefinition = "datetime(6)")
    private Instant occurredAt;

    @Column(updatable = false, length = 500)
    private String reason;

    protected TournamentRegistrationAuditEntity() {}

    static TournamentRegistrationAuditEntity submit(
            TournamentRosterCaptureEntity h, String command, String fingerprint) {
        var r = new TournamentRegistrationAuditEntity();
        r.entryId = h.getEntryId();
        r.tournamentId = h.getTournamentId();
        r.teamId = h.getTeamId();
        r.actorId = h.getSubmittedBy();
        r.event = "SUBMIT";
        r.commandId = command;
        r.commandFingerprint = fingerprint;
        r.expectedVersion = 0;
        r.newVersion = 1;
        r.newStatus = "PENDING";
        r.occurredAt = h.getSubmittedAt();
        return r;
    }

    static TournamentRegistrationAuditEntity approve(
            TournamentRosterCaptureEntity h,
            long actor,
            String command,
            String fingerprint,
            Instant now) {
        var r = new TournamentRegistrationAuditEntity();
        r.entryId = h.getEntryId();
        r.tournamentId = h.getTournamentId();
        r.teamId = h.getTeamId();
        r.actorId = actor;
        r.event = "APPROVE";
        r.commandId = command;
        r.commandFingerprint = fingerprint;
        r.expectedVersion = 1;
        r.newVersion = 2;
        r.previousStatus = "PENDING";
        r.newStatus = "APPROVED";
        r.occurredAt = now;
        return r;
    }
}
