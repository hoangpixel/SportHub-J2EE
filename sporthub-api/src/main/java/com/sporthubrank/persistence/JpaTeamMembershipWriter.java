package com.sporthubrank.persistence;

import com.sporthub.domain.team.TeamMembershipPolicy;
import com.sporthub.domain.team.TeamMembershipPolicy.*;
import com.sporthub.entity.Team;
import com.sporthub.enums.UserStatus;
import com.sporthub.exception.*;
import com.sporthub.security.CustomUserDetails;
import jakarta.persistence.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

public final class JpaTeamMembershipWriter {
    private final JpaTeamMembershipTransaction runner;
    private final EntityManager em;
    private final Clock clock;

    public record Command(
            String commandId,
            Operation operation,
            long teamId,
            long userId,
            long invitationGeneration,
            long expectedVersion,
            String reason) {}

    public record Receipt(
            long auditId,
            String commandId,
            String fingerprint,
            long membershipId,
            long teamId,
            long userId,
            long actorUserId,
            String event,
            Status status,
            long invitationGeneration,
            long version,
            long invitedByUserId,
            Instant invitedAt,
            Long acceptedByUserId,
            Instant acceptedAt,
            Instant occurredAt,
            String reason) {}

    public JpaTeamMembershipWriter(
            JpaTeamMembershipTransaction runner, EntityManager em, Clock clock) {
        this.runner = Objects.requireNonNull(runner);
        this.em = Objects.requireNonNull(em);
        this.clock = Objects.requireNonNull(clock);
    }

    public Receipt execute(Command command) {
        validate(command);

        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Sport writer requires its own clean transaction");
        long actor = actor();
        runner.requireCleanEntry();
        String fingerprint = fingerprint(command, actor);

        long sport =
                em
                        .createQuery("select t.sport.id from Team t where t.id=:team", Long.class)
                        .setParameter("team", command.teamId())
                        .getResultList()
                        .stream()
                        .findFirst()
                        .orElseThrow(() -> new ResourceNotFoundException("Team not found"));
        return runner.execute(
                sport,
                scope -> {
                    for (long user : new TreeSet<>(List.of(actor, command.userId())))
                        scope.lockUser(user);
                    var actorRow = scope.lockedUser(actor);
                    var subject = scope.lockedUser(command.userId());
                    Team team =
                            em.find(Team.class, command.teamId(), LockModeType.PESSIMISTIC_WRITE);
                    if (team == null) throw new ResourceNotFoundException("Team not found");
                    em.refresh(team, LockModeType.PESSIMISTIC_WRITE);
                    require(team.getSport().getId() == sport, "Team Sport changed during routing");
                    authorize(command, actor, actorRow.getStatus(), team);
                    var receipts =
                            em.createQuery(
                                            "select a from TeamMembershipAuditEntity a where a.commandId=:command",
                                            TeamMembershipAuditEntity.class)
                                    .setParameter("command", command.commandId())
                                    .getResultList();
                    require(receipts.size() <= 1, "Duplicate membership command receipts");
                    if (!receipts.isEmpty()) {
                        var original = receipts.getFirst();
                        require(
                                original.getCommandFingerprint().equals(fingerprint)
                                        && original.getActorUserId() == actor
                                        && original.getTeamId() == command.teamId()
                                        && original.getSubjectUserId() == command.userId()
                                        && original.getPreviousGeneration()
                                                == command.invitationGeneration()
                                        && original.getExpectedVersion()
                                                == command.expectedVersion()
                                        && Objects.equals(original.getReason(), command.reason())
                                        && original.getEvent().equals(event(command)),
                                "Command ID already bound to different membership intent");
                        authorize(command, actor, actorRow.getStatus(), team);
                        return original.receipt();
                    }
                    var members =
                            em.createQuery(
                                            "select m from TeamMembershipEntity m where m.teamId=:team and m.userId=:user",
                                            TeamMembershipEntity.class)
                                    .setParameter("team", command.teamId())
                                    .setParameter("user", command.userId())
                                    .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                                    .getResultList();
                    require(members.size() <= 1, "Duplicate membership identities");
                    TeamMembershipEntity current = members.isEmpty() ? null : members.getFirst();
                    if (current != null) em.refresh(current, LockModeType.PESSIMISTIC_WRITE);
                    var plan =
                            TeamMembershipPolicy.decide(
                                    command.operation(),
                                    new TeamMembershipPolicy.Team(
                                            team.getId(),
                                            team.getOwnerUser().getId(),
                                            "ACTIVE".equals(team.getStatus())),
                                    new Account(
                                            actor,
                                            actorRow.getStatus() == UserStatus.ACTIVE,
                                            team.getOwnerUser().getId() != actor
                                                    && ownerCommand(command)
                                                    && manager(actor)),
                                    new Account(
                                            subject.getId(),
                                            subject.getStatus() == UserStatus.ACTIVE),
                                    current == null ? null : current.snapshot(),
                                    command.invitationGeneration(),
                                    command.expectedVersion());
                    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
                    if (current == null) {
                        current = TeamMembershipEntity.initial(plan, actor, now);
                        em.persist(current);
                    } else current.apply(plan, actor, now);
                    em.flush();
                    var audit =
                            TeamMembershipAuditEntity.capture(
                                    current,
                                    plan,
                                    actor,
                                    command.commandId(),
                                    fingerprint,
                                    command.reason(),
                                    now);
                    em.persist(audit);
                    em.flush();
                    authorize(command, actor, actorRow.getStatus(), team);
                    return audit.receipt();
                });
    }

    private static String event(Command command) {
        return command.operation() == Operation.INVITE && command.invitationGeneration() > 0
                ? "REINVITE"
                : command.operation().name();
    }

    private static long actor() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null
                || !auth.isAuthenticated()
                || !(auth.getPrincipal() instanceof CustomUserDetails user)
                || !user.isEnabled()
                || user.getId() == null
                || user.getId() <= 0)
            throw new SecurityException("Authenticated server user required");
        return user.getId();
    }

    private void authorize(Command c, long actor, UserStatus persistedStatus, Team team) {
        if (actor() != actor || persistedStatus != UserStatus.ACTIVE)
            throw new SecurityException("Current ACTIVE actor required");
        if ((c.operation() == Operation.REMOVE || c.operation() == Operation.LEAVE)
                && c.userId() == team.getOwnerUser().getId())
            throw new SecurityException("Team owner cannot be removed");
        boolean owner =
                c.operation() == Operation.INVITE
                        || c.operation() == Operation.CANCEL
                        || c.operation() == Operation.REMOVE;
        if (owner ? team.getOwnerUser().getId() != actor && !manager(actor) : c.userId() != actor)
            throw new SecurityException(
                    owner
                            ? "Current Team owner required"
                            : "Only affected user may respond or leave");
    }

    private static boolean ownerCommand(Command c) {
        return Set.of(Operation.INVITE, Operation.CANCEL, Operation.REMOVE).contains(c.operation());
    }

    private boolean manager(long actor) {
        return !em.createNativeQuery(
                        "SELECT p.id FROM permissions p JOIN role_permissions rp ON rp.permission_id=p.id JOIN user_roles ur ON ur.role_id=rp.role_id WHERE ur.user_id=:actor AND BINARY p.code='MANAGE_TEAMS' FOR SHARE")
                .setParameter("actor", actor)
                .getResultList()
                .isEmpty();
    }

    private static void validate(Command c) {
        Objects.requireNonNull(c, "Command required");
        Objects.requireNonNull(c.operation(), "Operation required");
        try {
            if (c.commandId() == null
                    || !UUID.fromString(c.commandId()).toString().equals(c.commandId()))
                throw new IllegalArgumentException();
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Canonical lowercase UUID command ID required");
        }
        if (c.teamId() <= 0
                || c.userId() <= 0
                || c.invitationGeneration() < 0
                || c.expectedVersion() < 0)
            throw new IllegalArgumentException(
                    "Positive scope and nonnegative preconditions required");
        if (c.reason() != null) {

            for (int i = 0; i < c.reason().length(); i++) {
                char unit = c.reason().charAt(i);
                if (Character.isHighSurrogate(unit)) {
                    if (i + 1 >= c.reason().length()
                            || !Character.isLowSurrogate(c.reason().charAt(i + 1)))
                        throw new IllegalArgumentException(
                                "Reason must contain well-formed Unicode");
                    i++;
                } else if (Character.isLowSurrogate(unit)) {
                    throw new IllegalArgumentException("Reason must contain well-formed Unicode");
                }
            }
        }
        if (c.reason() != null
                && (c.reason().codePointCount(0, c.reason().length()) > 500
                        || c.reason()
                                .codePoints()
                                .allMatch(
                                        ch ->
                                                Character.isWhitespace(ch)
                                                        || Character.isSpaceChar(ch))))
            throw new IllegalArgumentException("Reason must contain text and fit 500 characters");
        if (c.operation() == Operation.REMOVE && c.reason() == null)
            throw new IllegalArgumentException("REMOVE reason required");
    }

    static String fingerprint(Command c, long actor) {
        return SeasonFingerprint.hash(
                List.of(
                        "JAVA_MEMBERSHIP_COMMAND_V1",
                        c.operation().name(),
                        actor,
                        c.teamId(),
                        c.userId(),
                        c.invitationGeneration(),
                        c.expectedVersion(),
                        "MEMBER",
                        c.reason() != null,
                        c.reason() == null ? "" : c.reason()));
    }

    private static void require(boolean condition, String message) {
        TeamMembershipEntity.require(condition, message);
    }
}
