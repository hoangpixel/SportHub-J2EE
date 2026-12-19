package com.sporthub.service;

import com.sporthub.entity.Review;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.ReviewRepository;
import com.sporthub.security.AuthHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Optional;

import static com.sporthub.service.BookingTestData.NOW;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ReviewManagementServiceTest {
    @Mock private ReviewRepository reviewRepository;
    @Mock private AuthHelper authHelper;
    @Mock private BookingTime bookingTime;
    @InjectMocks private ReviewManagementService service;

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private void admin() {
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new UsernamePasswordAuthenticationToken(
                                "admin",
                                "unused",
                                List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
    }

    private Review review() {
        var booking = BookingTestData.booking();
        Review review = new Review();
        review.setId(5L);
        review.setBooking(booking);
        review.setCourt(booking.getDetails().getFirst().getCourt());
        review.setUser(booking.getUser());
        review.setRating(4);
        review.setComment("Original comment");
        review.setCreatedAt(NOW.minusDays(1));
        return review;
    }

    @Test
    void myReviewsUseAuthenticatedUser() {
        when(authHelper.getCurrentUserId()).thenReturn(7L);
        when(reviewRepository.findByUserId(eq(7L), any())).thenReturn(Page.empty());
        assertTrue(service.mine(0, 10).isEmpty());
        verify(reviewRepository).findByUserId(7L, BookingService.pageRequest(0, 10));
    }

    @Test
    void ownerReviewsUseAuthenticatedOwner() {
        when(authHelper.getCurrentUserId()).thenReturn(9L);
        when(reviewRepository.findByCourtVenueOwnerId(eq(9L), any())).thenReturn(Page.empty());
        assertTrue(service.ownerReviews(0, 10).isEmpty());
        verify(reviewRepository).findByCourtVenueOwnerId(9L, BookingService.pageRequest(0, 10));
    }

    @Test
    void listsRejectInvalidPagination() {
        assertThrows(IllegalArgumentException.class, () -> service.mine(-1, 10));
        assertThrows(IllegalArgumentException.class, () -> service.ownerReviews(0, 101));
        verifyNoInteractions(reviewRepository);
    }

    @Test
    void anonymousCannotReadOrModerateAdminReviews() {
        assertThrows(ForbiddenException.class, () -> service.adminReviews(0, 10));
        assertThrows(ForbiddenException.class, () -> service.updateStatus(5L, "HIDDEN"));
        verifyNoInteractions(reviewRepository);
    }

    @Test
    void ownerCannotModerateEvenOwnCourtReview() {
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new UsernamePasswordAuthenticationToken(
                                "owner",
                                "unused",
                                List.of(new SimpleGrantedAuthority("ROLE_OWNER"))));
        assertThrows(ForbiddenException.class, () -> service.updateStatus(5L, "HIDDEN"));
        verifyNoInteractions(reviewRepository);
    }

    @Test
    void adminCanListAllStatuses() {
        admin();
        when(reviewRepository.findAll(any(org.springframework.data.domain.Pageable.class)))
                .thenReturn(Page.empty());
        assertTrue(service.adminReviews(0, 10).isEmpty());
    }

    @Test
    void hidePreservesRatingCommentAndCreationTime() {
        admin();
        Review review = review();
        when(reviewRepository.lockById(5L)).thenReturn(Optional.of(review));
        when(bookingTime.now()).thenReturn(NOW);
        var response = service.updateStatus(5L, "HIDDEN");
        assertEquals("HIDDEN", response.status());
        assertEquals(4, response.rating());
        assertEquals("Original comment", response.comment());
        assertEquals(NOW.minusDays(1), response.createdAt());
        assertEquals(NOW, response.updatedAt());
        verify(reviewRepository).save(review);
    }

    @Test
    void repeatingSameStatusDoesNotRewriteTimestamp() {
        admin();
        Review review = review();
        review.setStatus("HIDDEN");
        review.setUpdatedAt(NOW.minusHours(1));
        when(reviewRepository.lockById(5L)).thenReturn(Optional.of(review));
        assertEquals(NOW.minusHours(1), service.updateStatus(5L, "HIDDEN").updatedAt());
        verify(reviewRepository, never()).save(any());
        verifyNoInteractions(bookingTime);
    }

    @Test
    void moderationTimestampUsesDatabaseMicrosecondPrecision() {
        admin();
        Review review = review();
        when(reviewRepository.lockById(5L)).thenReturn(Optional.of(review));
        when(bookingTime.now()).thenReturn(NOW.withNano(123456789));
        assertEquals(NOW.withNano(123456000), service.updateStatus(5L, "HIDDEN").updatedAt());
        assertEquals(NOW.withNano(123456000), service.updateStatus(5L, "HIDDEN").updatedAt());
        verify(reviewRepository, times(1)).save(review);
    }

    @Test
    void rejectsUnsupportedStatusBeforeDatabaseAccess() {
        admin();
        assertThrows(IllegalArgumentException.class, () -> service.updateStatus(5L, "DELETED"));
        assertThrows(IllegalArgumentException.class, () -> service.updateStatus(5L, null));
        verifyNoInteractions(reviewRepository);
    }

    @Test
    void missingReviewReturnsNotFound() {
        admin();
        when(reviewRepository.lockById(5L)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> service.updateStatus(5L, "VISIBLE"));
    }
}
