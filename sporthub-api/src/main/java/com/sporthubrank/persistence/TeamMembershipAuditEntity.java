package com.sporthubrank.persistence;

import com.sporthub.domain.team.TeamMembershipPolicy.*;
import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(
        name = "team_membership_audits",
        uniqueConstraints = {
            @UniqueConstraint(name = "uk_membership_audit_command", columnNames = "command_id"),
            @UniqueConstraint(
                    name = "uk_membership_audit_version",
                    columnNames = {"team_member_id", "new_version"})
        })
@Getter
@Immutable
public class TeamMembershipAuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "team_member_id", nullable = false, updatable = false)
    private long teamMemberId;

    @Column(name = "team_id", nullable = false, updatable = false)
    private long teamId;

    @Column(name = "subject_user_id", nullable = false, updatable = false)
    private long subjectUserId;

    @Column(name = "actor_user_id", nullable = false, updatable = false)
    private long actorUserId;

    @Column(nullable = false, updatable = false, length = 20)
    private String event;

    @Column(name = "command_id", nullable = false, updatable = false, length = 100)
    private String commandId;

    @Column(name = "command_fingerprint", nullable = false, updatable = false, length = 64)
    private String commandFingerprint;

    @Column(name = "previous_generation", nullable = false, updatable = false)
    private long previousGeneration;

    @Column(name = "new_generation", nullable = false, updatable = false)
    private long newGeneration;

    @Column(name = "expected_version", nullable = false, updatable = false)
    private long expectedVersion;

    @Column(name = "new_version", nullable = false, updatable = false)
    private long newVersion;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "previous_status", updatable = false, length = 30)
    private Status previousStatus;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "new_status", nullable = false, updatable = false, length = 30)
    private Status newStatus;

    @Column(name = "invited_by_user_id", nullable = false, updatable = false)
    private long invitedByUserId;

    @Convert(converter = UtcInstantConverter.class)
    @Column(
            name = "invited_at",
            nullable = false,
            updatable = false,
            columnDefinition = "datetime(6)")
    private Instant invitedAt;

    @Column(name = "accepted_by_user_id", updatable = false)
    private Long acceptedByUserId;

    @Convert(converter = UtcInstantConverter.class)
    @Column(name = "accepted_at", updatable = false, columnDefinition = "datetime(6)")
    private Instant acceptedAt;

    @Convert(converter = UtcInstantConverter.class)
    @Column(
            name = "occurred_at",
            nullable = false,
            updatable = false,
            columnDefinition = "datetime(6)")
    private Instant occurredAt;

    @Column(updatable = false, length = 500)
    private String reason;

    protected TeamMembershipAuditEntity() {}

    static TeamMembershipAuditEntity capture(
            TeamMembershipEntity member,
            Plan plan,
            long actor,
            String commandId,
            String fingerprint,
            String reason,
            Instant now) {
        TeamMembershipEntity.require(
                member.getId() != null && member.getId() > 0,
                "Generated membership identity required");
        var row = new TeamMembershipAuditEntity();
        row.teamMemberId = member.getId();
        row.teamId = member.getTeamId();
        row.subjectUserId = member.getUserId();
        row.actorUserId = actor;
        row.event =
                plan.operation() == Operation.INVITE && plan.previousGeneration() > 0
                        ? "REINVITE"
                        : plan.operation().name();
        row.commandId = commandId;
        row.commandFingerprint = fingerprint;
        row.previousGeneration = plan.previousGeneration();
        row.newGeneration = plan.newGeneration();
        row.expectedVersion = plan.previousVersion();
        row.newVersion = plan.newVersion();
        row.previousStatus = plan.previousStatus();
        row.newStatus = plan.newStatus();
        row.invitedByUserId = member.getInvitedByUserId();
        row.invitedAt = member.getInvitedAt();
        row.acceptedByUserId = member.getAcceptedByUserId();
        row.acceptedAt = member.getAcceptedAt();
        row.occurredAt = now;
        row.reason = reason;
        return row;
    }

    JpaTeamMembershipWriter.Receipt receipt() {
        TeamMembershipEntity.require(
                id != null
                        && id > 0
                        && teamMemberId > 0
                        && newStatus != null
                        && newVersion > 0
                        && newGeneration > 0
                        && TeamMembershipEntity.micros(occurredAt),
                "Invalid original membership receipt");
        return new JpaTeamMembershipWriter.Receipt(
                id,
                commandId,
                commandFingerprint,
                teamMemberId,
                teamId,
                subjectUserId,
                actorUserId,
                event,
                newStatus,
                newGeneration,
                newVersion,
                invitedByUserId,
                invitedAt,
                acceptedByUserId,
                acceptedAt,
                occurredAt,
                reason);
    }
}
