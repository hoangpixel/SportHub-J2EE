package com.sporthubrank.persistence;

import com.sporthub.domain.team.TeamMembershipPolicy.Operation;
import com.sporthub.domain.tournament.RankedRosterCapturePrerequisites;
import com.sporthub.domain.tournament.RankedRosterCapturePrerequisites.*;
import com.sporthub.domain.tournament.TournamentRegistrationEligibility.*;
import com.sporthub.exception.ConflictException;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.*;

final class WorkflowMembershipProof {
    private WorkflowMembershipProof() {}

    static void verify(EntityManager em, TeamMembershipEntity member, Instant now) {
        member.snapshot();
        var rows =
                em.createQuery(
                                "select a from TeamMembershipAuditEntity a where a.teamMemberId=:id and (a.newVersion=:v or a.newVersion=:previous) order by a.newVersion",
                                TeamMembershipAuditEntity.class)
                        .setParameter("id", member.getId())
                        .setParameter("v", member.getVersion())
                        .setParameter("previous", member.getVersion() - 1)
                        .getResultList();
        if (rows.size() != 2) throw new ConflictException("TRUSTED_MEMBERSHIP_AUDITS_REQUIRED");
        verifyDigests(rows);
        var m =
                new Membership(
                        member.getId(),
                        member.getTeamId(),
                        member.getUserId(),
                        member.getStatus(),
                        member.getInvitationGeneration(),
                        member.getVersion(),
                        member.getAcceptedByUserId() == null ? 0 : member.getAcceptedByUserId(),
                        member.getInvitedAt(),
                        member.getAcceptedAt());
        RankedRosterCapturePrerequisites.requireConsent(
                new PlayerEvidence(
                        new Player(member.getUserId(), m, null),
                        member.getInvitedByUserId(),
                        project(rows.get(0)),
                        project(rows.get(1))),
                now);
    }

    static void historical(
            EntityManager em,
            long member,
            long team,
            long user,
            long generation,
            Instant approvedAt) {
        var rows =
                em.createQuery(
                                "select a from TeamMembershipAuditEntity a where a.teamMemberId=:id and a.newGeneration=:generation and a.event in ('INVITE','REINVITE','ACCEPT') order by a.newVersion",
                                TeamMembershipAuditEntity.class)
                        .setParameter("id", member)
                        .setParameter("generation", generation)
                        .getResultList();
        if (rows.size() != 2) throw new ConflictException("HISTORICAL_CONSENT_AUDITS_REQUIRED");
        verifyDigests(rows);
        var accepted = rows.getLast();
        if (accepted.getTeamId() != team
                || accepted.getSubjectUserId() != user
                || accepted.getTeamMemberId() != member)
            throw new ConflictException("HISTORICAL_MEMBERSHIP_SCOPE_MISMATCH");
        var m =
                new Membership(
                        member,
                        team,
                        user,
                        accepted.getNewStatus(),
                        generation,
                        accepted.getNewVersion(),
                        accepted.getAcceptedByUserId() == null ? 0 : accepted.getAcceptedByUserId(),
                        accepted.getInvitedAt(),
                        accepted.getAcceptedAt());
        RankedRosterCapturePrerequisites.requireConsent(
                new PlayerEvidence(
                        new Player(user, m, null),
                        accepted.getInvitedByUserId(),
                        project(rows.getFirst()),
                        project(accepted)),
                approvedAt);
    }

    private static void verifyDigests(List<TeamMembershipAuditEntity> rows) {
        for (var a : rows) {
            if (a.getCommandId() == null
                    || !a.getCommandId()
                            .matches(
                                    "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
                throw new ConflictException("INVALID_MEMBERSHIP_COMMAND");
            Operation op =
                    switch (a.getEvent()) {
                        case "INVITE", "REINVITE" -> Operation.INVITE;
                        case "ACCEPT" -> Operation.ACCEPT;
                        default -> throw new ConflictException("INVALID_MEMBERSHIP_COMMAND");
                    };
            var command =
                    new JpaTeamMembershipWriter.Command(
                            a.getCommandId(),
                            op,
                            a.getTeamId(),
                            a.getSubjectUserId(),
                            a.getPreviousGeneration(),
                            a.getExpectedVersion(),
                            a.getReason());
            if (!JpaTeamMembershipWriter.fingerprint(command, a.getActorUserId())
                    .equals(a.getCommandFingerprint()))
                throw new ConflictException("INVALID_MEMBERSHIP_DIGEST");
        }
    }

    static MembershipAudit project(TeamMembershipAuditEntity a) {
        return new MembershipAudit(
                a.getId(),
                a.getTeamMemberId(),
                a.getTeamId(),
                a.getSubjectUserId(),
                a.getActorUserId(),
                a.getEvent(),
                a.getPreviousStatus(),
                a.getNewStatus(),
                a.getPreviousGeneration(),
                a.getNewGeneration(),
                a.getExpectedVersion(),
                a.getNewVersion(),
                a.getInvitedByUserId(),
                a.getInvitedAt(),
                a.getAcceptedByUserId(),
                a.getAcceptedAt(),
                a.getOccurredAt());
    }
}
