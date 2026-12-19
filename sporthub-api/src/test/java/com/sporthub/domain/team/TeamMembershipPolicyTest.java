package com.sporthub.domain.team;

import static com.sporthub.domain.team.TeamMembershipPolicy.*;
import static org.junit.jupiter.api.Assertions.*;

import com.sporthub.exception.ConflictException;
import java.util.*;
import org.junit.jupiter.api.Test;

class TeamMembershipPolicyTest {
    private static final Team TEAM = new Team(3, 10, true);
    private static final Account OWNER = new Account(10, true), MEMBER = new Account(20, true);

    private static Membership state(Status status) {
        return new Membership(7, 3, 20, status, 2, 5);
    }

    private static Plan decide(Operation op, Account actor, Membership current) {
        return TeamMembershipPolicy.decide(
                op,
                TEAM,
                actor,
                MEMBER,
                current,
                current == null ? 0 : current.invitationGeneration(),
                current == null ? 0 : current.version());
    }

    @Test
    void ownerInvitesSpecificUserWithoutActivatingOrInventingAnIdentity() {
        Plan p = decide(Operation.INVITE, OWNER, null);
        assertEquals(new Plan(Operation.INVITE, null, 3, 20, null, Status.INVITED, 0, 1, 0, 1), p);
    }

    @Test
    void nonOwnerCannotInviteCancelOrRemove() {
        for (Operation op : List.of(Operation.INVITE, Operation.CANCEL, Operation.REMOVE))
            assertThrows(
                    SecurityException.class,
                    () ->
                            decide(
                                    op,
                                    new Account(99, true),
                                    op == Operation.INVITE
                                            ? null
                                            : state(
                                                    op == Operation.CANCEL
                                                            ? Status.INVITED
                                                            : Status.ACTIVE)));
    }

    @Test
    void wrongInviteeCannotAcceptDeclineOrLeave() {
        for (Operation op : List.of(Operation.ACCEPT, Operation.DECLINE, Operation.LEAVE))
            assertThrows(
                    SecurityException.class,
                    () ->
                            decide(
                                    op,
                                    OWNER,
                                    state(op == Operation.LEAVE ? Status.ACTIVE : Status.INVITED)));
    }

    @Test
    void inactiveActorCannotPerformAnyOperation() {
        for (Operation op : Operation.values()) {
            long id =
                    op == Operation.INVITE || op == Operation.CANCEL || op == Operation.REMOVE
                            ? 10
                            : 20;
            assertThrows(
                    SecurityException.class,
                    () -> decide(op, new Account(id, false), state(Status.INVITED)));
        }
    }

    @Test
    void inactiveInviteeCannotBeInvitedOrAccepted() {
        Account inactive = new Account(20, false);
        assertThrows(
                ConflictException.class,
                () ->
                        TeamMembershipPolicy.decide(
                                Operation.INVITE, TEAM, OWNER, inactive, null, 0, 0));
        assertThrows(
                SecurityException.class,
                () ->
                        TeamMembershipPolicy.decide(
                                Operation.ACCEPT,
                                TEAM,
                                inactive,
                                inactive,
                                state(Status.INVITED),
                                2,
                                5));
    }

    @Test
    void acceptAndDeclinePreserveIdentityAndGenerationAndAdvanceVersionOnce() {
        assertEquals(
                new Plan(Operation.ACCEPT, 7L, 3, 20, Status.INVITED, Status.ACTIVE, 2, 2, 5, 6),
                decide(Operation.ACCEPT, MEMBER, state(Status.INVITED)));
        assertEquals(
                new Plan(Operation.DECLINE, 7L, 3, 20, Status.INVITED, Status.DECLINED, 2, 2, 5, 6),
                decide(Operation.DECLINE, MEMBER, state(Status.INVITED)));
    }

    @Test
    void ownerCancelIsAnExplicitNonActiveTransition() {
        assertEquals(
                Status.CANCELLED,
                decide(Operation.CANCEL, OWNER, state(Status.INVITED)).newStatus());
        assertThrows(
                ConflictException.class,
                () -> decide(Operation.CANCEL, OWNER, state(Status.ACTIVE)));
    }

    @Test
    void selfLeaveAndOwnerRemovalRemainDistinct() {
        assertEquals(
                new Plan(Operation.LEAVE, 7L, 3, 20, Status.ACTIVE, Status.LEFT, 2, 2, 5, 6),
                decide(Operation.LEAVE, MEMBER, state(Status.ACTIVE)));
        assertEquals(
                new Plan(Operation.REMOVE, 7L, 3, 20, Status.ACTIVE, Status.REMOVED, 2, 2, 5, 6),
                decide(Operation.REMOVE, OWNER, state(Status.ACTIVE)));
    }

    @Test
    void staleGenerationRejectsAcceptAndDeclineAfterReinvitation() {
        Membership reinvited = new Membership(7, 3, 20, Status.INVITED, 3, 6);
        for (Operation op : List.of(Operation.ACCEPT, Operation.DECLINE)) {
            var error =
                    assertThrows(
                            ConflictException.class,
                            () ->
                                    TeamMembershipPolicy.decide(
                                            op, TEAM, MEMBER, MEMBER, reinvited, 2, 6));
            assertEquals("INVITATION_GENERATION_CHANGED", error.getMessage());
        }
    }

    @Test
    void staleExpectedVersionRejectsAnOtherwiseCurrentInvitation() {
        var error =
                assertThrows(
                        ConflictException.class,
                        () ->
                                TeamMembershipPolicy.decide(
                                        Operation.ACCEPT,
                                        TEAM,
                                        MEMBER,
                                        MEMBER,
                                        state(Status.INVITED),
                                        2,
                                        4));
        assertEquals("MEMBERSHIP_VERSION_CHANGED", error.getMessage());
    }

    @Test
    void everyTerminalStateRequiresANewGenerationOnReinvite() {
        for (Status status :
                List.of(Status.DECLINED, Status.CANCELLED, Status.LEFT, Status.REMOVED))
            assertEquals(
                    new Plan(Operation.INVITE, 7L, 3, 20, status, Status.INVITED, 2, 3, 5, 6),
                    decide(Operation.INVITE, OWNER, state(status)));
    }

    @Test
    void duplicateInvitationAndActiveMemberInviteAreConflictsNotInMemoryRetries() {
        for (Status status : List.of(Status.INVITED, Status.ACTIVE))
            assertThrows(
                    ConflictException.class, () -> decide(Operation.INVITE, OWNER, state(status)));
    }

    @Test
    void transitionMatrixRejectsEveryUnsupportedStateAndOperationPair() {
        Map<Operation, Set<Status>> legal =
                Map.of(
                        Operation.INVITE,
                        Set.of(Status.DECLINED, Status.CANCELLED, Status.LEFT, Status.REMOVED),
                        Operation.ACCEPT,
                        Set.of(Status.INVITED),
                        Operation.DECLINE,
                        Set.of(Status.INVITED),
                        Operation.CANCEL,
                        Set.of(Status.INVITED),
                        Operation.LEAVE,
                        Set.of(Status.ACTIVE),
                        Operation.REMOVE,
                        Set.of(Status.ACTIVE));
        for (Operation op : Operation.values())
            for (Status status : Status.values()) {
                Account actor =
                        op == Operation.INVITE || op == Operation.CANCEL || op == Operation.REMOVE
                                ? OWNER
                                : MEMBER;
                if (!legal.get(op).contains(status))
                    assertThrows(
                            ConflictException.class,
                            () -> decide(op, actor, state(status)),
                            op + " from " + status);
            }
    }

    @Test
    void ownershipDoesNotImplyMembershipOrConsent() {
        assertThrows(
                ConflictException.class,
                () -> TeamMembershipPolicy.decide(Operation.LEAVE, TEAM, OWNER, OWNER, null, 0, 0));
        Plan invite = TeamMembershipPolicy.decide(Operation.INVITE, TEAM, OWNER, OWNER, null, 0, 0);
        assertEquals(Status.INVITED, invite.newStatus());
        var invitation = new Membership(8, 3, 10, Status.INVITED, 1, 1);
        assertEquals(
                Status.ACTIVE,
                TeamMembershipPolicy.decide(Operation.ACCEPT, TEAM, OWNER, OWNER, invitation, 1, 1)
                        .newStatus());
    }

    @Test
    void absentMembershipCannotBeAnsweredAndNonzeroAbsentPreconditionsConflict() {
        for (Operation op : List.of(Operation.ACCEPT, Operation.DECLINE, Operation.LEAVE))
            assertThrows(ConflictException.class, () -> decide(op, MEMBER, null));
        assertThrows(
                ConflictException.class,
                () ->
                        TeamMembershipPolicy.decide(
                                Operation.CANCEL, TEAM, OWNER, MEMBER, null, 0, 0));
        assertThrows(
                ConflictException.class,
                () ->
                        TeamMembershipPolicy.decide(
                                Operation.REMOVE, TEAM, OWNER, MEMBER, null, 0, 0));
        assertThrows(
                ConflictException.class,
                () ->
                        TeamMembershipPolicy.decide(
                                Operation.INVITE, TEAM, OWNER, MEMBER, null, 1, 0));
        assertThrows(
                ConflictException.class,
                () ->
                        TeamMembershipPolicy.decide(
                                Operation.INVITE, TEAM, OWNER, MEMBER, null, 0, 1));
    }

    @Test
    void corruptOrWrongScopeMembershipCannotProduceAPlan() {
        for (Membership corrupt :
                List.of(
                        new Membership(0, 3, 20, Status.INVITED, 2, 5),
                        new Membership(7, 4, 20, Status.INVITED, 2, 5),
                        new Membership(7, 3, 21, Status.INVITED, 2, 5),
                        new Membership(7, 3, 20, null, 2, 5),
                        new Membership(7, 3, 20, Status.INVITED, 0, 5),
                        new Membership(7, 3, 20, Status.INVITED, 3, 2)))
            assertThrows(ConflictException.class, () -> decide(Operation.ACCEPT, MEMBER, corrupt));
    }

    @Test
    void inactiveTeamBlocksJoinAndActiveMembershipOperationsButNotInvitationResolution() {
        Team inactive = new Team(3, 10, false);
        for (Operation op :
                List.of(Operation.INVITE, Operation.ACCEPT, Operation.LEAVE, Operation.REMOVE)) {
            Account actor = op == Operation.INVITE || op == Operation.REMOVE ? OWNER : MEMBER;
            Status status =
                    op == Operation.LEAVE || op == Operation.REMOVE
                            ? Status.ACTIVE
                            : Status.INVITED;
            var failure =
                    assertThrows(
                            ConflictException.class,
                            () ->
                                    TeamMembershipPolicy.decide(
                                            op, inactive, actor, MEMBER, state(status), 2, 5));
            assertEquals("TEAM_INACTIVE", failure.getMessage());
        }
        assertEquals(
                Status.DECLINED,
                TeamMembershipPolicy.decide(
                                Operation.DECLINE,
                                inactive,
                                MEMBER,
                                MEMBER,
                                state(Status.INVITED),
                                2,
                                5)
                        .newStatus());
        assertEquals(
                Status.CANCELLED,
                TeamMembershipPolicy.decide(
                                Operation.CANCEL,
                                inactive,
                                OWNER,
                                MEMBER,
                                state(Status.INVITED),
                                2,
                                5)
                        .newStatus());
    }

    @Test
    void versionAndGenerationNeverOverflow() {
        var exhausted = new Membership(7, 3, 20, Status.INVITED, 2, Long.MAX_VALUE);
        assertThrows(ConflictException.class, () -> decide(Operation.ACCEPT, MEMBER, exhausted));
        var lastGeneration = new Membership(7, 3, 20, Status.LEFT, Long.MAX_VALUE, Long.MAX_VALUE);
        assertThrows(
                ConflictException.class, () -> decide(Operation.INVITE, OWNER, lastGeneration));
        var lastSafe =
                new Membership(7, 3, 20, Status.LEFT, Long.MAX_VALUE - 1, Long.MAX_VALUE - 1);
        Plan p = decide(Operation.INVITE, OWNER, lastSafe);
        assertEquals(Long.MAX_VALUE, p.newGeneration());
        assertEquals(Long.MAX_VALUE, p.newVersion());
    }

    @Test
    void repeatedPureEvaluationNeverMutatesItsInputsOrPretendsToPersistARetry() {
        Membership original = state(Status.INVITED);
        Plan first = decide(Operation.ACCEPT, MEMBER, original);
        assertEquals(first, decide(Operation.ACCEPT, MEMBER, original));
        assertEquals(new Membership(7, 3, 20, Status.INVITED, 2, 5), original);
        Membership alreadyAccepted = new Membership(7, 3, 20, Status.ACTIVE, 2, 6);
        assertThrows(
                ConflictException.class, () -> decide(Operation.ACCEPT, MEMBER, alreadyAccepted));
    }

    @Test
    void invalidIdentityAndNegativePreconditionsAreInvalidInputs() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        TeamMembershipPolicy.decide(
                                Operation.INVITE,
                                new Team(0, 10, true),
                                OWNER,
                                MEMBER,
                                null,
                                0,
                                0));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        TeamMembershipPolicy.decide(
                                Operation.INVITE, TEAM, OWNER, new Account(0, true), null, 0, 0));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        TeamMembershipPolicy.decide(
                                Operation.INVITE, TEAM, OWNER, MEMBER, null, -1, 0));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        TeamMembershipPolicy.decide(
                                Operation.INVITE, TEAM, OWNER, MEMBER, null, 0, -1));
    }
}
