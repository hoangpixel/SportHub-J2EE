package com.sporthub.service;

import com.sporthub.constant.Permissions;
import com.sporthub.dto.request.AddTeamMemberRequest;
import com.sporthub.dto.request.CreateTeamRequest;
import com.sporthub.dto.request.UpdateTeamRequest;
import com.sporthub.entity.Sport;
import com.sporthub.entity.Team;
import com.sporthub.entity.TeamMember;
import com.sporthub.entity.User;
import com.sporthub.enums.SportStatus;
import com.sporthub.enums.TeamMemberRole;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.repository.SportRepository;
import com.sporthub.repository.TeamMemberRepository;
import com.sporthub.repository.TeamRepository;
import com.sporthub.repository.UserRepository;
import com.sporthub.security.AuthHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TeamServiceTest {

    @Mock
    private TeamRepository teamRepository;

    @Mock
    private TeamMemberRepository teamMemberRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private SportRepository sportRepository;

    @Mock
    private AuthHelper authHelper;

    private TeamService service;
    private User owner;
    private User member;
    private Sport sport;
    private Team team;

    @BeforeEach
    void setUp() {
        service = new TeamService(teamRepository, teamMemberRepository, userRepository, sportRepository, authHelper);
        owner = user(1L, "captain");
        member = user(2L, "member");
        sport = new Sport();
        sport.setId(10L);
        sport.setName("Badminton");
        sport.setStatus(SportStatus.ACTIVE);
        team = new Team();
        team.setId(20L);
        team.setOwnerUser(owner);
        team.setSport(sport);
        team.setName("Smash");
        when(authHelper.getCurrentUserId()).thenReturn(1L);
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken("captain", "n/a", Permissions.VIEW_TEAMS)
        );
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void createTeamAddsOwnerAsCaptain() {
        CreateTeamRequest request = new CreateTeamRequest();
        request.setName(" Smash ");
        request.setSportId(10L);
        when(userRepository.findById(1L)).thenReturn(Optional.of(owner));
        when(sportRepository.findById(10L)).thenReturn(Optional.of(sport));
        when(teamRepository.existsByNameIgnoreCaseAndSport_Id("Smash", 10L)).thenReturn(false);
        when(teamRepository.save(any(Team.class))).thenAnswer(invocation -> {
            Team saved = invocation.getArgument(0);
            saved.setId(20L);
            return saved;
        });
        when(teamMemberRepository.findByTeam_IdOrderByJoinedAtAsc(20L)).thenReturn(List.of(captain()));

        var response = service.createTeam(request);

        assertEquals("Smash", response.name());
        verify(teamMemberRepository).save(argThat(item -> item.getUser().equals(owner)
                && item.getRole() == TeamMemberRole.CAPTAIN));
    }

    @Test
    void duplicateMemberIsRejected() {
        when(teamRepository.findById(20L)).thenReturn(Optional.of(team));
        when(userRepository.findByUsernameIgnoreCaseOrEmailIgnoreCase("member@example.com", "member@example.com"))
                .thenReturn(Optional.of(member));
        when(teamMemberRepository.existsByTeam_IdAndUser_Id(20L, 2L)).thenReturn(true);
        AddTeamMemberRequest request = new AddTeamMemberRequest();
        request.setUsernameOrEmail("member@example.com");

        assertThrows(ConflictException.class, () -> service.addMember(20L, request));
        verify(teamMemberRepository, never()).save(any(TeamMember.class));
    }

    @Test
    void nonCaptainCannotUpdateTeam() {
        when(authHelper.getCurrentUserId()).thenReturn(2L);
        when(teamRepository.findById(20L)).thenReturn(Optional.of(team));
        when(teamMemberRepository.findByTeam_IdAndUser_Id(20L, 2L)).thenReturn(Optional.of(memberEntry()));
        UpdateTeamRequest request = new UpdateTeamRequest();
        request.setName("New name");

        assertThrows(ForbiddenException.class, () -> service.updateTeam(20L, request));
        verify(teamRepository, never()).save(any(Team.class));
    }

    @Test
    void captainCannotBeRemoved() {
        when(teamRepository.findById(20L)).thenReturn(Optional.of(team));
        when(teamMemberRepository.findByTeam_IdAndUser_Id(20L, 1L)).thenReturn(Optional.of(captain()));
        when(teamMemberRepository.findByTeam_IdAndUser_Id(20L, 1L)).thenReturn(Optional.of(captain()));

        assertThrows(ConflictException.class, () -> service.removeMember(20L, 1L));
        verify(teamMemberRepository, never()).delete(any(TeamMember.class));
    }

    private User user(Long id, String username) {
        User user = new User();
        user.setId(id);
        user.setUsername(username);
        user.setEmail(username + "@example.com");
        return user;
    }

    private TeamMember captain() {
        TeamMember captain = new TeamMember();
        captain.setId(30L);
        captain.setTeam(team);
        captain.setUser(owner);
        captain.setRole(TeamMemberRole.CAPTAIN);
        return captain;
    }

    private TeamMember memberEntry() {
        TeamMember entry = new TeamMember();
        entry.setTeam(team);
        entry.setUser(member);
        entry.setRole(TeamMemberRole.MEMBER);
        return entry;
    }
}
