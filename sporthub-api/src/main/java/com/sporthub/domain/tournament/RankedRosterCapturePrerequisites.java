package com.sporthub.domain.tournament;

import com.sporthub.domain.team.TeamMembershipPolicy.Status;
import com.sporthub.exception.ConflictException;
import java.time.Instant;
import java.util.*;
import static com.sporthub.domain.tournament.TournamentRegistrationEligibility.*;

/** Pure fresh-capture prerequisites, NOT a registration writer, FROZEN proof or durable receipt.
 * Inputs must come from a future trusted adapter under the owning Sport-first transaction.
 * Audit row fields cannot prove that an authenticated writer produced those rows. This check
 * only compares their identities/transitions with the locked membership and Rank inventory.
 * It defines no registration command encoding, lifecycle/capacity rule or accepted retry policy.
 * No Spring/JPA/clock/DB dependency; no wiring into the blocked controller or roster gateway.
 */
public final class RankedRosterCapturePrerequisites {
    private RankedRosterCapturePrerequisites() {}

    /** Server-routed identities to revalidate against the locked facts, not a new HTTP command. */
    public record Scope(long tournamentId, long teamId, long sportId) {}

    /** Projection of existing V11 typed membership audit columns; not client-supplied authority.
     * Command encoding/fingerprint verification belongs to the trusted membership adapter.
     */
    public record MembershipAudit(long auditId, long membershipId, long teamId, long userId,
            long actorUserId, String event, Status previousStatus, Status newStatus,
            long previousGeneration, long newGeneration, long expectedVersion, long newVersion,
            long invitedBy, Instant invitedAt, Long acceptedBy, Instant acceptedAt, Instant occurredAt) {}
    public record PlayerEvidence(Player player, long currentInvitedBy, MembershipAudit invitation, MembershipAudit acceptance) {}
    /** Only proposed snapshot values and count, never entry/audit IDs or a FROZEN success flag. */
    public record CapturePrerequisites(int expectedCount, SubmissionEligibility eligibility) {}

    /** Validate the exact submitted selection, not every current member of the Team.
     * ALL_MEMBERS means every submitted player meets rating bounds, not auto-enrol all members.
     * declaredCount is the intended header count, not a DB count or finalized HTTP field.
     * Existing accepted registrations must resolve at an as-yet-unapproved receipt boundary;
     * this fresh-only method deliberately rejects them, rather than recapturing current Elo.
     */
    public static CapturePrerequisites evaluate(Scope requested, Actor actor, Tournament tournament, Team team,
            List<Long> submittedUserIds, int declaredCount, List<PlayerEvidence> lockedEvidence,
            Set<Long> reservedTournamentUsers, boolean entryAlreadyExists, Instant capturedAt) {
        require(requested != null && requested.tournamentId() > 0 && requested.teamId() > 0 && requested.sportId() > 0
                && tournament != null && team != null && requested.tournamentId() == tournament.id()
                && requested.teamId() == team.id() && requested.sportId() == tournament.sportId()
                && requested.sportId() == team.sportId(), "REGISTRATION_ROUTING_CHANGED");
        require(submittedUserIds != null && !submittedUserIds.isEmpty() && declaredCount > 0
                && declaredCount == submittedUserIds.size() && lockedEvidence != null
                && lockedEvidence.size() == declaredCount, "COMPLETE_SUBMITTED_INVENTORY_REQUIRED");
        var selected = new HashSet<Long>();
        for (Long id : submittedUserIds)
            require(id != null && id > 0 && selected.add(id), "DUPLICATE_OR_INVALID_SELECTION");
        var loaded = new HashSet<Long>();
        var players = new ArrayList<Player>();
        for (PlayerEvidence evidence : lockedEvidence) {
            require(evidence != null && evidence.player() != null
                    && selected.contains(evidence.player().userId()) && loaded.add(evidence.player().userId()),
                    "SUBMITTED_INVENTORY_MISMATCH");
            players.add(evidence.player());
        }
        require(loaded.equals(selected), "SUBMITTED_INVENTORY_MISMATCH");
        // Reuse approved scope/auth/ranked/Rank/tier/date/reservation rules, without new policies.
        var eligible = submission(actor, tournament, team, players, reservedTournamentUsers,
                entryAlreadyExists, capturedAt);
        var auditIds = new HashSet<Long>();
        for (PlayerEvidence evidence : lockedEvidence) consent(evidence, capturedAt, auditIds);
        return new CapturePrerequisites(declaredCount, eligible);
    }

    /** Reusable consent-only proof for V2 approval, including unranked players; no actor/grant claim. */
    public static void requireConsent(PlayerEvidence evidence, Instant capturedAt) {
        require(evidence != null && evidence.player() != null && evidence.player().membership() != null
            && evidence.player().membership().status() == Status.ACTIVE, "ACTIVE_MEMBERSHIP_REQUIRED");
        consent(evidence, capturedAt, new HashSet<>());
    }

    private static void consent(PlayerEvidence evidence, Instant capturedAt, Set<Long> auditIds) {
        Membership member = evidence.player().membership(); // Required by submission() above.
        MembershipAudit invite = evidence.invitation(), accept = evidence.acceptance();
        require(invite != null && accept != null, "ACCEPTED_INVITATION_AUDITS_REQUIRED");
        for (MembershipAudit row : List.of(invite, accept)) {
            require(row.auditId() > 0 && auditIds.add(row.auditId())
                    && row.membershipId() == member.id() && row.teamId() == member.teamId()
                    && row.userId() == member.userId() && row.actorUserId() > 0,
                    "MEMBERSHIP_AUDIT_SCOPE_MISMATCH");
            require(row.expectedVersion() >= 0 && row.expectedVersion() < Long.MAX_VALUE
                    && row.newVersion() == row.expectedVersion() + 1
                    && row.newGeneration() == member.generation(), "STALE_MEMBERSHIP_AUDIT");
            require(micros(row.invitedAt()) && micros(row.occurredAt())
                    && row.invitedAt().equals(member.invitedAt())
                    && !row.occurredAt().isBefore(row.invitedAt()) && !row.occurredAt().isAfter(capturedAt),
                    "INVALID_MEMBERSHIP_AUDIT_TIME");
        }
        require(invite.newStatus() == Status.INVITED && invite.actorUserId() == invite.invitedBy()
                && invite.invitedBy() == evidence.currentInvitedBy()
                && invite.acceptedBy() == null && invite.acceptedAt() == null
                && invite.occurredAt().equals(invite.invitedAt()), "INVALID_INVITATION_AUDIT");
        boolean first = "INVITE".equals(invite.event()) && invite.previousStatus() == null
                && invite.previousGeneration() == 0 && invite.newGeneration() == 1 && invite.expectedVersion() == 0;
        boolean reinvite = "REINVITE".equals(invite.event()) && terminal(invite.previousStatus())
                && invite.previousGeneration() > 0 && invite.previousGeneration() < Long.MAX_VALUE
                && invite.newGeneration() == invite.previousGeneration() + 1
                && invite.expectedVersion() > 0 && invite.expectedVersion() >= invite.previousGeneration();
        require(first || reinvite, "INVALID_INVITATION_AUDIT");
        require("ACCEPT".equals(accept.event()) && accept.previousStatus() == Status.INVITED
                && accept.newStatus() == Status.ACTIVE && accept.actorUserId() == member.userId()
                && accept.previousGeneration() == member.generation()
                && accept.expectedVersion() == invite.newVersion() && accept.newVersion() == member.version()
                && accept.invitedBy() == invite.invitedBy()
                && Objects.equals(accept.acceptedBy(), member.acceptedBy())
                && Objects.equals(accept.acceptedAt(), member.acceptedAt())
                && accept.occurredAt().equals(member.acceptedAt())
                && !accept.occurredAt().isBefore(invite.occurredAt()), "STALE_OR_INVALID_ACCEPTANCE_AUDIT");
    }
    private static boolean terminal(Status status) {
        return status == Status.DECLINED || status == Status.CANCELLED || status == Status.LEFT || status == Status.REMOVED;
    }
    private static boolean micros(Instant value) { return value != null && value.getNano() % 1000 == 0; }
    private static void require(boolean condition, String message) {
        if (!condition) throw new ConflictException(message);
    }
}
