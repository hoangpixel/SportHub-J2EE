package com.sporthubrank.persistence;

import com.sporthub.entity.Team;
import com.sporthub.entity.Tournament;
import com.sporthub.exception.ConflictException;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;

public final class JpaRankedFrozenRosterReader {
    public record Request(long entryId, long tournamentId, long teamId, long sportId) {
        public Request {
            if (entryId <= 0 || tournamentId <= 0 || teamId <= 0 || sportId <= 0)
                throw new IllegalArgumentException("POSITIVE_ROSTER_SCOPE_REQUIRED");
        }
    }

    public record Member(
            long userId,
            long membershipId,
            long invitationGeneration,
            int ratingPointsSnapshot,
            String rankTierSnapshot) {}

    public record FrozenRoster(
            long entryId,
            long tournamentId,
            long teamId,
            long sportId,
            long registrationVersion,
            long submittedBy,
            long approvedBy,
            Instant capturedAt,
            String captureFingerprint,
            List<Member> members) {
        public FrozenRoster {
            members = List.copyOf(members);
        }

        public List<Long> userIds() {
            return members.stream().map(Member::userId).toList();
        }
    }

    private final EntityManager em;
    private final RankedRegistrationEvidence evidence;

    public JpaRankedFrozenRosterReader(EntityManager em) {
        this.em = Objects.requireNonNull(em);
        this.evidence = new RankedRegistrationEvidence(em);
    }

    public FrozenRoster read(JpaSportTransactionRunner.Scope scope, Request expected) {
        Objects.requireNonNull(scope);
        Objects.requireNonNull(expected);
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !em.isJoinedToTransaction())
            throw new IllegalStateException("Owning Sport transaction required");
        var sport = scope.sport();
        if (!em.contains(sport) || em.getLockMode(sport) != LockModeType.PESSIMISTIC_WRITE)
            throw new IllegalStateException(
                    "Same EntityManager and existing Sport write lock required");
        require(sport.getId() != null && sport.getId() == expected.sportId());
        var tournament =
                em.find(Tournament.class, expected.tournamentId(), LockModeType.PESSIMISTIC_WRITE);
        var team = em.find(Team.class, expected.teamId(), LockModeType.PESSIMISTIC_WRITE);
        require(tournament != null && team != null);
        em.refresh(tournament, LockModeType.PESSIMISTIC_WRITE);
        em.refresh(team, LockModeType.PESSIMISTIC_WRITE);
        require(
                Objects.equals(tournament.getId(), expected.tournamentId())
                        && Objects.equals(team.getId(), expected.teamId())
                        && tournament.getSport() != null
                        && team.getSport() != null
                        && Objects.equals(tournament.getSport().getId(), expected.sportId())
                        && Objects.equals(team.getSport().getId(), expected.sportId())
                        && Boolean.TRUE.equals(tournament.getRanked()));
        var entry =
                em.find(
                        RankedRegistrationEntryEntity.class,
                        expected.entryId(),
                        LockModeType.PESSIMISTIC_WRITE);
        require(entry != null);
        em.refresh(entry, LockModeType.PESSIMISTIC_WRITE);
        require(
                Objects.equals(entry.getId(), expected.entryId())
                        && entry.getTournamentId() == expected.tournamentId()
                        && entry.getTeamId() == expected.teamId()
                        && "APPROVED".equals(entry.getRegistrationStatus())
                        && Objects.equals(entry.getRegistrationVersion(), 2L));
        var capture = evidence.readCapture(entry, expected.sportId());
        require(capture.approval() != null);
        var h = capture.header();
        return new FrozenRoster(
                expected.entryId(),
                expected.tournamentId(),
                expected.teamId(),
                expected.sportId(),
                2,
                h.getSubmittedBy(),
                capture.approval().getActorId(),
                h.getSubmittedAt(),
                RankedRegistrationEvidence.captureFingerprint(capture),
                capture.members().stream()
                        .map(
                                m ->
                                        new Member(
                                                m.user(),
                                                m.membership(),
                                                m.generation(),
                                                m.rating(),
                                                m.tier()))
                        .toList());
    }

    private static void require(boolean ok) {
        if (!ok) throw new ConflictException("RANKED_FROZEN_ROSTER_UNVERIFIED");
    }
}
