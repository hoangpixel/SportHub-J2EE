package com.sporthub.domain.tournament;

import static com.sporthub.domain.tournament.RankedRosterCapturePrerequisites.*;
import static com.sporthub.domain.tournament.TournamentRegistrationEligibility.*;
import static org.junit.jupiter.api.Assertions.*;
import com.sporthub.constant.Permissions;
import com.sporthub.domain.team.TeamMembershipPolicy.Status;
import com.sporthub.exception.ConflictException;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;

class RankedRosterCapturePrerequisitesTest {
    static final Instant NOW = Instant.parse("2026-11-28T08:00:00.123456Z");
    static final Instant INVITED = Instant.parse("2026-11-27T00:00:00Z"),
            ACCEPTED = INVITED.plusSeconds(3600);
    final Scope scope = new Scope(4, 2, 3);
    final Actor owner = new Actor(1, true, Set.of(Permissions.REGISTER_TOURNAMENT));
    final Team team = new Team(2, 3, 1, true);
    final Tournament tournament =
            new Tournament(
                    4,
                    3,
                    9,
                    true,
                    LocalDate.of(2026, 11, 28),
                    LocalDate.of(2026, 11, 28),
                    "ALL_MEMBERS",
                    null,
                    null);

    PlayerEvidence evidence(long user, int rating, String tier, long generation, long version) {
        var member =
                new Membership(
                        100 + user,
                        2,
                        user,
                        Status.ACTIVE,
                        generation,
                        version,
                        user,
                        INVITED,
                        ACCEPTED);
        var player = new Player(user, member, new Rank(200 + user, user, 3, rating, tier));
        var invite =
                new MembershipAudit(
                        user * 10 + 1,
                        member.id(),
                        2,
                        user,
                        1,
                        generation == 1 ? "INVITE" : "REINVITE",
                        generation == 1 ? null : Status.LEFT,
                        Status.INVITED,
                        generation - 1,
                        generation,
                        version - 2,
                        version - 1,
                        1,
                        INVITED,
                        null,
                        null,
                        INVITED);
        var accept =
                new MembershipAudit(
                        user * 10 + 2,
                        member.id(),
                        2,
                        user,
                        user,
                        "ACCEPT",
                        Status.INVITED,
                        Status.ACTIVE,
                        generation,
                        generation,
                        version - 1,
                        version,
                        1,
                        INVITED,
                        user,
                        ACCEPTED,
                        ACCEPTED);
        return new PlayerEvidence(player, 1, invite, accept);
    }

    PlayerEvidence evidence() {
        return evidence(8, -17, "IRON", 1, 2);
    }

    CapturePrerequisites evaluate(List<Long> ids, int count, List<PlayerEvidence> rows) {
        return RankedRosterCapturePrerequisites.evaluate(
                scope, owner, tournament, team, ids, count, rows, Set.of(), false, NOW);
    }

    CapturePrerequisites evaluate(PlayerEvidence e) {
        return evaluate(List.of(8L), 1, List.of(e));
    }

    void rejected(PlayerEvidence e) {
        assertThrows(ConflictException.class, () -> evaluate(e));
    }

    PlayerEvidence audits(PlayerEvidence e, MembershipAudit i, MembershipAudit a) {
        return new PlayerEvidence(e.player(), e.currentInvitedBy(), i, a);
    }

    MembershipAudit change(MembershipAudit row, String name, Object value) {
        try {
            var fields = MembershipAudit.class.getRecordComponents();
            Object[] values = new Object[fields.length];
            Class<?>[] types = new Class<?>[fields.length];
            boolean found = false;
            for (int i = 0; i < fields.length; i++) {
                types[i] = fields[i].getType();
                values[i] = fields[i].getAccessor().invoke(row);
                if (fields[i].getName().equals(name)) {
                    values[i] = value;
                    found = true;
                }
            }
            assertTrue(found, "Fixture field must exist");
            return MembershipAudit.class.getDeclaredConstructor(types).newInstance(values);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("Invalid test fixture", failure);
        }
    }

    @Test
    void completeRankedSelectionProducesOnlyImmutableDeterministicPrerequisites() {
        var selection = new ArrayList<>(List.of(8L, 5L));
        var rows = new ArrayList<>(List.of(evidence(), evidence(5, 120, "BRONZE", 1, 2)));
        var result = evaluate(selection, 2, rows);
        selection.clear();
        rows.clear();
        assertEquals(2, result.expectedCount());
        assertEquals(NOW, result.eligibility().capturedAt());
        assertEquals(
                List.of(5L, 8L),
                result.eligibility().snapshots().stream().map(Snapshot::userId).toList());
        assertEquals(-17, result.eligibility().snapshots().get(1).rating());
        assertEquals("IRON", result.eligibility().snapshots().get(1).tier());
        assertThrows(
                UnsupportedOperationException.class,
                () -> result.eligibility().snapshots().clear());
        assertEquals(
                result,
                evaluate(
                        List.of(5L, 8L), 2, List.of(evidence(5, 120, "BRONZE", 1, 2), evidence())));
    }

    @Test
    void reinvitationMustHaveItsOwnMatchingAcceptedGeneration() {
        var e = evidence(8, -17, "IRON", 2, 5);
        assertEquals(2, evaluate(e).eligibility().snapshots().getFirst().membershipGeneration());
        rejected(audits(e, e.invitation(), evidence().acceptance()));
    }

    @Test
    void missingOrInactiveMembershipCannotBeRepaired() {
        var e = evidence();
        rejected(
                new PlayerEvidence(
                        new Player(8, null, e.player().rank()), 1, e.invitation(), e.acceptance()));
    }

    @ParameterizedTest
    @EnumSource(
            value = Status.class,
            names = {"INVITED", "DECLINED", "CANCELLED", "LEFT", "REMOVED"})
    void onlyActiveMembershipCanBeProposed(Status state) {
        var e = evidence();
        var m = e.player().membership();
        var inactive =
                new Membership(
                        m.id(),
                        m.teamId(),
                        m.userId(),
                        state,
                        m.generation(),
                        m.version(),
                        m.acceptedBy(),
                        m.invitedAt(),
                        m.acceptedAt());
        rejected(
                new PlayerEvidence(
                        new Player(8, inactive, e.player().rank()),
                        1,
                        e.invitation(),
                        e.acceptance()));
    }

    @Test
    void missingExistingRankNeverProducesAZeroRank() {
        var e = evidence();
        rejected(
                new PlayerEvidence(
                        new Player(8, e.player().membership(), null),
                        1,
                        e.invitation(),
                        e.acceptance()));
        assertEquals(-17, e.player().rank().rating());
    }

    @Test
    void positiveButWrongRoutedTournamentTeamOrSportFailsClosed() {
        for (var wrong : List.of(new Scope(99, 2, 3), new Scope(4, 99, 3), new Scope(4, 2, 99)))
            assertEquals(
                    "REGISTRATION_ROUTING_CHANGED",
                    assertThrows(
                                    ConflictException.class,
                                    () ->
                                            RankedRosterCapturePrerequisites.evaluate(
                                                    wrong,
                                                    owner,
                                                    tournament,
                                                    team,
                                                    List.of(8L),
                                                    1,
                                                    List.of(evidence()),
                                                    Set.of(),
                                                    false,
                                                    NOW))
                            .getMessage());
    }

    @Test
    void duplicateCrossTeamAndMismatchedInventoriesCannotPassTheCountCheck() {
        assertThrows(
                ConflictException.class,
                () -> evaluate(List.of(8L, 8L), 2, List.of(evidence(), evidence())));
        assertThrows(
                ConflictException.class,
                () -> evaluate(List.of(8L), 1, List.of(evidence(5, 120, "BRONZE", 1, 2))));
        var e = evidence();
        var m = e.player().membership();
        var wrong = new Membership(m.id(), 99, 8, Status.ACTIVE, 1, 2, 8, INVITED, ACCEPTED);
        rejected(
                new PlayerEvidence(
                        new Player(8, wrong, e.player().rank()),
                        1,
                        e.invitation(),
                        e.acceptance()));
        assertThrows(
                ConflictException.class,
                () ->
                        RankedRosterCapturePrerequisites.evaluate(
                                scope,
                                owner,
                                tournament,
                                team,
                                List.of(8L),
                                1,
                                List.of(e),
                                Set.of(8L),
                                false,
                                NOW));
    }

    @Test
    void missingExtraOrEqualCountWrongUsersCannotPretendComplete() {
        assertThrows(ConflictException.class, () -> evaluate(List.of(8L), 2, List.of(evidence())));
        assertThrows(
                ConflictException.class, () -> evaluate(List.of(8L, 5L), 2, List.of(evidence())));
        assertThrows(
                ConflictException.class,
                () ->
                        evaluate(
                                List.of(8L),
                                1,
                                List.of(evidence(), evidence(5, 120, "BRONZE", 1, 2))));
        assertThrows(
                ConflictException.class,
                () ->
                        evaluate(
                                List.of(8L, 5L),
                                2,
                                List.of(evidence(), evidence(6, 120, "BRONZE", 1, 2))));
    }

    @Test
    void missingInvitationOrAcceptanceAuditNeverCreatesConsent() {
        var e = evidence();
        rejected(audits(e, null, e.acceptance()));
        rejected(audits(e, e.invitation(), null));
    }

    enum Corruption {
        ID,
        MEMBER,
        TEAM,
        USER,
        ACTOR,
        EVENT,
        PREVIOUS_STATUS,
        NEW_STATUS,
        GENERATION,
        PREVIOUS_GENERATION,
        EXPECTED_VERSION,
        VERSION,
        INVITER,
        INVITED_TIME,
        ACCEPTING_USER,
        ACCEPTED_TIME,
        OCCURRED_TIME,
        FUTURE_TIME,
        MICROSECOND,
        OVERFLOW
    }

    @ParameterizedTest
    @EnumSource(Corruption.class)
    void invalidOrStaleAcceptanceAuditIsRejectedBeforeAnyCapture(Corruption invalid) {
        var e = evidence();
        var a = e.acceptance();
        a =
                switch (invalid) {
                    case ID -> change(a, "auditId", 0L);
                    case MEMBER -> change(a, "membershipId", 99L);
                    case TEAM -> change(a, "teamId", 99L);
                    case USER -> change(a, "userId", 99L);
                    case ACTOR -> change(a, "actorUserId", 1L);
                    case EVENT -> change(a, "event", "INVITE");
                    case PREVIOUS_STATUS -> change(a, "previousStatus", Status.LEFT);
                    case NEW_STATUS -> change(a, "newStatus", Status.INVITED);
                    case GENERATION -> change(a, "newGeneration", 2L);
                    case PREVIOUS_GENERATION -> change(a, "previousGeneration", 2L);
                    case EXPECTED_VERSION -> change(a, "expectedVersion", 0L);
                    case VERSION -> change(a, "newVersion", 3L);
                    case INVITER -> change(a, "invitedBy", 99L);
                    case INVITED_TIME -> change(a, "invitedAt", INVITED.plusSeconds(1));
                    case ACCEPTING_USER -> change(a, "acceptedBy", 99L);
                    case ACCEPTED_TIME -> change(a, "acceptedAt", null);
                    case OCCURRED_TIME -> change(a, "occurredAt", ACCEPTED.minusSeconds(1));
                    case FUTURE_TIME -> change(a, "occurredAt", NOW.plusSeconds(1));
                    case MICROSECOND -> change(a, "occurredAt", ACCEPTED.plusNanos(1));
                    case OVERFLOW -> change(a, "expectedVersion", Long.MAX_VALUE);
                };
        rejected(audits(e, e.invitation(), a));
    }

    @Test
    void invalidInvitationAndDuplicateAuditIdentityAreRejected() {
        var e = evidence();
        for (var i :
                List.of(
                        change(e.invitation(), "event", "ACCEPT"),
                        change(e.invitation(), "previousGeneration", 1L),
                        change(e.invitation(), "newStatus", Status.ACTIVE),
                        change(e.invitation(), "acceptedBy", 8L),
                        change(e.invitation(), "occurredAt", INVITED.plusSeconds(1)),
                        change(e.invitation(), "invitedBy", 99L)))
            rejected(audits(e, i, e.acceptance()));
        rejected(
                audits(
                        e,
                        e.invitation(),
                        change(e.acceptance(), "auditId", e.invitation().auditId())));
        rejected(new PlayerEvidence(e.player(), 99, e.invitation(), e.acceptance()));
    }

    @Test
    void ownerNeedsExplicitMembershipAndCannotSubmitAsAnotherOwnerOrClaimAdmin() {
        var e = evidence();
        for (var actor :
                List.of(
                        new Actor(99, true, owner.persistedGrants()),
                        new Actor(1, false, owner.persistedGrants()),
                        new Actor(1, true, Set.of("ROLE_ADMIN"))))
            assertThrows(
                    SecurityException.class,
                    () ->
                            RankedRosterCapturePrerequisites.evaluate(
                                    scope,
                                    actor,
                                    tournament,
                                    team,
                                    List.of(8L),
                                    1,
                                    List.of(e),
                                    Set.of(),
                                    false,
                                    NOW));
        assertEquals(
                List.of(8L),
                evaluate(e).eligibility().snapshots().stream().map(Snapshot::userId).toList());
        assertEquals(1, owner.userId());
    }

    @Test
    void rankedPrerequisitesNeverAuthorizeUnrankedOrAnExistingEntryRetry() {
        var unranked =
                new Tournament(
                        4,
                        3,
                        9,
                        false,
                        tournament.registrationStart(),
                        tournament.registrationEnd(),
                        "ALL_MEMBERS",
                        null,
                        null);
        assertEquals(
                "RANKED_TOURNAMENT_REQUIRED",
                assertThrows(
                                ConflictException.class,
                                () ->
                                        RankedRosterCapturePrerequisites.evaluate(
                                                scope,
                                                owner,
                                                unranked,
                                                team,
                                                List.of(8L),
                                                1,
                                                List.of(evidence()),
                                                Set.of(),
                                                false,
                                                NOW))
                        .getMessage());
        assertEquals(
                "REGISTRATION_ALREADY_EXISTS",
                assertThrows(
                                ConflictException.class,
                                () ->
                                        RankedRosterCapturePrerequisites.evaluate(
                                                scope,
                                                owner,
                                                tournament,
                                                team,
                                                List.of(8L),
                                                1,
                                                List.of(evidence()),
                                                Set.of(),
                                                true,
                                                NOW))
                        .getMessage());
    }
}
