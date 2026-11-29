package com.sporthub.service;

import com.sporthub.constant.Permissions;
import com.sporthub.dto.request.AddTeamMemberRequest;
import com.sporthub.dto.request.CreateTeamRequest;
import com.sporthub.dto.request.UpdateTeamRequest;
import com.sporthub.dto.response.TeamMemberResponse;
import com.sporthub.dto.response.TeamResponse;
import com.sporthub.entity.Sport;
import com.sporthub.entity.Team;
import com.sporthub.entity.TeamMember;
import com.sporthub.entity.User;
import com.sporthub.enums.SportStatus;
import com.sporthub.enums.TeamMemberRole;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.SportRepository;
import com.sporthub.repository.TeamMemberRepository;
import com.sporthub.repository.TeamRepository;
import com.sporthub.repository.UserRepository;
import com.sporthub.security.AuthHelper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class TeamService {

    private final TeamRepository teamRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final UserRepository userRepository;
    private final SportRepository sportRepository;
    private final AuthHelper authHelper;

    @Transactional(readOnly = true)
    public List<TeamResponse> getMyTeams() {
        Long userId = authHelper.getCurrentUserId();
        Map<Long, Team> teams = new LinkedHashMap<>();
        teamRepository.findByOwnerUser_IdOrderByNameAsc(userId)
                .forEach(team -> teams.put(team.getId(), team));
        teamMemberRepository.findByUser_IdOrderByTeam_NameAsc(userId)
                .forEach(member -> teams.putIfAbsent(member.getTeam().getId(), member.getTeam()));
        return teams.values().stream().map(team -> toResponse(team, userId)).toList();
    }

    @Transactional(readOnly = true)
    public TeamResponse getTeam(Long teamId) {
        return toResponse(findTeam(teamId), authHelper.getCurrentUserId());
    }

    @Transactional
    public TeamResponse createTeam(CreateTeamRequest request) {
        Long userId = authHelper.getCurrentUserId();
        User owner = findUser(userId);
        Sport sport = sportRepository.findById(request.getSportId())
                .filter(item -> item.getStatus() == SportStatus.ACTIVE)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy môn thể thao đang hoạt động"));

        String name = normalizeName(request.getName());
        if (teamRepository.existsByNameIgnoreCaseAndSport_Id(name, sport.getId())) {
            throw new ConflictException("Tên đội đã tồn tại trong môn thể thao này");
        }

        Team team = new Team();
        team.setOwnerUser(owner);
        team.setSport(sport);
        team.setName(name);
        team.setDescription(trimToNull(request.getDescription()));
        team.setLogoUrl(trimToNull(request.getLogoUrl()));
        team.setStatus("ACTIVE");
        teamRepository.save(team);

        TeamMember captain = new TeamMember();
        captain.setTeam(team);
        captain.setUser(owner);
        captain.setRole(TeamMemberRole.CAPTAIN);
        teamMemberRepository.save(captain);
        team.getMembers().add(captain);

        return toResponse(team, userId);
    }

    @Transactional
    public TeamResponse updateTeam(Long teamId, UpdateTeamRequest request) {
        Long userId = authHelper.getCurrentUserId();
        Team team = findTeam(teamId);
        assertCanManage(team, userId);
        team.setName(normalizeName(request.getName()));
        team.setDescription(trimToNull(request.getDescription()));
        team.setLogoUrl(trimToNull(request.getLogoUrl()));
        return toResponse(teamRepository.save(team), userId);
    }

    @Transactional
    public TeamResponse addMember(Long teamId, AddTeamMemberRequest request) {
        Long userId = authHelper.getCurrentUserId();
        Team team = findTeam(teamId);
        assertCanManage(team, userId);

        String identifier = request.getUsernameOrEmail().trim();
        User memberUser = userRepository.findByUsernameIgnoreCaseOrEmailIgnoreCase(identifier, identifier)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng"));
        if (!memberUser.getStatus().name().equals("ACTIVE")) {
            throw new ConflictException("Chỉ có thể thêm người dùng đang hoạt động");
        }
        if (teamMemberRepository.existsByTeam_IdAndUser_Id(teamId, memberUser.getId())) {
            throw new ConflictException("Người dùng đã là thành viên của đội");
        }

        TeamMember member = new TeamMember();
        member.setTeam(team);
        member.setUser(memberUser);
        member.setRole(TeamMemberRole.MEMBER);
        teamMemberRepository.save(member);
        team.getMembers().add(member);
        return toResponse(team, userId);
    }

    @Transactional
    public void removeMember(Long teamId, Long memberUserId) {
        Long userId = authHelper.getCurrentUserId();
        Team team = findTeam(teamId);
        TeamMember target = teamMemberRepository.findByTeam_IdAndUser_Id(teamId, memberUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy thành viên trong đội"));

        boolean admin = hasAuthority(Permissions.MANAGE_TEAMS);
        boolean owner = team.getOwnerUser().getId().equals(userId);
        boolean captain = teamMemberRepository.findByTeam_IdAndUser_Id(teamId, userId)
                .map(member -> member.getRole() == TeamMemberRole.CAPTAIN)
                .orElse(false);
        boolean selfLeave = userId.equals(memberUserId);
        if (!admin && !owner && !captain && !selfLeave) {
            throw new ForbiddenException("Bạn không có quyền quản lý thành viên của đội");
        }
        if (target.getRole() == TeamMemberRole.CAPTAIN) {
            throw new ConflictException("Không thể xóa đội trưởng khi chưa có cơ chế chuyển quyền");
        }

        teamMemberRepository.delete(target);
        team.getMembers().removeIf(member -> member.getUser().getId().equals(memberUserId));
    }

    private Team findTeam(Long teamId) {
        return teamRepository.findById(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đội"));
    }

    private User findUser(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng hiện tại"));
    }

    private void assertCanManage(Team team, Long userId) {
        if (hasAuthority(Permissions.MANAGE_TEAMS)
                || team.getOwnerUser().getId().equals(userId)
                || teamMemberRepository.findByTeam_IdAndUser_Id(team.getId(), userId)
                .map(member -> member.getRole() == TeamMemberRole.CAPTAIN)
                .orElse(false)) {
            return;
        }
        throw new ForbiddenException("Bạn không có quyền quản lý đội này");
    }

    private boolean hasAuthority(String authority) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(item -> authority.equals(item.getAuthority()));
    }

    private TeamResponse toResponse(Team team, Long currentUserId) {
        List<TeamMember> members = teamMemberRepository.findByTeam_IdOrderByJoinedAtAsc(team.getId());
        String currentRole = members.stream()
                .filter(member -> member.getUser().getId().equals(currentUserId))
                .map(member -> member.getRole().name())
                .findFirst()
                .orElse(null);
        List<TeamMemberResponse> memberResponses = members.stream()
                .map(member -> new TeamMemberResponse(
                        member.getId(),
                        member.getUser().getId(),
                        member.getUser().getUsername(),
                        member.getUser().getEmail(),
                        member.getRole(),
                        member.getJoinedAt()
                ))
                .toList();
        return new TeamResponse(
                team.getId(),
                team.getName(),
                team.getDescription(),
                team.getLogoUrl(),
                team.getStatus(),
                team.getSport().getId(),
                team.getSport().getName(),
                team.getOwnerUser().getId(),
                team.getOwnerUser().getUsername(),
                currentRole,
                canManage(team, currentUserId),
                memberResponses
        );
    }

    private boolean canManage(Team team, Long userId) {
        return hasAuthority(Permissions.MANAGE_TEAMS)
                || team.getOwnerUser().getId().equals(userId)
                || teamMemberRepository.findByTeam_IdAndUser_Id(team.getId(), userId)
                .map(member -> member.getRole() == TeamMemberRole.CAPTAIN)
                .orElse(false);
    }

    private String normalizeName(String value) {
        String name = value == null ? "" : value.trim();
        if (name.isBlank()) {
            throw new IllegalArgumentException("Tên đội không được để trống");
        }
        return name;
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
