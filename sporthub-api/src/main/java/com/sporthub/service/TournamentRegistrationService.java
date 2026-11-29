package com.sporthub.service;

import com.sporthub.dto.request.RegisterTournamentRequest;
import com.sporthub.dto.request.ReviewRegistrationRequest;
import com.sporthub.entity.*;
import com.sporthub.enums.SportStatus;
import com.sporthub.enums.TeamMemberRole;
import com.sporthub.enums.UserStatus;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.registration.*;
import com.sporthub.repository.*;
import com.sporthub.security.AuthHelper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class TournamentRegistrationService implements ApprovedTournamentRosterReader {
    private final TournamentRepository tournaments;
    private final TournamentTeamRepository registrations;
    private final TeamRepository teams;
    private final TeamMemberRepository members;
    private final AuthHelper auth;
    private final ObjectProvider<TournamentRegistrationPolicy> tournamentPolicies;
    private final ObjectProvider<RankSnapshotProvider> rankProviders;

    public record Options(Long tournamentId, String tournamentName, TournamentRegistrationPolicy.Rules rules) { }

    @Transactional(readOnly = true)
    public Options options(Long tournamentId) {
        Tournament tournament = findTournament(tournamentId);
        ranks();
        return new Options(tournamentId, tournament.getName(), validRules(policy(), tournament));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RegistrationResponse register(Long tournamentId, RegisterTournamentRequest request) {
        List<Long> userIds = request.rosterUserIds();
        if (request.teamId() == null || userIds == null || userIds.isEmpty() || userIds.size() > 100
                || userIds.stream().anyMatch(id -> id == null || id <= 0)
                || new HashSet<>(userIds).size() != userIds.size()) {
            throw new IllegalArgumentException("Roster must contain distinct, valid member IDs (maximum 100)");
        }
        Long userId = auth.getCurrentUserId();
        Tournament tournament = tournaments.lockForRegistration(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
        Team team = teams.lockForRegistration(request.teamId())
                .orElseThrow(() -> new ResourceNotFoundException("Team not found"));
        List<TeamMember> membership = members.lockRoster(team.getId());
        TeamMember captain = membership.stream()
                .filter(member -> member.getUser().getId().equals(userId)
                        && member.getRole() == TeamMemberRole.CAPTAIN)
                .findFirst().orElseThrow(() -> new ForbiddenException("Only this team's captain may register"));
        if (captain.getUser().getStatus() != UserStatus.ACTIVE || !"ACTIVE".equals(team.getStatus())
                || team.getSport().getStatus() != SportStatus.ACTIVE) {
            throw new ConflictException("Captain, team and sport must be active");
        }
        if (!team.getSport().getId().equals(tournament.getSport().getId())) {
            throw new ConflictException("Team sport does not match tournament");
        }
        if (registrations.existsByTournament_IdAndTeam_Id(tournamentId, team.getId())) {
            throw new ConflictException("Team already registered; rejected registrations cannot be resubmitted without a policy");
        }
        Map<Long, User> teamUsers = membership.stream().map(TeamMember::getUser)
                .collect(Collectors.toMap(User::getId, Function.identity()));
        for (Long memberId : userIds) {
            User member = teamUsers.get(memberId);
            if (member == null || member.getStatus() != UserStatus.ACTIVE) {
                throw new ConflictException("Every roster member must be an active member of this team");
            }
        }
        TournamentRegistrationPolicy policy = policy();
        TournamentRegistrationPolicy.Rules rules = validRules(policy, tournament);
        if (userIds.size() < rules.minPlayers() || userIds.size() > rules.maxPlayers()) {
            throw new ConflictException("Roster size is outside tournament policy limits");
        }
        List<RankSnapshotProvider.MemberRank> snapshots = validRanks(ranks().snapshot(rules.sportId(), List.copyOf(userIds)), userIds);
        policy.validateSubmission(tournament, List.copyOf(snapshots), counts(tournamentId));

        TournamentTeam registration = new TournamentTeam();
        registration.setTournament(tournament);
        registration.setTeam(team);
        registration.setSubmittedBy(captain.getUser());
        registration.setTeamNameSnapshot(team.getName());
        registration.setRegistrationPolicyVersion(rules.version());
        registration.setRosterLockedAt(Instant.now().truncatedTo(ChronoUnit.MICROS));
        registration.setRegistrationStatus("PENDING");
        Map<Long, RankSnapshotProvider.MemberRank> byUser = snapshots.stream()
                .collect(Collectors.toMap(RankSnapshotProvider.MemberRank::userId, Function.identity()));
        for (Long memberId : userIds) {
            RankSnapshotProvider.MemberRank rank = byUser.get(memberId);
            TournamentTeamMember snapshot = new TournamentTeamMember();
            snapshot.setRegistration(registration);
            snapshot.setUser(teamUsers.get(memberId));
            snapshot.setUsernameSnapshot(teamUsers.get(memberId).getUsername());
            snapshot.setRatingPointsSnapshot(rank.ratingPoints());
            snapshot.setRankCodeSnapshot(rank.rankCode());
            snapshot.setRankVersionSnapshot(rank.version());
            snapshot.setRankCalculatedAt(rank.calculatedAt().truncatedTo(ChronoUnit.MICROS));
            registration.getRoster().add(snapshot);
        }
        return response(registrations.saveAndFlush(registration));
    }

    @Transactional(readOnly = true)
    public List<RegistrationResponse> mine() {
        return registrations.findSubmittedBy(auth.getCurrentUserId()).stream().map(this::response).toList();
    }

    @Transactional(readOnly = true)
    public List<RegistrationResponse> reviewQueue(Long tournamentId) {
        requireReviewer(policy(), findTournament(tournamentId));
        return registrations.findByTournament_IdOrderByIdAsc(tournamentId).stream().map(this::response).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<RegistrationResponse> approvedForTournament(Long tournamentId) {
        requireReviewer(policy(), findTournament(tournamentId));
        return registrations.findByTournament_IdAndRegistrationStatusOrderByIdAsc(tournamentId, "APPROVED")
                .stream().filter(this::hasSnapshot).map(this::response).toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RegistrationResponse decide(Long tournamentId, Long registrationId, ReviewRegistrationRequest request) {
        Tournament tournament = tournaments.lockForRegistration(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
        TournamentRegistrationPolicy policy = policy();
        Long reviewerId = requireReviewer(policy, tournament);
        TournamentTeam registration = registrations.findById(registrationId)
                .filter(item -> item.getTournament().getId().equals(tournamentId))
                .orElseThrow(() -> new ResourceNotFoundException("Registration not found in this tournament"));
        if (!"PENDING".equals(registration.getRegistrationStatus())) {
            throw new ConflictException("Only PENDING registrations may be reviewed");
        }
        if (request.decision() == null) throw new IllegalArgumentException("Decision is required");
        String reason = request.reason() == null ? null : request.reason().trim();
        if (reason != null && reason.length() > 500) throw new IllegalArgumentException("Decision reason exceeds 500 characters");
        if (request.decision() == ReviewRegistrationRequest.Decision.APPROVED) {
            if (!hasSnapshot(registration)) throw new ConflictException("Legacy registration has no valid locked roster; cannot approve");
            policy.validateApproval(tournament, registration, counts(tournamentId));
        }
        registration.setRegistrationStatus(request.decision().name());
        registration.setReviewedBy(reviewerId);
        registration.setReviewedAt(Instant.now().truncatedTo(ChronoUnit.MICROS));
        registration.setDecisionReason(reason);
        return response(registrations.saveAndFlush(registration));
    }

    private boolean hasSnapshot(TournamentTeam registration) {
        return registration.getRosterLockedAt() != null && registration.getRegistrationPolicyVersion() != null
                && registration.getTeamNameSnapshot() != null && !registration.getRoster().isEmpty();
    }

    private Long requireReviewer(TournamentRegistrationPolicy policy, Tournament tournament) {
        Long reviewerId = auth.getCurrentUserId();
        if (!policy.mayReview(tournament, reviewerId)) throw new ForbiddenException("No review permission for this tournament");
        return reviewerId;
    }

    private Tournament findTournament(Long id) {
        return tournaments.findById(id).orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
    }

    private TournamentRegistrationPolicy.Counts counts(Long id) {
        return new TournamentRegistrationPolicy.Counts(
                registrations.countByTournament_IdAndRegistrationStatus(id, "PENDING"),
                registrations.countByTournament_IdAndRegistrationStatus(id, "APPROVED"));
    }

    private TournamentRegistrationPolicy policy() {
        TournamentRegistrationPolicy provider = tournamentPolicies.getIfAvailable();
        if (provider == null) throw new RegistrationUnavailableException("TournamentRegistrationPolicy unavailable: Huy must supply tournament eligibility, capacity, fee and reviewer rules");
        return provider;
    }

    private RankSnapshotProvider ranks() {
        RankSnapshotProvider provider = rankProviders.getIfAvailable();
        if (provider == null) throw new RegistrationUnavailableException("RankSnapshotProvider unavailable: Hoang must supply sport-specific rank snapshots");
        return provider;
    }

    private TournamentRegistrationPolicy.Rules validRules(TournamentRegistrationPolicy policy, Tournament tournament) {
        TournamentRegistrationPolicy.Rules rules = policy.rulesFor(tournament);
        if (rules == null || !tournament.getId().equals(rules.tournamentId())
                || !tournament.getSport().getId().equals(rules.sportId())
                || rules.minPlayers() < 1 || rules.maxPlayers() < rules.minPlayers()
                || rules.version() == null || rules.version().isBlank() || rules.version().length() > 100) {
            throw new RegistrationUnavailableException("TournamentRegistrationPolicy returned incomplete or mismatched rules");
        }
        return rules;
    }

    private List<RankSnapshotProvider.MemberRank> validRanks(List<RankSnapshotProvider.MemberRank> ranks, List<Long> userIds) {
        if (ranks == null || ranks.size() != userIds.size()) throw invalidRanks();
        Set<Long> supplied = new HashSet<>();
        for (RankSnapshotProvider.MemberRank rank : ranks) {
            if (rank == null || !userIds.contains(rank.userId()) || !supplied.add(rank.userId())
                    || rank.ratingPoints() == null || rank.rankCode() == null || rank.rankCode().isBlank()
                    || rank.rankCode().length() > 50 || rank.version() == null || rank.version().isBlank()
                    || rank.version().length() > 100 || rank.calculatedAt() == null) throw invalidRanks();
        }
        return List.copyOf(ranks);
    }

    private RegistrationUnavailableException invalidRanks() {
        return new RegistrationUnavailableException("RankSnapshotProvider returned missing, duplicate or invalid userId/ratingPoints/rankCode/version/calculatedAt");
    }

    private RegistrationResponse response(TournamentTeam registration) {
        List<RegistrationResponse.Member> roster = registration.getRoster().stream()
                .map(member -> new RegistrationResponse.Member(member.getUser().getId(), member.getUsernameSnapshot(),
                        member.getRatingPointsSnapshot(), member.getRankCodeSnapshot(), member.getRankVersionSnapshot(), member.getRankCalculatedAt()))
                .toList();
        return new RegistrationResponse(registration.getId(), registration.getTournament().getId(), registration.getTournament().getName(),
                registration.getTeam().getId(), registration.getTeamNameSnapshot(), registration.getRegistrationStatus(),
                registration.getSubmittedBy() == null ? null : registration.getSubmittedBy().getId(),
                registration.getRegistrationPolicyVersion(), registration.getRosterLockedAt(), registration.getRegisteredAt(),
                registration.getReviewedBy(), registration.getReviewedAt(), registration.getDecisionReason(), roster);
    }
}
