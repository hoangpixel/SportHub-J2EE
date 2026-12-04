package com.sporthub.domain.team;

import com.sporthub.exception.ConflictException;
import java.util.Objects;

public final class TeamMembershipPolicy {
    private TeamMembershipPolicy() {}

    public enum Status {
        INVITED,
        ACTIVE,
        DECLINED,
        CANCELLED,
        LEFT,
        REMOVED
    }

    public enum Operation {
        INVITE,
        ACCEPT,
        DECLINE,
        CANCEL,
        LEAVE,
        REMOVE
    }

    public record Team(long id, long ownerUserId, boolean active) {}

    public record Account(long id, boolean active, boolean manageTeams) {
        public Account(long id, boolean active) {
            this(id, active, false);
        }
    }

    public record Membership(
            long id,
            long teamId,
            long userId,
            Status status,
            long invitationGeneration,
            long version) {}

    public record Plan(
            Operation operation,
            Long membershipId,
            long teamId,
            long userId,
            Status previousStatus,
            Status newStatus,
            long previousGeneration,
            long newGeneration,
            long previousVersion,
            long newVersion) {}

    public static Plan decide(
            Operation operation,
            Team team,
            Account actor,
            Account subject,
            Membership membership,
            long expectedGeneration,
            long expectedVersion) {
        Objects.requireNonNull(operation, "Operation required");
        Objects.requireNonNull(team, "Trusted Team required");
        Objects.requireNonNull(actor, "Authenticated actor account required");
        Objects.requireNonNull(subject, "Persisted subject account required");
        if (team.id() <= 0
                || team.ownerUserId() <= 0
                || actor.id() <= 0
                || subject.id() <= 0
                || expectedGeneration < 0
                || expectedVersion < 0)
            throw new IllegalArgumentException(
                    "Positive identities and nonnegative preconditions required");
        if (!actor.active()) throw new SecurityException("Active authenticated actor required");
        boolean ownerCommand =
                operation == Operation.INVITE
                        || operation == Operation.CANCEL
                        || operation == Operation.REMOVE;
        if (ownerCommand
                ? actor.id() != team.ownerUserId() && !actor.manageTeams()
                : actor.id() != subject.id())
            throw new SecurityException(
                    ownerCommand
                            ? "Current Team owner required"
                            : "Only the affected user may respond or leave");

        if (operation != Operation.DECLINE && operation != Operation.CANCEL)
            require(team.active(), "TEAM_INACTIVE");
        if (operation == Operation.INVITE || operation == Operation.ACCEPT)
            require(subject.active(), "SUBJECT_ACCOUNT_INACTIVE");

        if (membership == null) {
            require(operation == Operation.INVITE, "MEMBERSHIP_REQUIRED");
            require(
                    expectedGeneration == 0 && expectedVersion == 0,
                    "ABSENT_MEMBERSHIP_PRECONDITION_CHANGED");

            return new Plan(
                    operation, null, team.id(), subject.id(), null, Status.INVITED, 0, 1, 0, 1);
        }
        require(
                membership.id() > 0
                        && membership.teamId() == team.id()
                        && membership.userId() == subject.id(),
                "MEMBERSHIP_SCOPE_MISMATCH");
        require(
                membership.status() != null
                        && membership.invitationGeneration() > 0
                        && membership.version() >= membership.invitationGeneration(),
                "CORRUPT_MEMBERSHIP_STATE");
        require(
                membership.invitationGeneration() == expectedGeneration,
                "INVITATION_GENERATION_CHANGED");
        require(membership.version() == expectedVersion, "MEMBERSHIP_VERSION_CHANGED");

        Status next =
                switch (operation) {
                    case INVITE -> {
                        require(
                                terminal(membership.status()),
                                "INVITATION_OR_ACTIVE_MEMBERSHIP_ALREADY_EXISTS");
                        yield Status.INVITED;
                    }
                    case ACCEPT -> {
                        require(membership.status() == Status.INVITED, "INVITATION_NOT_PENDING");
                        yield Status.ACTIVE;
                    }
                    case DECLINE -> {
                        require(membership.status() == Status.INVITED, "INVITATION_NOT_PENDING");
                        yield Status.DECLINED;
                    }
                    case CANCEL -> {
                        require(membership.status() == Status.INVITED, "INVITATION_NOT_PENDING");
                        yield Status.CANCELLED;
                    }
                    case LEAVE -> {
                        require(membership.status() == Status.ACTIVE, "ACTIVE_MEMBERSHIP_REQUIRED");
                        yield Status.LEFT;
                    }
                    case REMOVE -> {
                        require(membership.status() == Status.ACTIVE, "ACTIVE_MEMBERSHIP_REQUIRED");
                        yield Status.REMOVED;
                    }
                };
        require(membership.version() < Long.MAX_VALUE, "MEMBERSHIP_VERSION_EXHAUSTED");
        if (operation == Operation.INVITE)
            require(
                    membership.invitationGeneration() < Long.MAX_VALUE,
                    "INVITATION_GENERATION_EXHAUSTED");
        long nextGeneration =
                operation == Operation.INVITE
                        ? membership.invitationGeneration() + 1
                        : membership.invitationGeneration();
        return new Plan(
                operation,
                membership.id(),
                team.id(),
                subject.id(),
                membership.status(),
                next,
                membership.invitationGeneration(),
                nextGeneration,
                membership.version(),
                membership.version() + 1);
    }

    private static boolean terminal(Status status) {
        return status == Status.DECLINED
                || status == Status.CANCELLED
                || status == Status.LEFT
                || status == Status.REMOVED;
    }

    private static void require(boolean condition, String reason) {
        if (!condition) throw new ConflictException(reason);
    }
}
