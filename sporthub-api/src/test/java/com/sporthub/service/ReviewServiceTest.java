package com.sporthub.service;

import com.sporthub.dto.request.CreateReviewRequest;
import com.sporthub.entity.Booking;
import com.sporthub.enums.BookingStatus;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.repository.CourtRepository;
import com.sporthub.repository.ReviewRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static com.sporthub.service.BookingTestData.NOW;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ReviewServiceTest {
    @Mock private BookingService bookingService;
    @Mock private CourtRepository courtRepository;
    @Mock private ReviewRepository reviewRepository;
    @Mock private BookingTime bookingTime;
    @InjectMocks private ReviewService reviewService;

    private CreateReviewRequest request() {
        CreateReviewRequest request = new CreateReviewRequest();
        request.setBookingId(1L);
        request.setCourtId(1L);
        request.setRating(5);
        request.setComment("Good court");
        return request;
    }

    private Booking completedBooking() {
        Booking booking = BookingTestData.booking();
        booking.setStatus(BookingStatus.COMPLETED);
        when(bookingService.lockBooking(1L)).thenReturn(booking);
        return booking;
    }

    @Test
    void completedBookingCanBeReviewed() {
        Booking booking = completedBooking();
        when(courtRepository.findById(1L))
                .thenReturn(Optional.of(booking.getDetails().getFirst().getCourt()));
        when(bookingTime.now()).thenReturn(NOW);
        when(bookingTime.endsAt(booking)).thenReturn(NOW);
        when(reviewRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        assertEquals(5, reviewService.createReview(request()).rating());
        verify(bookingService).requireBooker(booking);
    }

    @Test
    void confirmedBookingCannotBeReviewedEvenAfterPayment() {
        Booking booking = BookingTestData.booking();
        booking.setStatus(BookingStatus.CONFIRMED);
        when(bookingService.lockBooking(1L)).thenReturn(booking);
        assertThrows(ConflictException.class, () -> reviewService.createReview(request()));
        verify(reviewRepository, never()).save(any());
    }

    @Test
    void reviewCannotTargetAnUnbookedCourt() {
        completedBooking();
        CreateReviewRequest request = request();
        request.setCourtId(99L);
        assertThrows(ForbiddenException.class, () -> reviewService.createReview(request));
    }

    @Test
    void rejectsDuplicateReview() {
        completedBooking();
        when(reviewRepository.existsByBookingId(1L)).thenReturn(true);
        assertThrows(ConflictException.class, () -> reviewService.createReview(request()));
    }

    @Test
    void rejectsCompletedBookingWhileAnySlotIsStillRunning() {
        Booking booking = completedBooking();
        when(bookingTime.now()).thenReturn(NOW);
        when(bookingTime.endsAt(booking)).thenReturn(NOW.plusMinutes(1));
        assertThrows(ConflictException.class, () -> reviewService.createReview(request()));
        verify(reviewRepository, never()).save(any());
    }

    @Test
    void rejectsInvalidRating() {
        CreateReviewRequest request = request();
        request.setRating(6);
        assertThrows(IllegalArgumentException.class, () -> reviewService.createReview(request));
        verifyNoInteractions(bookingService, reviewRepository);
    }

    @Test
    void publicListingUsesOnlyVisibleReviews() {
        when(courtRepository.existsById(1L)).thenReturn(true);
        when(reviewRepository.findByCourtIdAndStatus(eq(1L), eq("VISIBLE"), any()))
                .thenReturn(org.springframework.data.domain.Page.empty());
        assertTrue(reviewService.getCourtReviews(1L, 0, 10).isEmpty());
        verify(reviewRepository)
                .findByCourtIdAndStatus(
                        1L,
                        "VISIBLE",
                        BookingService.pageRequest(0, 10)
                                .withSort(
                                        org.springframework.data.domain.Sort.by(
                                                org.springframework.data.domain.Sort.Direction.DESC,
                                                "createdAt",
                                                "id")));
    }
}
