package com.sporthub.service;

import com.sporthub.dto.response.ManagedReviewResponse;
import com.sporthub.entity.Review;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.ReviewRepository;
import com.sporthub.security.AuthHelper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ReviewManagementService {
    private final ReviewRepository reviewRepository;
    private final AuthHelper authHelper;
    private final BookingTime bookingTime;

    @Transactional(readOnly = true)
    public Page<ManagedReviewResponse> mine(int page, int size) {
        return reviewRepository
                .findByUserId(authHelper.getCurrentUserId(), BookingService.pageRequest(page, size))
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<ManagedReviewResponse> ownerReviews(int page, int size) {
        return reviewRepository
                .findByCourtVenueOwnerId(
                        authHelper.getCurrentUserId(), BookingService.pageRequest(page, size))
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<ManagedReviewResponse> ownerVenueReviews(long venueId, int page, int size) {
        return reviewRepository
                .findByCourtVenueIdAndCourtVenueOwnerId(
                        venueId,
                        authHelper.getCurrentUserId(),
                        BookingService.pageRequest(page, size))
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<ManagedReviewResponse> adminReviews(int page, int size) {
        requireAdmin();
        return reviewRepository
                .findAll(BookingService.pageRequest(page, size))
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<ManagedReviewResponse> adminVenueReviews(long venueId, int page, int size) {
        requireAdmin();
        return reviewRepository
                .findByCourtVenueId(venueId, BookingService.pageRequest(page, size))
                .map(this::toResponse);
    }

    @Transactional
    public ManagedReviewResponse updateStatus(Long id, String status) {
        requireAdmin();
        return changeStatus(id, status, null);
    }

    @Transactional
    public ManagedReviewResponse updateOwnerStatus(Long id, String status) {
        return changeStatus(id, status, authHelper.getCurrentUserId());
    }

    private ManagedReviewResponse changeStatus(Long id, String status, Long ownerId) {
        if (!"VISIBLE".equals(status) && !"HIDDEN".equals(status)) {
            throw new IllegalArgumentException("Review status must be VISIBLE or HIDDEN");
        }
        Review review =
                reviewRepository
                        .lockById(id)
                        .orElseThrow(() -> new ResourceNotFoundException("Review not found"));
        if (ownerId != null && !ownerId.equals(review.getCourt().getVenue().getOwner().getId())) {
            throw new ForbiddenException("Review belongs to a different venue owner");
        }
        if (!status.equals(review.getStatus())) {
            review.setStatus(status);
            review.setUpdatedAt(
                    bookingTime.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS));
            reviewRepository.save(review);
        }
        return toResponse(review);
    }

    @Transactional
    public ManagedReviewResponse edit(
            Long id, com.sporthub.dto.request.UpdateReviewRequest request) {
        Review review =
                reviewRepository
                        .lockById(id)
                        .orElseThrow(() -> new ResourceNotFoundException("Review not found"));
        if (!review.getUser().getId().equals(authHelper.getCurrentUserId()))
            throw new ForbiddenException("Only the author can edit this review");
        if (request.rating() == null
                || request.rating() < 1
                || request.rating() > 5
                || request.comment() != null && request.comment().length() > 2000)
            throw new IllegalArgumentException(
                    "Rating must be 1–5; comment at most 2000 characters");
        if (!java.util.Objects.equals(request.expectedUpdatedAt(), review.getUpdatedAt()))
            throw new com.sporthub.exception.ConflictException(
                    "Review changed; reload before editing");
        review.setRating(request.rating());
        review.setComment(request.comment());
        var updated = bookingTime.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        if (review.getUpdatedAt() != null && !updated.isAfter(review.getUpdatedAt()))
            updated = review.getUpdatedAt().plusNanos(1000);
        review.setUpdatedAt(updated);
        return toResponse(reviewRepository.save(review));
    }

    private void requireAdmin() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || authentication.getAuthorities().stream()
                        .noneMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()))) {
            throw new ForbiddenException("Administrator access required");
        }
    }

    private ManagedReviewResponse toResponse(Review review) {
        return new ManagedReviewResponse(
                review.getId(),
                review.getBooking().getId(),
                review.getCourt().getId(),
                review.getUser().getId(),
                review.getUser().getUsername(),
                review.getRating(),
                review.getComment(),
                review.getStatus(),
                review.getCreatedAt(),
                review.getUpdatedAt(),
                review.getCourt().getVenue().getId(),
                review.getCourt().getVenue().getName(),
                review.getCourt().getName(),
                review.getBooking().getBookingCode());
    }
}
