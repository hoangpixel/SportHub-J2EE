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
        return reviewRepository.findByUserId(authHelper.getCurrentUserId(),
                BookingService.pageRequest(page, size)).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<ManagedReviewResponse> ownerReviews(int page, int size) {
        return reviewRepository.findByCourtVenueOwnerId(authHelper.getCurrentUserId(),
                BookingService.pageRequest(page, size)).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<ManagedReviewResponse> adminReviews(int page, int size) {
        requireAdmin();
        return reviewRepository.findAll(BookingService.pageRequest(page, size)).map(this::toResponse);
    }

    @Transactional
    public ManagedReviewResponse updateStatus(Long id, String status) {
        requireAdmin();
        if (!"VISIBLE".equals(status) && !"HIDDEN".equals(status)) {
            throw new IllegalArgumentException("Review status must be VISIBLE or HIDDEN");
        }
        Review review = reviewRepository.lockById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Review not found"));
        if (!status.equals(review.getStatus())) {
            review.setStatus(status);
            review.setUpdatedAt(bookingTime.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS));
            reviewRepository.save(review);
        }
        return toResponse(review);
    }

    private void requireAdmin() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || authentication.getAuthorities().stream()
                .noneMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()))) {
            throw new ForbiddenException("Administrator access required");
        }
    }

    private ManagedReviewResponse toResponse(Review review) {
        return new ManagedReviewResponse(review.getId(), review.getBooking().getId(),
                review.getCourt().getId(), review.getUser().getId(), review.getUser().getUsername(),
                review.getRating(), review.getComment(), review.getStatus(),
                review.getCreatedAt(), review.getUpdatedAt());
    }
}
