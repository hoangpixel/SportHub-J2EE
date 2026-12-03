package com.sporthub.controller;

import com.sporthub.dto.request.UpdateReviewStatusRequest;
import com.sporthub.dto.response.ManagedReviewResponse;
import com.sporthub.service.ReviewManagementService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ReviewManagementController {
    private final ReviewManagementService reviewManagementService;

    @GetMapping("/reviews/my")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).VIEW_OWN_BOOKINGS)")
    public Page<ManagedReviewResponse> mine(@RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "10") int size) {
        return reviewManagementService.mine(page, size);
    }

    @GetMapping("/owner/reviews")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).VIEW_OWNER_DASHBOARD)")
    public Page<ManagedReviewResponse> ownerReviews(@RequestParam(defaultValue = "0") int page,
                                                    @RequestParam(defaultValue = "10") int size,
                                                    @RequestParam(required = false) Long venueId) {
        return venueId == null ? reviewManagementService.ownerReviews(page, size)
                : reviewManagementService.ownerVenueReviews(venueId, page, size);
    }

    @PutMapping("/owner/reviews/{id}/status")
    @PreAuthorize("hasRole('OWNER') and hasAuthority(T(com.sporthub.constant.Permissions).MODERATE_REVIEWS) and hasAuthority(T(com.sporthub.constant.Permissions).VIEW_OWNER_DASHBOARD)")
    public ManagedReviewResponse updateOwnerStatus(@PathVariable Long id,
                                                    @Valid @RequestBody UpdateReviewStatusRequest request) {
        return reviewManagementService.updateOwnerStatus(id, request.status());
    }

    @GetMapping("/admin/reviews")
    @PreAuthorize("hasRole('ADMIN') and hasAuthority(T(com.sporthub.constant.Permissions).MODERATE_REVIEWS)")
    public Page<ManagedReviewResponse> adminReviews(@RequestParam(defaultValue = "0") int page,
                                                    @RequestParam(defaultValue = "10") int size,
                                                    @RequestParam(required = false) Long venueId) {
        return venueId == null ? reviewManagementService.adminReviews(page, size)
                : reviewManagementService.adminVenueReviews(venueId, page, size);
    }

    @PutMapping("/admin/reviews/{id}/status")
    @PreAuthorize("hasRole('ADMIN') and hasAuthority(T(com.sporthub.constant.Permissions).MODERATE_REVIEWS)")
    public ManagedReviewResponse updateStatus(@PathVariable Long id,
                                               @Valid @RequestBody UpdateReviewStatusRequest request) {
        return reviewManagementService.updateStatus(id, request.status());
    }
}
