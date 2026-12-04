package com.sporthubrank.persistence;

import com.sporthub.domain.team.TeamMembershipPolicy;
import com.sporthub.domain.team.TeamMembershipPolicy.*;
import com.sporthub.exception.ConflictException;
import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(
        name = "team_members",
        uniqueConstraints =
                @UniqueConstraint(
                        name = "uk_team_member_user",
                        columnNames = {"team_id", "user_id"}))
@Getter
@DynamicUpdate
public class TeamMembershipEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "team_id", nullable = false, updatable = false)
    private long teamId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private long userId;

    @Column(name = "team_role", nullable = false, updatable = false, length = 50)
    private String teamRole;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 30)
    private Status status;

    @Column(name = "invitation_generation", nullable = false)
    private long invitationGeneration;

    @Column(nullable = false)
    private long version;

    @Column(name = "invited_by_user_id", nullable = false)
    private long invitedByUserId;

    @Convert(converter = UtcInstantConverter.class)
    @Column(name = "invited_at", nullable = false, columnDefinition = "datetime(6)")
    private Instant invitedAt;

    @Column(name = "accepted_by_user_id")
    private Long acceptedByUserId;

    @Convert(converter = UtcInstantConverter.class)
    @Column(name = "accepted_at", columnDefinition = "datetime(6)")
    private Instant acceptedAt;

    protected TeamMembershipEntity() {}

    TeamMembershipPolicy.Membership snapshot() {
        require(
                id != null
                        && id > 0
                        && "MEMBER".equals(teamRole)
                        && invitedByUserId > 0
                        && micros(invitedAt),
                "Invalid persisted membership metadata");
        boolean accepted =
                status == Status.ACTIVE || status == Status.LEFT || status == Status.REMOVED;
        require(
                accepted
                        ? acceptedByUserId != null
                                && acceptedByUserId == userId
                                && micros(acceptedAt)
                                && !acceptedAt.isBefore(invitedAt)
                        : acceptedByUserId == null && acceptedAt == null,
                "Invalid persisted acceptance metadata");
        return new TeamMembershipPolicy.Membership(
                id, teamId, userId, status, invitationGeneration, version);
    }

    static TeamMembershipEntity initial(Plan plan, long actor, Instant now) {
        require(
                plan.membershipId() == null
                        && plan.operation() == Operation.INVITE
                        && plan.previousVersion() == 0,
                "Initial invitation plan required");
        var row = new TeamMembershipEntity();
        row.teamId = plan.teamId();
        row.userId = plan.userId();
        row.teamRole = "MEMBER";
        row.apply(plan, actor, now);
        return row;
    }

    void apply(Plan plan, long actor, Instant now) {
        require(
                micros(now)
                        && actor > 0
                        && java.util.Objects.equals(id, plan.membershipId())
                        && teamId == plan.teamId()
                        && userId == plan.userId()
                        && version == plan.previousVersion()
                        && invitationGeneration == plan.previousGeneration()
                        && status == plan.previousStatus(),
                "Locked membership changed");
        require(
                invitedAt == null || !now.isBefore(invitedAt),
                "Membership clock precedes invitation");
        require(
                acceptedAt == null || !now.isBefore(acceptedAt),
                "Membership clock precedes acceptance");
        if (plan.operation() == Operation.INVITE) {
            invitedByUserId = actor;
            invitedAt = now;
            acceptedByUserId = null;
            acceptedAt = null;
        } else if (plan.operation() == Operation.ACCEPT) {
            acceptedByUserId = actor;
            acceptedAt = now;
        }

        status = plan.newStatus();
        invitationGeneration = plan.newGeneration();
        version = plan.newVersion();
    }

    static boolean micros(Instant value) {
        return value != null && value.getNano() % 1000 == 0;
    }

    static void require(boolean condition, String message) {
        if (!condition) throw new ConflictException(message);
    }
}
