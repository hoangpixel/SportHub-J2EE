package com.sporthub.controller;

import com.sporthub.constant.Roles;
import com.sporthub.dto.request.CatalogStatusRequest;
import com.sporthub.dto.request.ReserveCourtRequest;
import com.sporthub.dto.response.BookingReceiptResponse;
import com.sporthub.dto.response.OperationsCourtResponse;
import com.sporthub.entity.Court;
import com.sporthub.entity.User;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.CourtRepository;
import com.sporthub.repository.UserRepository;
import com.sporthub.repository.VenueRepository;
import com.sporthub.security.AuthHelper;
import com.sporthub.service.ContractScope;
import com.sporthub.service.CourtBookingService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/operations/courts")
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CourtOperationsController {
    private static final Set<String> CONFIGURED_STATUSES =
            Set.of("AVAILABLE", "UNAVAILABLE", "MAINTENANCE");

    private final CourtRepository courtRepository;
    private final VenueRepository venueRepository;
    private final ContractScope contracts;
    private final UserRepository userRepository;
    private final AuthHelper authHelper;
    private final CourtBookingService bookingService;

    @PostMapping("/{id}/reservations")
    @Transactional
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_BOOKINGS)")
    public ResponseEntity<BookingReceiptResponse> reserve(
            @PathVariable Long id,
            @Valid @RequestBody ReserveCourtRequest request,
            Authentication authentication) {
        Court court =
                courtRepository
                        .findForUpdate(id)
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sân"));
        if (!canOperate(court.getVenue().getId(), authentication)) {
            throw new ForbiddenException("Bạn không có quyền đặt sân tại cơ sở này.");
        }
        var result = bookingService.reserve(authHelper.getCurrentUserId(), id, request);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(result.receipt());
    }

    @GetMapping
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).VIEW_COURTS)")
    public List<OperationsCourtResponse> list(
            @RequestParam(required = false) Long venueId,
            @RequestParam(required = false) Long sportId,
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(required = false) String status,
            Authentication authentication) {
        List<Court> courts =
                findScopedCourts(venueId, sportId, keyword.trim(), null, authentication);
        return courts.stream()
                .map(
                        court ->
                                new OperationsCourtResponse(
                                        court.getId(),
                                        court.getName(),
                                        court.getVenue().getId(),
                                        court.getVenue().getName(),
                                        court.getSport().getId(),
                                        court.getStatus(),
                                        "ACTIVE".equalsIgnoreCase(court.getVenue().getStatus())
                                                ? court.getStatus()
                                                : "INACTIVE"))
                .filter(
                        court ->
                                status == null
                                        || status.isBlank()
                                        || court.status().equalsIgnoreCase(status.trim()))
                .toList();
    }

    @PutMapping("/{id}/status")
    @Transactional
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).OPERATE_COURTS)")
    public ResponseEntity<Void> updateStatus(
            @PathVariable Long id,
            @Valid @RequestBody CatalogStatusRequest request,
            Authentication authentication) {
        String status = request.getStatus().trim().toUpperCase(Locale.ROOT);
        if (!CONFIGURED_STATUSES.contains(status)) {
            throw new IllegalArgumentException(
                    "Trạng thái sân phải là AVAILABLE, UNAVAILABLE hoặc MAINTENANCE.");
        }
        Court court =
                courtRepository
                        .findOperationsCourtById(id)
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sân"));
        if (!canOperate(court.getVenue().getId(), authentication)) {
            throw new ForbiddenException("Bạn không có quyền vận hành sân tại cơ sở này.");
        }
        if ("INACTIVE".equalsIgnoreCase(court.getStatus())
                || !"ACTIVE".equalsIgnoreCase(court.getVenue().getStatus())) {
            throw new ConflictException("Cơ sở hoặc sân đã ngừng hoạt động.");
        }
        if (courtRepository.updateOperationsStatus(id, status, LocalDateTime.now()) != 1) {
            throw new ConflictException("Cơ sở hoặc sân đã ngừng hoạt động.");
        }
        return ResponseEntity.noContent().build();
    }

    private List<Court> findScopedCourts(
            Long venueId,
            Long sportId,
            String keyword,
            String status,
            Authentication authentication) {
        Long userId = authHelper.getCurrentUserId();
        if (hasRole(authentication, Roles.ADMIN)) {
            return courtRepository.findAllOperationsCourts(venueId, sportId, keyword, status);
        }
        if (hasRole(authentication, Roles.OWNER)) {
            List<Long> venueIds =
                    venueRepository.findByOwner_Id(userId).stream()
                            .map(venue -> venue.getId())
                            .toList();
            if (venueIds.isEmpty() || (venueId != null && !venueIds.contains(venueId)))
                return List.of();
            return courtRepository.findOperationsCourts(
                    venueIds, venueId, sportId, keyword, status);
        }
        if (hasRole(authentication, Roles.STAFF)) {
            List<Long> venueIds = contracts.staffVenues(userId);
            if (venueIds.isEmpty() || (venueId != null && !venueIds.contains(venueId)))
                return List.of();
            return courtRepository.findOperationsCourts(
                    venueIds, venueId, sportId, keyword, status);
        }
        throw new ForbiddenException("Bạn không có quyền xem danh sách vận hành sân.");
    }

    private boolean canOperate(Long venueId, Authentication authentication) {
        if (hasRole(authentication, Roles.ADMIN)) return true;
        Long userId = authHelper.getCurrentUserId();
        if (hasRole(authentication, Roles.OWNER))
            return contracts.entitled(userId)
                    && venueRepository.existsByIdAndOwnerId(venueId, userId);
        return hasRole(authentication, Roles.STAFF)
                && contracts.staffVenues(userId).contains(venueId);
    }

    private boolean hasRole(Authentication authentication, String roleName) {
        User user =
                userRepository
                        .findWithRolesByUsername(authentication.getName())
                        .orElseThrow(
                                () -> new ResourceNotFoundException("Không tìm thấy tài khoản"));
        return user.getUserRoles().stream()
                .anyMatch(userRole -> roleName.equals(userRole.getRole().getName()));
    }
}
