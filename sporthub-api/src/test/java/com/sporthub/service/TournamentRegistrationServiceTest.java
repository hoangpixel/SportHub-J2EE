package com.sporthub.service;

import com.sporthub.dto.request.RegisterTournamentRequest;
import com.sporthub.dto.request.ReviewRegistrationRequest;
import com.sporthub.entity.*;
import com.sporthub.enums.TeamMemberRole;
import com.sporthub.enums.UserStatus;
import com.sporthub.exception.*;
import com.sporthub.registration.*;
import com.sporthub.repository.*;
import com.sporthub.security.AuthHelper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TournamentRegistrationServiceTest {
    @Mock TournamentRepository tournaments;
    @Mock TournamentTeamRepository registrations;
    @Mock TeamRepository teams;
    @Mock TeamMemberRepository members;
    @Mock AuthHelper auth;
    @Mock ObjectProvider<TournamentRegistrationPolicy> tournamentPolicies;
    @Mock ObjectProvider<RankSnapshotProvider> rankProviders;
    @Mock TournamentRegistrationPolicy policy;
    @Mock RankSnapshotProvider ranks;
    TournamentRegistrationService service;
    Tournament tournament;
    Team team;
    TeamMember captain;
    TeamMember player;
    TournamentTeam pending;
    final RegisterTournamentRequest request = new RegisterTournamentRequest(2L, List.of(10L, 11L));

    @BeforeEach
    void setup() {
        service = new TournamentRegistrationService(tournaments, registrations, teams, members, auth, tournamentPolicies, rankProviders);
        Sport sport = new Sport(); sport.setId(3L);
        tournament = new Tournament(); tournament.setId(1L); tournament.setSport(sport); tournament.setName("Test cup");
        team = new Team(); team.setId(2L); team.setSport(sport); team.setName("Test team");
        captain = member(10L, TeamMemberRole.CAPTAIN);
        player = member(11L, TeamMemberRole.MEMBER);
        team.setOwnerUser(captain.getUser());
        pending = new TournamentTeam(); pending.setId(55L); pending.setTournament(tournament); pending.setTeam(team);
        pending.setRosterLockedAt(Instant.now()); pending.setRegistrationPolicyVersion("policy-v1"); pending.setTeamNameSnapshot(team.getName());
        TournamentTeamMember snapshot = new TournamentTeamMember(); snapshot.setUser(player.getUser()); pending.getRoster().add(snapshot);
        lenient().when(auth.getCurrentUserId()).thenReturn(10L);
        lenient().when(tournaments.lockForRegistration(1L)).thenReturn(Optional.of(tournament));
        lenient().when(tournaments.findById(1L)).thenReturn(Optional.of(tournament));
        lenient().when(teams.lockForRegistration(2L)).thenReturn(Optional.of(team));
        lenient().when(members.lockRoster(2L)).thenReturn(List.of(captain, player));
        lenient().when(tournamentPolicies.getIfAvailable()).thenReturn(policy);
        lenient().when(rankProviders.getIfAvailable()).thenReturn(ranks);
        lenient().when(policy.rulesFor(tournament)).thenReturn(new TournamentRegistrationPolicy.Rules(1L, 3L, 2, 3, "policy-v1"));
        lenient().when(ranks.snapshot(3L, request.rosterUserIds())).thenReturn(List.of(rank(10L), rank(11L)));
        lenient().when(registrations.findById(55L)).thenReturn(Optional.of(pending));
        lenient().when(policy.mayReview(tournament, 10L)).thenReturn(true);
        lenient().when(registrations.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void ownerOrAdminWithoutCaptainMembershipCannotSubmit() {
        captain.setRole(TeamMemberRole.MEMBER);
        assertThrows(ForbiddenException.class, () -> service.register(1L, request));
        verify(registrations, never()).saveAndFlush(any());
    }

    @Test
    void duplicateRosterIsRejectedBeforeAnyWrite() {
        assertThrows(IllegalArgumentException.class, () -> service.register(1L, new RegisterTournamentRequest(2L, List.of(10L, 10L))));
        verifyNoInteractions(registrations, ranks);
    }

    @Test
    void duplicateTournamentTeamIsConflictIncludingRejectedApplication() {
        when(registrations.existsByTournament_IdAndTeam_Id(1L, 2L)).thenReturn(true);
        assertThrows(ConflictException.class, () -> service.register(1L, request));
        verify(registrations, never()).saveAndFlush(any());
    }

    @Test
    void nonMemberCannotBeAddedToRoster() {
        assertThrows(ConflictException.class, () -> service.register(1L, new RegisterTournamentRequest(2L, List.of(10L, 999L))));
        verifyNoInteractions(ranks);
        verify(registrations, never()).saveAndFlush(any());
    }

    @Test
    void inactiveMemberCannotBeRegistered() {
        player.getUser().setStatus(UserStatus.INACTIVE);
        assertThrows(ConflictException.class, () -> service.register(1L, request));
        verify(registrations, never()).saveAndFlush(any());
    }

    @Test
    void wrongSportCannotBeRegistered() {
        Sport other = new Sport(); other.setId(99L); team.setSport(other);
        assertThrows(ConflictException.class, () -> service.register(1L, request));
        verify(registrations, never()).saveAndFlush(any());
    }

    @Test
    void rosterSizeUsesTournamentRulesNotAnInventedDefault() {
        assertThrows(ConflictException.class, () -> service.register(1L, new RegisterTournamentRequest(2L, List.of(10L))));
        verify(registrations, never()).saveAndFlush(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"tournament", "rank"})
    void missingProductionContractFailsClosed(String dependency) {
        if (dependency.equals("tournament")) when(tournamentPolicies.getIfAvailable()).thenReturn(null);
        else when(rankProviders.getIfAvailable()).thenReturn(null);
        assertThrows(RegistrationUnavailableException.class, () -> service.register(1L, request));
        verify(registrations, never()).saveAndFlush(any());
    }

    @Test
    void policyForAnotherTournamentIsNotAccepted() {
        when(policy.rulesFor(tournament)).thenReturn(new TournamentRegistrationPolicy.Rules(99L, 3L, 2, 3, "v1"));
        assertThrows(RegistrationUnavailableException.class, () -> service.register(1L, request));
        verify(registrations, never()).saveAndFlush(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "duplicate", "unknown", "incomplete"})
    void rankResponseMustCoverEveryRosterUserExactlyOnce(String invalid) {
        List<RankSnapshotProvider.MemberRank> response = switch (invalid) {
            case "missing" -> List.of(rank(10L));
            case "duplicate" -> List.of(rank(10L), rank(10L));
            case "unknown" -> List.of(rank(10L), rank(999L));
            default -> List.of(rank(10L), new RankSnapshotProvider.MemberRank(11L, null, "R1", "v1", Instant.now()));
        };
        when(ranks.snapshot(3L, request.rosterUserIds())).thenReturn(response);
        assertThrows(RegistrationUnavailableException.class, () -> service.register(1L, request));
        verify(registrations, never()).saveAndFlush(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"Tournament closed", "Rank eligibility failed", "Capacity policy rejected", "Fee contract unavailable"})
    void policyRejectionNeverCreatesPartialRegistration(String reason) {
        doThrow(new ConflictException(reason)).when(policy).validateSubmission(eq(tournament), anyList(), any());
        ConflictException failure = assertThrows(ConflictException.class, () -> service.register(1L, request));
        assertEquals(reason, failure.getMessage());
        verify(registrations, never()).saveAndFlush(any());
    }

    @Test
    void globalManagementPermissionDoesNotBypassTournamentScope() {
        when(policy.mayReview(tournament, 10L)).thenReturn(false);
        assertThrows(ForbiddenException.class, () -> service.decide(1L, 55L, decision(ReviewRegistrationRequest.Decision.APPROVED)));
        assertEquals("PENDING", pending.getRegistrationStatus());
        verify(registrations, never()).saveAndFlush(any());
    }

    @Test
    void applicationMustBelongToTournamentInDecisionPath() {
        Tournament other = new Tournament(); other.setId(88L); pending.setTournament(other);
        assertThrows(ResourceNotFoundException.class, () -> service.decide(1L, 55L, decision(ReviewRegistrationRequest.Decision.REJECTED)));
        verify(registrations, never()).saveAndFlush(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"APPROVED", "REJECTED", "UNKNOWN"})
    void onlyPendingMayTransition(String status) {
        pending.setRegistrationStatus(status);
        assertThrows(ConflictException.class, () -> service.decide(1L, 55L, decision(ReviewRegistrationRequest.Decision.REJECTED)));
        assertEquals(status, pending.getRegistrationStatus());
        verify(registrations, never()).saveAndFlush(any());
    }

    @Test
    void approvalRechecksCapacityPolicyBeforeChangingState() {
        doThrow(new ConflictException("No approved slot")).when(policy).validateApproval(eq(tournament), eq(pending), any());
        assertThrows(ConflictException.class, () -> service.decide(1L, 55L, decision(ReviewRegistrationRequest.Decision.APPROVED)));
        assertEquals("PENDING", pending.getRegistrationStatus());
        assertNull(pending.getReviewedAt());
        verify(registrations, never()).saveAndFlush(any());
    }

    @Test
    void legacyPendingWithoutSnapshotCannotBeApproved() {
        pending.setRosterLockedAt(null);
        assertThrows(ConflictException.class, () -> service.decide(1L, 55L, decision(ReviewRegistrationRequest.Decision.APPROVED)));
        verify(registrations, never()).saveAndFlush(any());
    }

    @Test
    void rejectionIsRecordedWithoutRereadingLiveRanks() {
        RegistrationResponse result = service.decide(1L, 55L, decision(ReviewRegistrationRequest.Decision.REJECTED));
        assertEquals("REJECTED", result.status());
        assertEquals(10L, result.reviewedBy());
        assertEquals("reason", result.decisionReason());
        assertNotNull(result.reviewedAt());
        verifyNoInteractions(ranks);
        verify(policy, never()).validateApproval(any(), any(), any());
    }

    private ReviewRegistrationRequest decision(ReviewRegistrationRequest.Decision decision) {
        return new ReviewRegistrationRequest(decision, "reason");
    }

    private TeamMember member(Long id, TeamMemberRole role) {
        User user = new User(); user.setId(id); user.setUsername("member-" + id);
        TeamMember membership = new TeamMember(); membership.setTeam(team); membership.setUser(user); membership.setRole(role);
        return membership;
    }

    private RankSnapshotProvider.MemberRank rank(Long userId) {
        return new RankSnapshotProvider.MemberRank(userId, 1200, "R1", "rank-v1", Instant.parse("2026-11-17T00:00:00Z"));
    }
}
