package com.sporthub.controller;

import com.sporthub.dto.request.CreateReviewRequest;
import com.sporthub.dto.response.ReviewResponse;
import com.sporthub.service.ReviewService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ReviewController {
    private final ReviewService reviewService;
    private final com.sporthub.service.ReviewManagementService reviewManagementService;

    @PutMapping("/reviews/{id}")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).CREATE_REVIEW)")
    public com.sporthub.dto.response.ManagedReviewResponse edit(
            @PathVariable Long id,
            @Valid @RequestBody com.sporthub.dto.request.UpdateReviewRequest request) {
        return reviewManagementService.edit(id, request);
    }

    @GetMapping("/venues/{venueId}/rating")
    public com.sporthub.dto.response.VenueRatingResponse venueRating(@PathVariable Long venueId) {
        return reviewService.getVenueRating(venueId);
    }

    @PostMapping("/reviews")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).CREATE_REVIEW)")
    public ReviewResponse create(@Valid @RequestBody CreateReviewRequest request) {
        return reviewService.createReview(request);
    }

    @GetMapping("/reviews/public/latest")
    public java.util.List<com.sporthub.dto.response.CommunityReviewResponse> latest() {
        return reviewService.getCommunityReviews();
    }

    @GetMapping("/courts/{courtId}/reviews")
    public Page<ReviewResponse> byCourt(
            @PathVariable Long courtId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return reviewService.getCourtReviews(courtId, page, size);
    }

    @GetMapping("/courts/{courtId}/rating")
    public Double average(@PathVariable Long courtId) {
        return reviewService.getAverageRating(courtId);
    }
}
