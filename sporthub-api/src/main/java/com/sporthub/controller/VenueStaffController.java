package com.sporthub.controller;

import com.sporthub.constant.Roles;
import com.sporthub.dto.request.VenueFacilitiesRequest;
import com.sporthub.dto.response.StaffVenueResponse;
import com.sporthub.dto.response.VenuePersonResponse;
import com.sporthub.dto.response.VenueStaffResponse;
import com.sporthub.dto.response.VenueResponse;
import com.sporthub.entity.VenueStaffAssignment;
import com.sporthub.entity.VenueStaffAssignmentId;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.UserRepository;
import com.sporthub.repository.VenueRepository;
import com.sporthub.repository.VenueStaffAssignmentRepository;
import com.sporthub.security.AuthHelper;
import com.sporthub.service.ContractScope;
import com.sporthub.service.VenueService;
import com.sporthub.entity.Venue;
import com.sporthub.entity.User;
import com.sporthub.enums.UserStatus;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Page;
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
    private final ContractScope contracts;
    private final VenueService venueService;

    @GetMapping("/venue-people")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).UPDATE_OWN_VENUE)")
    public List<VenuePersonResponse> findPeople(
            @RequestParam(defaultValue = "STAFF") String role,
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(required = false) Long venueId,
            Authentication authentication) {
        String requestedRole = role.trim().toUpperCase(Locale.ROOT);
        if (!Roles.STAFF.equals(requestedRole) && !Roles.OWNER.equals(requestedRole)) {
            throw new IllegalArgumentException("Vai trò tìm kiếm không hợp lệ.");
        }
        if (!isAdmin(authentication) && !hasRole(authentication, Roles.OWNER)) {
            throw new ForbiddenException(
                    "Chỉ chủ cơ sở hoặc quản trị viên mới được tìm nhân viên.");
        }
        if (Roles.OWNER.equals(requestedRole) && !isAdmin(authentication)) {
            throw new ForbiddenException("Chỉ quản trị viên mới được tìm chủ cơ sở.");
        }
        String normalizedKeyword = keyword == null ? "" : keyword.trim();
        List<User> people;
        if (Roles.STAFF.equals(requestedRole)) {
            Long employer;
            if (venueId != null) {
                Venue venue = getVenue(venueId);
                requireVenueManager(venue, authentication);
                employer = venue.getOwner().getId();
            } else {
                if (isAdmin(authentication))
                    throw new IllegalArgumentException(
                            "Vui lòng chọn cơ sở để tìm nhân viên của chủ sở hữu.");
                employer = authHelper.getCurrentUserId();
            }
            var ids = contracts.activeEmployees(employer);
            people =
                    ids.isEmpty()
                            ? List.of()
                            : userRepository.findActiveEmployees(
                                    ids, normalizedKeyword, PageRequest.of(0, 50));
        } else {
            people =
                    userRepository.findActivePeopleByRole(
                            requestedRole, normalizedKeyword, PageRequest.of(0, 50));
        }
        return people.stream()
                .map(
                        user ->
                                new VenuePersonResponse(
                                        user.getId(),
                                        user.getUsername(),
                                        user.getProfile() == null
                                                ? null
                                                : user.getProfile().getFullName()))
                .toList();
    }

    @GetMapping("/owner/venues/{venueId}/staff")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).UPDATE_OWN_VENUE)")
    public List<VenueStaffResponse> listAssignments(
            @PathVariable Long venueId, Authentication authentication) {
        Venue venue = getVenue(venueId);
        requireVenueManager(venue, authentication);
        var eligibleStaffIds =
                java.util.Set.copyOf(contracts.activeEmployees(venue.getOwner().getId()));
        return assignmentRepository.findForVenue(venueId).stream()
                .filter(
                        assignment ->
                                eligibleStaffIds.contains(assignment.getUser().getId())
                                        && isValidStaff(assignment.getUser()))
                .map(
                        assignment ->
                                new VenueStaffResponse(
                                        assignment.getUser().getId(),
                                        assignment.getUser().getUsername(),
                                        assignment.getUser().getProfile() == null
                                                ? null
                                                : assignment.getUser().getProfile().getFullName(),
                                        assignment.isActive(),
                                        assignment.getAssignedAt(),
                                        assignment.getRevokedAt(),
                                        contracts
                                                .staffVenues(assignment.getUser().getId())
                                                .contains(venueId)))
                .toList();
    }

    @PutMapping("/owner/venues/{venueId}/staff/{userId}")
    @Transactional
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).UPDATE_OWN_VENUE)")
    public ResponseEntity<Void> assign(
            @PathVariable Long venueId, @PathVariable Long userId, Authentication authentication) {
        Venue venue =
                venueRepository
                        .findForStaffUpdate(venueId)
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy cơ sở"));
        requireVenueManager(venue, authentication);
        if (!"ACTIVE".equalsIgnoreCase(venue.getStatus()))
            throw new ConflictException("Cơ sở đã ngừng hoạt động.");
        User user =
                userRepository
                        .findWithRolesById(userId)
                        .orElseThrow(
                                () -> new ResourceNotFoundException("Không tìm thấy nhân viên"));
        if (!isValidStaff(user))
            throw new IllegalArgumentException("Tài khoản phải là STAFF đang hoạt động.");
        userRepository
                .findLockedById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy nhân viên"));
        long contractId = contracts.activeStaffContract(venue.getOwner().getId(), userId);

        VenueStaffAssignmentId id = new VenueStaffAssignmentId(venueId, userId);
        VenueStaffAssignment assignment =
                assignmentRepository
                        .findById(id)
                        .orElseGet(
                                () -> {
                                    VenueStaffAssignment created = new VenueStaffAssignment();
                                    created.setId(id);
                                    created.setVenue(venue);
                                    created.setUser(user);
                                    return created;
                                });
        if (!assignment.isActive()
                || assignment.getAssignedAt() == null
                || !java.util.Objects.equals(assignment.getStaffContractId(), contractId)) {
            assignment.setAssignedAt(LocalDateTime.now(ZoneOffset.UTC));
        }
        assignment.setActive(true);
        assignment.setStaffContractId(contractId);
        assignment.setRevokedAt(null);
        assignmentRepository.saveAndFlush(assignment);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/owner/venues/{venueId}/staff/{userId}")
    @Transactional
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).UPDATE_OWN_VENUE)")
    public ResponseEntity<Void> revoke(
            @PathVariable Long venueId, @PathVariable Long userId, Authentication authentication) {
        Venue venue =
                venueRepository
                        .findForStaffUpdate(venueId)
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy cơ sở"));
        requireVenueManager(venue, authentication);
        if (!isAdmin(authentication)) contracts.requireOwner(authHelper.getCurrentUserId());
        VenueStaffAssignment assignment =
                assignmentRepository
                        .findById(new VenueStaffAssignmentId(venueId, userId))
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy phân công nhân viên"));
        if (assignment.isActive()) assignment.setRevokedAt(LocalDateTime.now(ZoneOffset.UTC));
        assignment.setActive(false);
        assignmentRepository.saveAndFlush(assignment);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/staff/venues")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).VIEW_VENUES)")
    public List<StaffVenueResponse> assignedVenues(Authentication authentication) {
        if (!hasRole(authentication, Roles.STAFF)) {
            throw new ForbiddenException("Chức năng này chỉ dành cho nhân viên.");
        }
        Long userId = authHelper.getCurrentUserId();
        return contracts.staffVenues(userId).stream()
                .map(this::getVenue)
                .sorted(Comparator.comparing(Venue::getName))
                .map(
                        venue ->
                                new StaffVenueResponse(
                                        venue.getId(),
                                        venue.getName(),
                                        venue.getAddress(),
                                        venue.getCity(),
                                        venue.getDistrict(),
                                        venue.getWard(),
                                        venue.getStatus()))
                .toList();
    }

    @GetMapping("/staff/venues/management")
    @PreAuthorize(
            "hasRole('STAFF') and hasAuthority(T(com.sporthub.constant.Permissions).VIEW_VENUES)")
    public Page<VenueResponse> managedVenues(
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long sportId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "12") int size) {
        return venueService.searchAssignedVenues(
                authHelper.getCurrentUserId(), keyword, status, sportId, page, size);
    }

    @GetMapping("/staff/venues/{id}")
    @PreAuthorize(
            "hasRole('STAFF') and hasAuthority(T(com.sporthub.constant.Permissions).VIEW_VENUES)")
    public VenueResponse assignedVenue(@PathVariable Long id) {
        return venueService.getAssignedVenue(authHelper.getCurrentUserId(), id);
    }

    @PutMapping("/operations/venues/{id}/facilities")
    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    @PreAuthorize(
            "(hasAnyRole('ADMIN','OWNER') and hasAuthority('UPDATE_OWN_VENUE'))"
                    + " or (hasRole('STAFF') and hasAuthority('OPERATE_COURTS') and hasAuthority('VIEW_VENUES'))")
    public VenueResponse updateFacilities(
            @PathVariable Long id,
            @Valid @RequestBody VenueFacilitiesRequest request,
            Authentication authentication) {
        return venueService.updateFacilities(id, request.facilities(), authentication);
    }

    private Venue getVenue(Long id) {
        return venueRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy cơ sở"));
    }

    private void requireVenueManager(Venue venue, Authentication authentication) {
        if (!isAdmin(authentication)
                && (!hasRole(authentication, Roles.OWNER)
                        || !venue.getOwner().getId().equals(authHelper.getCurrentUserId()))) {
            throw new ForbiddenException("Bạn không có quyền quản lý nhân viên của cơ sở này.");
        }
    }

    private boolean isAdmin(Authentication authentication) {
        return hasRole(authentication, Roles.ADMIN);
    }

    private boolean hasRole(Authentication authentication, String expectedRole) {
        User user =
                userRepository
                        .findWithRolesByUsername(authentication.getName())
                        .orElseThrow(
                                () -> new ResourceNotFoundException("Không tìm thấy tài khoản"));
        return user.getUserRoles().stream()
                .anyMatch(userRole -> expectedRole.equals(userRole.getRole().getName()));
    }

    private boolean isValidStaff(User user) {
        return user.getStatus() == UserStatus.ACTIVE
                && user.getUserRoles().stream()
                        .map(userRole -> userRole.getRole().getName())
                        .anyMatch(Roles.STAFF::equals);
    }
}
