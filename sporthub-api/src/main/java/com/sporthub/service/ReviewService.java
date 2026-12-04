package com.sporthub.service;

import com.sporthub.dto.request.CreateReviewRequest;
import com.sporthub.dto.response.ReviewResponse;
import com.sporthub.entity.Booking;
import com.sporthub.entity.Court;
import com.sporthub.entity.Review;
import com.sporthub.enums.BookingStatus;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.CourtRepository;
import com.sporthub.repository.ReviewRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ReviewService {
    private final BookingService bookingService;
    private final CourtRepository courtRepository;
    private final ReviewRepository reviewRepository;
    private final BookingTime bookingTime;

    @Transactional
    public ReviewResponse createReview(CreateReviewRequest request) {
        if (request.getRating() == null || request.getRating() < 1 || request.getRating() > 5) {
            throw new IllegalArgumentException("Rating must be from 1 to 5");
        }
        Booking booking = bookingService.lockBooking(request.getBookingId());
        bookingService.requireBooker(booking);
        if (booking.getStatus() != BookingStatus.COMPLETED) {
            throw new ConflictException("Only completed bookings can be reviewed");
        }
        if (booking.getDetails().stream()
                .noneMatch(detail -> detail.getCourt().getId().equals(request.getCourtId()))) {
            throw new ForbiddenException("This court does not belong to your booking");
        }
        if (reviewRepository.existsByBookingId(booking.getId())) {
            throw new ConflictException("This booking already has a review");
        }
        var now = bookingTime.now();
        if (bookingTime.endsAt(booking).isAfter(now)) {
            throw new ConflictException("All booked time slots must end before reviewing");
        }
        Court court =
                courtRepository
                        .findById(request.getCourtId())
                        .orElseThrow(() -> new ResourceNotFoundException("Court not found"));
        Review review = new Review();
        review.setBooking(booking);
        review.setCourt(court);
        review.setUser(booking.getUser());
        review.setRating(request.getRating());
        review.setComment(request.getComment());
        review.setCreatedAt(now);
        return toResponse(reviewRepository.save(review));
    }

    @Transactional(readOnly = true)
    public Page<ReviewResponse> getCourtReviews(Long courtId, int page, int size) {
        if (!courtRepository.existsById(courtId)) {
            throw new ResourceNotFoundException("Court not found");
        }
        return reviewRepository
                .findByCourtIdAndStatus(
                        courtId,
                        "VISIBLE",
                        BookingService.pageRequest(page, size)
                                .withSort(
                                        org.springframework.data.domain.Sort.by(
                                                org.springframework.data.domain.Sort.Direction.DESC,
                                                "createdAt",
                                                "id")))
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public Double getAverageRating(Long courtId) {
        if (!courtRepository.existsById(courtId)) {
            throw new ResourceNotFoundException("Court not found");
        }
        return reviewRepository.averageRating(courtId);
    }

    @Transactional(readOnly = true)
    public com.sporthub.dto.response.VenueRatingResponse getVenueRating(Long venueId) {
        return reviewRepository.venueRating(venueId);
    }

    @Transactional(readOnly = true)
    public java.util.List<com.sporthub.dto.response.CommunityReviewResponse> getCommunityReviews() {
        return reviewRepository.findCommunityReviews(
                org.springframework.data.domain.PageRequest.of(0, 3));
    }

    private ReviewResponse toResponse(Review review) {
        var profile = review.getUser().getProfile();
        String name = profile == null ? null : profile.getFullName();
        return new ReviewResponse(
                review.getId(),
                review.getBooking().getId(),
                review.getCourt().getId(),
                review.getUser().getId(),
                review.getUser().getUsername(),
                review.getRating(),
                review.getComment(),
                review.getCreatedAt(),
                review.getUpdatedAt(),
                name == null || name.isBlank() ? review.getUser().getUsername() : name.strip());
    }
}
