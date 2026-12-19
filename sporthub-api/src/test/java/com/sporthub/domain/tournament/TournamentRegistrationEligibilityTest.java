package com.sporthub.domain.tournament;

import static com.sporthub.domain.tournament.TournamentRegistrationEligibility.*;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.*;
import com.sporthub.constant.Permissions;
import com.sporthub.domain.team.TeamMembershipPolicy.Status;
import com.sporthub.dto.request.TournamentRegistrationRequests.*;
import com.sporthub.exception.ConflictException;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class TournamentRegistrationEligibilityTest {
    private static final Instant NOW = Instant.parse("2026-11-28T08:00:00.123456Z");
    private final Actor owner = new Actor(1, true, Set.of(Permissions.REGISTER_TOURNAMENT));
    private final Actor organizer = new Actor(9, true, Set.of(Permissions.MANAGE_TOURNAMENTS));
    private final Team team = new Team(2, 3, 1, true);
    private final Tournament tournament =
            tournament(
                    true,
                    "ALL_MEMBERS",
                    null,
                    null,
                    LocalDate.of(2026, 11, 28),
                    LocalDate.of(2026, 11, 28));

    private Tournament tournament(
            boolean ranked, String rule, Integer min, Integer max, LocalDate start, LocalDate end) {
        return new Tournament(4, 3, 9, ranked, start, end, rule, min, max);
    }

    private Player player(long user, int rating, String tier) {
        return new Player(
                user,
                new Membership(
                        100 + user,
                        2,
                        user,
                        Status.ACTIVE,
                        1,
                        1,
                        user,
                        Instant.parse("2026-11-27T00:00:00Z"),
                        Instant.parse("2026-11-27T01:00:00Z")),
                new Rank(200 + user, user, 3, rating, tier));
    }

    private SubmissionEligibility submit(
            Actor actor, Tournament t, List<Player> players, Set<Long> reserved, Instant time) {
        return submission(actor, t, team, players, reserved, false, time);
    }

    private FrozenCapture frozen(List<Snapshot> rows, String state, int count) {
        return new FrozenCapture(7, 4, 2, 3, 1, NOW, NOW, state, count, rows);
    }

    private List<Snapshot> rows() {
        return submit(owner, tournament, List.of(player(8, -17, "IRON")), Set.of(), NOW)
                .snapshots();
    }

    private Entry entry(String status, Long version) {
        return new Entry(7, 4, 2, status, version);
    }

    @Test
    void capturesSignedRatingsAndGenerationsInDeterministicImmutableOrder() {
        var result =
                submit(
                        owner,
                        tournament,
                        List.of(player(8, -17, "IRON"), player(5, 120, "BRONZE")),
                        Set.of(),
                        NOW);
        assertEquals(List.of(5L, 8L), result.snapshots().stream().map(Snapshot::userId).toList());
        assertEquals(-17, result.snapshots().get(1).rating());
        assertEquals("IRON", result.snapshots().get(1).tier());
        assertEquals(108, result.snapshots().get(1).membershipId());
        assertEquals(1, result.snapshots().get(1).membershipGeneration());
        assertEquals(NOW, result.capturedAt());
        assertThrows(UnsupportedOperationException.class, () -> result.snapshots().clear());
    }

    @Test
    void submissionRequiresCurrentOwnerActiveAccountAndExactPersistedGrant() {
        for (Actor denied :
                List.of(
                        new Actor(1, true, Set.of("ROLE_ADMIN")),
                        new Actor(99, true, owner.persistedGrants()),
                        new Actor(1, false, owner.persistedGrants())))
            assertThrows(
                    SecurityException.class,
                    () -> submit(denied, tournament, List.of(player(8, 0, "IRON")), Set.of(), NOW));
        assertThrows(
                ConflictException.class,
                () ->
                        submission(
                                owner,
                                tournament,
                                new Team(2, 3, 1, false),
                                List.of(player(8, 0, "IRON")),
                                Set.of(),
                                false,
                                NOW));
    }

    @Test
    void ownerIsNotImplicitMemberAndMissingRankIsNeverInvented() {
        assertThrows(
                ConflictException.class,
                () -> submit(owner, tournament, List.of(new Player(1, null, null)), Set.of(), NOW));
        var p = player(8, 0, "IRON");
        assertThrows(
                ConflictException.class,
                () ->
                        submit(
                                owner,
                                tournament,
                                List.of(new Player(8, p.membership(), null)),
                                Set.of(),
                                NOW));
    }

    @Test
    void registrationWindowUsesUtcHalfOpenInclusiveEndDateAndMicroseconds() {
        Instant start = Instant.parse("2026-11-28T00:00:00Z"),
                end = Instant.parse("2026-11-29T00:00:00Z");
        for (Instant valid : List.of(start, end.minusNanos(1000)))
            assertEquals(
                    valid,
                    submit(owner, tournament, List.of(player(8, 0, "IRON")), Set.of(), valid)
                            .capturedAt());
        for (Instant invalid : List.of(start.minusNanos(1000), end))
            assertThrows(
                    ConflictException.class,
                    () ->
                            submit(
                                    owner,
                                    tournament,
                                    List.of(player(8, 0, "IRON")),
                                    Set.of(),
                                    invalid));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        submit(
                                owner,
                                tournament,
                                List.of(player(8, 0, "IRON")),
                                Set.of(),
                                NOW.plusNanos(1)));
    }

    @Test
    void missingReversedAndOverflowingRegistrationDatesFailClosed() {
        for (Tournament invalid :
                List.of(
                        tournament(
                                true, "ALL_MEMBERS", null, null, null, LocalDate.of(2026, 11, 28)),
                        tournament(
                                true,
                                "ALL_MEMBERS",
                                null,
                                null,
                                LocalDate.of(2026, 12, 2),
                                LocalDate.of(2026, 12, 1)),
                        tournament(true, "ALL_MEMBERS", null, null, LocalDate.MAX, LocalDate.MAX)))
            assertThrows(
                    ConflictException.class,
                    () -> submit(owner, invalid, List.of(player(8, 0, "IRON")), Set.of(), NOW));
    }

    @Test
    void allMembersMustIndividuallyMeetInclusiveRatingBounds() {
        var bounds =
                tournament(
                        true,
                        "ALL_MEMBERS",
                        -17,
                        120,
                        tournament.registrationStart(),
                        tournament.registrationEnd());
        assertEquals(
                2,
                submit(
                                owner,
                                bounds,
                                List.of(player(8, -17, "IRON"), player(5, 120, "BRONZE")),
                                Set.of(),
                                NOW)
                        .snapshots()
                        .size());
        assertThrows(
                ConflictException.class,
                () ->
                        submit(
                                owner,
                                bounds,
                                List.of(player(8, -18, "IRON"), player(5, 120, "BRONZE")),
                                Set.of(),
                                NOW));
        for (Tournament invalid :
                List.of(
                        tournament(
                                false,
                                "ALL_MEMBERS",
                                null,
                                null,
                                bounds.registrationStart(),
                                bounds.registrationEnd()),
                        tournament(
                                true,
                                "AVERAGE",
                                null,
                                null,
                                bounds.registrationStart(),
                                bounds.registrationEnd()),
                        tournament(
                                true,
                                "ALL_MEMBERS",
                                100,
                                -1,
                                bounds.registrationStart(),
                                bounds.registrationEnd())))
            assertThrows(
                    ConflictException.class,
                    () -> submit(owner, invalid, List.of(player(8, 0, "IRON")), Set.of(), NOW));
    }

    @Test
    void duplicatesAndPermanentTournamentReservationsRejectWithoutRepair() {
        var p = player(8, 0, "IRON");
        assertThrows(
                ConflictException.class,
                () -> submit(owner, tournament, List.of(p, p), Set.of(), NOW));
        assertThrows(
                ConflictException.class,
                () -> submit(owner, tournament, List.of(p), Set.of(8L), NOW));
        assertThrows(
                ConflictException.class,
                () -> submission(owner, tournament, team, List.of(p), Set.of(), true, NOW));
    }

    @Test
    void membershipAndRankScopeCorruptionIsRejected() {
        var p = player(8, 0, "IRON");
        for (Player invalid :
                List.of(
                        new Player(
                                8,
                                new Membership(108, 99, 8, Status.ACTIVE, 1, 1, 8, NOW, NOW),
                                p.rank()),
                        new Player(
                                8,
                                new Membership(108, 2, 8, Status.INVITED, 1, 1, 8, NOW, NOW),
                                p.rank()),
                        new Player(
                                8,
                                new Membership(108, 2, 8, Status.ACTIVE, 0, 1, 8, NOW, NOW),
                                p.rank()),
                        new Player(
                                8,
                                new Membership(108, 2, 8, Status.ACTIVE, 1, 1, 99, NOW, NOW),
                                p.rank()),
                        new Player(8, p.membership(), new Rank(208, 8, 99, 0, "IRON")),
                        new Player(8, p.membership(), new Rank(208, 8, 3, -17, "BRONZE"))))
            assertThrows(
                    ConflictException.class,
                    () -> submit(owner, tournament, List.of(invalid), Set.of(), NOW));
    }

    @Test
    void approvalUsesFrozenHistoryWithoutRecapturingCurrentRanksOrMemberships() {
        var snapshot = frozen(rows(), "FROZEN", 1);
        var result = approval(organizer, tournament, team, entry("PENDING", 1L), snapshot, 1);
        assertEquals(new ApprovalEligibility(7, 1, 2), result);
        assertEquals(-17, snapshot.snapshots().getFirst().rating());
        assertEquals(1, snapshot.snapshots().getFirst().membershipGeneration());
    }

    @Test
    void approvalRequiresCreatorAndPersistedManageGrantWithoutAdminFallback() {
        for (Actor denied :
                List.of(
                        new Actor(9, true, Set.of("ROLE_ADMIN")),
                        new Actor(1, true, organizer.persistedGrants()),
                        new Actor(9, false, organizer.persistedGrants())))
            assertThrows(
                    SecurityException.class,
                    () ->
                            approval(
                                    denied,
                                    tournament,
                                    team,
                                    entry("PENDING", 1L),
                                    frozen(rows(), "FROZEN", 1),
                                    1));
    }

    @Test
    void legacyPartialWrongScopeAndDuplicateFrozenRowsCannotPassApproval() {
        var rows = rows();
        for (FrozenCapture invalid :
                List.of(
                        frozen(rows, "CAPTURING", 1),
                        frozen(rows, "FROZEN", 2),
                        frozen(List.of(rows.getFirst(), rows.getFirst()), "FROZEN", 2),
                        new FrozenCapture(99, 4, 2, 3, 1, NOW, NOW, "FROZEN", 1, rows)))
            assertThrows(
                    ConflictException.class,
                    () -> approval(organizer, tournament, team, entry("PENDING", 1L), invalid, 1));
        assertThrows(
                ConflictException.class,
                () -> approval(organizer, tournament, team, entry("PENDING", 1L), null, 1));
    }

    @Test
    void staleAlreadyApprovedLegacyAndOverflowVersionsNeverProduceFreshApproval() {
        for (Entry invalid :
                List.of(
                        entry("APPROVED", 2L),
                        entry("PENDING", null),
                        entry("PENDING", 0L),
                        entry("PENDING", 2L)))
            assertThrows(
                    ConflictException.class,
                    () ->
                            approval(
                                    organizer,
                                    tournament,
                                    team,
                                    invalid,
                                    frozen(rows(), "FROZEN", 1),
                                    1));
        assertThrows(
                ConflictException.class,
                () ->
                        approval(
                                organizer,
                                tournament,
                                team,
                                entry("PENDING", Long.MAX_VALUE),
                                frozen(rows(), "FROZEN", 1),
                                Long.MAX_VALUE));
    }

    @Test
    void transportListsAreImmutableAndDoNotAcceptActorRatingsOrUnknownFields() throws Exception {
        var ids = new ArrayList<>(List.of(8L, 5L));
        var request = new Submit(2L, ids);
        ids.clear();
        assertEquals(List.of(8L, 5L), request.memberUserIds());
        assertThrows(UnsupportedOperationException.class, () -> request.memberUserIds().clear());
        assertThrows(IllegalArgumentException.class, () -> new Submit(2L, List.of(8L, 8L)));
        assertThrows(IllegalArgumentException.class, () -> new Approve(Long.MAX_VALUE));
        var json = new ObjectMapper().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        for (String field : List.of("actorUserId", "rating", "tier", "ownerUserId", "permissions"))
            assertThrows(
                    JsonProcessingException.class,
                    () ->
                            json.readValue(
                                    "{\"teamId\":2,\"memberUserIds\":[8],\"" + field + "\":1}",
                                    Submit.class));
        assertEquals(new Approve(1L), json.readValue("{\"expectedVersion\":1}", Approve.class));
    }
}
