package com.sporthub.domain.team;

import com.sporthub.exception.ConflictException;
import java.util.Objects;

/** Pure fresh-transition policy for the approved roster V1 contract. No Spring, persistence,
 * Rank, roster, role, command ID, clock or durable receipt dependency.
 *
 * Inputs are TRUSTED snapshots, not HTTP payloads: the future owning transaction must obtain
 * authenticated actor, persisted account status, Team ownership and membership under canonical
 * Sport-first locks and revalidate them before committing state + audit. This class cannot prove
 * provenance of caller-constructed snapshots. manageTeams must come from a current persisted
 * grant checked by the owning writer; no JWT authority/ADMIN role fallback is accepted.
 * Exact accepted-command retries belong at the future receipt boundary BEFORE this fresh decision;
 * returning a Plan is neither a write nor a successful/idempotent persistence receipt.
 */
public final class TeamMembershipPolicy {
    private TeamMembershipPolicy() {}

    public enum Status { INVITED, ACTIVE, DECLINED, CANCELLED, LEFT, REMOVED }
    public enum Operation { INVITE, ACCEPT, DECLINE, CANCEL, LEAVE, REMOVE }
    public record Team(long id, long ownerUserId, boolean active) {}
    public record Account(long id, boolean active,boolean manageTeams) {
        public Account(long id,boolean active){this(id,active,false);}
    }
    public record Membership(long id, long teamId, long userId, Status status,
                             long invitationGeneration, long version) {}
    /** Null membershipId only for a proposed first invitation; no generated ID is fabricated. */
    public record Plan(Operation operation, Long membershipId, long teamId, long userId,
                       Status previousStatus, Status newStatus, long previousGeneration,
                       long newGeneration, long previousVersion, long newVersion) {}

    /** expectedGeneration/version identify the current snapshot, not a requested next value.
     * Absent membership uses explicit 0/0 preconditions; all persisted memberships require >0.
     * This is a domain precondition convention, not a finalized REST/command protocol.
     */
    public static Plan decide(Operation operation, Team team, Account actor, Account subject,
                              Membership membership, long expectedGeneration, long expectedVersion) {
        Objects.requireNonNull(operation, "Operation required");
        Objects.requireNonNull(team, "Trusted Team required");
        Objects.requireNonNull(actor, "Authenticated actor account required");
        Objects.requireNonNull(subject, "Persisted subject account required");
        if (team.id() <= 0 || team.ownerUserId() <= 0 || actor.id() <= 0 || subject.id() <= 0
                || expectedGeneration < 0 || expectedVersion < 0)
            throw new IllegalArgumentException("Positive identities and nonnegative preconditions required");
        if (!actor.active()) throw new SecurityException("Active authenticated actor required");
        boolean ownerCommand = operation == Operation.INVITE || operation == Operation.CANCEL || operation == Operation.REMOVE;
        if (ownerCommand ? actor.id() != team.ownerUserId()&&!actor.manageTeams() : actor.id() != subject.id())
            throw new SecurityException(ownerCommand ? "Current Team owner required" : "Only the affected user may respond or leave");

        // Reuse .NET inactive-Team checks for invite/accept/leave/remove. Decline/cancel are
        // explicit invitation resolution, allowed without reactivating the Team or membership.
        if (operation != Operation.DECLINE && operation != Operation.CANCEL)
            require(team.active(), "TEAM_INACTIVE");
        if (operation == Operation.INVITE || operation == Operation.ACCEPT)
            require(subject.active(), "SUBJECT_ACCOUNT_INACTIVE");

        if (membership == null) {
            require(operation == Operation.INVITE, "MEMBERSHIP_REQUIRED");
            require(expectedGeneration == 0 && expectedVersion == 0, "ABSENT_MEMBERSHIP_PRECONDITION_CHANGED");
            // Ownership alone never yields ACTIVE, including when owner explicitly invites self.
            return new Plan(operation, null, team.id(), subject.id(), null, Status.INVITED, 0, 1, 0, 1);
        }
        require(membership.id() > 0 && membership.teamId() == team.id() && membership.userId() == subject.id(),
            "MEMBERSHIP_SCOPE_MISMATCH");
        require(membership.status() != null && membership.invitationGeneration() > 0
            && membership.version() >= membership.invitationGeneration(), "CORRUPT_MEMBERSHIP_STATE");
        require(membership.invitationGeneration() == expectedGeneration, "INVITATION_GENERATION_CHANGED");
        require(membership.version() == expectedVersion, "MEMBERSHIP_VERSION_CHANGED");

        Status next = switch (operation) {
            case INVITE -> {
                require(terminal(membership.status()), "INVITATION_OR_ACTIVE_MEMBERSHIP_ALREADY_EXISTS");
                yield Status.INVITED;
            }
            case ACCEPT -> { require(membership.status() == Status.INVITED, "INVITATION_NOT_PENDING"); yield Status.ACTIVE; }
            case DECLINE -> { require(membership.status() == Status.INVITED, "INVITATION_NOT_PENDING"); yield Status.DECLINED; }
            case CANCEL -> { require(membership.status() == Status.INVITED, "INVITATION_NOT_PENDING"); yield Status.CANCELLED; }
            case LEAVE -> { require(membership.status() == Status.ACTIVE, "ACTIVE_MEMBERSHIP_REQUIRED"); yield Status.LEFT; }
            case REMOVE -> { require(membership.status() == Status.ACTIVE, "ACTIVE_MEMBERSHIP_REQUIRED"); yield Status.REMOVED; }
        };
        require(membership.version() < Long.MAX_VALUE, "MEMBERSHIP_VERSION_EXHAUSTED");
        if (operation == Operation.INVITE)
            require(membership.invitationGeneration() < Long.MAX_VALUE, "INVITATION_GENERATION_EXHAUSTED");
        long nextGeneration = operation == Operation.INVITE ? membership.invitationGeneration() + 1
            : membership.invitationGeneration();
        return new Plan(operation, membership.id(), team.id(), subject.id(), membership.status(), next,
            membership.invitationGeneration(), nextGeneration, membership.version(), membership.version() + 1);
    }

    private static boolean terminal(Status status) {
        return status == Status.DECLINED || status == Status.CANCELLED || status == Status.LEFT || status == Status.REMOVED;
    }
    private static void require(boolean condition, String reason) {
        if (!condition) throw new ConflictException(reason);
    }
}
