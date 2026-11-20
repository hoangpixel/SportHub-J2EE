package com.sporthub.controller;

import com.sporthub.constant.Roles;
import com.sporthub.dto.response.StaffVenueResponse;
import com.sporthub.dto.response.VenuePersonResponse;
import com.sporthub.dto.response.VenueStaffResponse;
import com.sporthub.entity.VenueStaffAssignment;
import com.sporthub.entity.VenueStaffAssignmentId;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.UserRepository;
import com.sporthub.repository.VenueRepository;
import com.sporthub.repository.VenueStaffAssignmentRepository;
import com.sporthub.security.AuthHelper;
import com.sporthub.entity.Venue;
import com.sporthub.entity.User;
import com.sporthub.enums.UserStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.Locale;
import java.util.List;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class VenueStaffController {
    private final VenueRepository venueRepository;
    private final VenueStaffAssignmentRepository assignmentRepository;
    private final UserRepository userRepository;
    private final AuthHelper authHelper;

    @GetMapping("/venue-people")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).UPDATE_OWN_VENUE)")
    public List<VenuePersonResponse> findPeople(@RequestParam(defaultValue = "STAFF") String role,
            @RequestParam(defaultValue = "") String keyword, Authentication authentication) {
        String requestedRole = role.trim().toUpperCase(Locale.ROOT);
        if (!Roles.STAFF.equals(requestedRole) && !Roles.OWNER.equals(requestedRole)) {
            throw new IllegalArgumentException("Vai trò tìm kiếm không hợp lệ.");
        }
        if (!isAdmin(authentication) && !hasRole(authentication, Roles.OWNER)) {
            throw new ForbiddenException("Chỉ chủ cơ sở hoặc quản trị viên mới được tìm nhân viên.");
        }
        if (Roles.OWNER.equals(requestedRole) && !isAdmin(authentication)) {
            throw new ForbiddenException("Chỉ quản trị viên mới được tìm chủ cơ sở.");
        }
        String normalizedKeyword = keyword == null ? "" : keyword.trim();
        return userRepository.findActivePeopleByRole(requestedRole, normalizedKeyword, PageRequest.of(0, 50)).stream()
                .map(user -> new VenuePersonResponse(user.getId(), user.getUsername(),
                        user.getProfile() == null ? null : user.getProfile().getFullName()))
                .toList();
    }

    @GetMapping("/owner/venues/{venueId}/staff")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).UPDATE_OWN_VENUE)")
    public List<VenueStaffResponse> listAssignments(@PathVariable Long venueId, Authentication authentication) {
        Venue venue = getVenue(venueId);
        requireVenueManager(venue, authentication);
        return assignmentRepository.findForVenue(venueId).stream().map(assignment ->
                new VenueStaffResponse(assignment.getUser().getId(), assignment.getUser().getUsername(),
                        assignment.getUser().getProfile() == null ? null : assignment.getUser().getProfile().getFullName(),
                        assignment.isActive(), assignment.getAssignedAt(), assignment.getRevokedAt(),
                        assignment.isActive() && isValidStaff(assignment.getUser()))).toList();
    }

    @PutMapping("/owner/venues/{venueId}/staff/{userId}")
    @Transactional
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).UPDATE_OWN_VENUE)")
    public ResponseEntity<Void> assign(@PathVariable Long venueId, @PathVariable Long userId,
            Authentication authentication) {
        Venue venue = venueRepository.findForStaffUpdate(venueId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy cơ sở"));
        requireVenueManager(venue, authentication);
        if (!"ACTIVE".equalsIgnoreCase(venue.getStatus())) throw new ConflictException("Cơ sở đã ngừng hoạt động.");
        User user = userRepository.findWithRolesById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy nhân viên"));
        if (!isValidStaff(user)) throw new IllegalArgumentException("Tài khoản phải là STAFF đang hoạt động.");

        VenueStaffAssignmentId id = new VenueStaffAssignmentId(venueId, userId);
        VenueStaffAssignment assignment = assignmentRepository.findById(id).orElseGet(() -> {
            VenueStaffAssignment created = new VenueStaffAssignment();
            created.setId(id);
            created.setVenue(venue);
            created.setUser(user);
            return created;
        });
        if (!assignment.isActive() || assignment.getAssignedAt() == null) {
            assignment.setAssignedAt(LocalDateTime.now(ZoneOffset.UTC));
        }
        assignment.setActive(true);
        assignment.setRevokedAt(null);
        assignmentRepository.save(assignment);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/owner/venues/{venueId}/staff/{userId}")
    @Transactional
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).UPDATE_OWN_VENUE)")
    public ResponseEntity<Void> revoke(@PathVariable Long venueId, @PathVariable Long userId,
            Authentication authentication) {
        Venue venue = venueRepository.findForStaffUpdate(venueId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy cơ sở"));
        requireVenueManager(venue, authentication);
        VenueStaffAssignment assignment = assignmentRepository.findById(new VenueStaffAssignmentId(venueId, userId))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy phân công nhân viên"));
        if (assignment.isActive()) assignment.setRevokedAt(LocalDateTime.now(ZoneOffset.UTC));
        assignment.setActive(false);
        assignmentRepository.save(assignment);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/staff/venues")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).VIEW_VENUES)")
    public List<StaffVenueResponse> assignedVenues(Authentication authentication) {
        if (!hasRole(authentication, Roles.STAFF)) {
            throw new ForbiddenException("Chức năng này chỉ dành cho nhân viên.");
        }
        Long userId = authHelper.getCurrentUserId();
        return assignmentRepository.findActiveVenueIdsByUserId(userId).stream()
                .map(this::getVenue)
                .sorted(Comparator.comparing(Venue::getName))
                .map(venue -> new StaffVenueResponse(venue.getId(), venue.getName(), venue.getAddress(),
                        venue.getCity(), venue.getDistrict(), venue.getWard(), venue.getStatus()))
                .toList();
    }

    private Venue getVenue(Long id) {
        return venueRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy cơ sở"));
    }

    private void requireVenueManager(Venue venue, Authentication authentication) {
        if (!isAdmin(authentication) && (!hasRole(authentication, Roles.OWNER)
                || !venue.getOwner().getId().equals(authHelper.getCurrentUserId()))) {
            throw new ForbiddenException("Bạn không có quyền quản lý nhân viên của cơ sở này.");
        }
    }

    private boolean isAdmin(Authentication authentication) {
        return hasRole(authentication, Roles.ADMIN);
    }

    private boolean hasRole(Authentication authentication, String expectedRole) {
        User user = userRepository.findWithRolesByUsername(authentication.getName())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản"));
        return user.getUserRoles().stream().anyMatch(userRole -> expectedRole.equals(userRole.getRole().getName()));
    }

    private boolean isValidStaff(User user) {
        return user.getStatus() == UserStatus.ACTIVE && user.getUserRoles().stream()
                .map(userRole -> userRole.getRole().getName()).anyMatch(Roles.STAFF::equals);
    }
}
