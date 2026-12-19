package com.sporthub.service;

import com.sporthub.enums.BookingStatus;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.repository.BookingRepository;
import com.sporthub.repository.PaymentRepository;
import com.sporthub.repository.ReviewRepository;
import com.sporthub.security.AuthHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DashboardServiceTest {
    @Mock private BookingRepository bookingRepository;
    @Mock private PaymentRepository paymentRepository;
    @Mock private ReviewRepository reviewRepository;
    @Mock private AuthHelper authHelper;
    @Mock private com.sporthub.repository.BookingDetailRepository bookingDetailRepository;
    @InjectMocks private DashboardService dashboardService;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void ownerQueriesOnlyTheirOwnDataAndEmptyRevenueBecomesZero() {
        when(authHelper.getCurrentUserId()).thenReturn(2L);
        var response = dashboardService.ownerDashboard();
        assertEquals(BigDecimal.ZERO, response.revenue());
        verify(bookingRepository).countForDashboard(2L, null);
        verify(bookingRepository).countForDashboard(2L, BookingStatus.COMPLETED);
        verify(paymentRepository).revenueForDashboard(2L);
        verify(reviewRepository).ratingForDashboard(2L);
    }

    @Test
    void nonAdminCannotQueryGlobalDashboard() {
        assertThrows(ForbiddenException.class, () -> dashboardService.adminDashboard());
        verifyNoInteractions(bookingRepository, paymentRepository, reviewRepository);
    }

    @Test
    void adminQueriesGlobalData() {
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new UsernamePasswordAuthenticationToken(
                                "admin",
                                "unused",
                                List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        dashboardService.adminDashboard();
        verify(bookingRepository).countForDashboard(null, null);
        verify(paymentRepository).revenueForDashboard(null);
        verifyNoInteractions(authHelper);
    }

    @Test
    void ownerTopCourtsUseAuthenticatedOwnerAndBoundedLimit() {
        when(authHelper.getCurrentUserId()).thenReturn(2L);
        when(bookingDetailRepository.topCompletedCourts(
                        2L, org.springframework.data.domain.PageRequest.of(0, 5)))
                .thenReturn(List.of());
        assertTrue(dashboardService.ownerTopCourts(5).isEmpty());
        verify(bookingDetailRepository)
                .topCompletedCourts(2L, org.springframework.data.domain.PageRequest.of(0, 5));
        assertThrows(IllegalArgumentException.class, () -> dashboardService.ownerTopCourts(0));
        assertThrows(IllegalArgumentException.class, () -> dashboardService.ownerTopCourts(101));
    }

    @Test
    void nonAdminCannotQueryGlobalTopCourts() {
        assertThrows(ForbiddenException.class, () -> dashboardService.adminTopCourts(5));
        verifyNoInteractions(bookingDetailRepository);
    }

    @Test
    void adminTopCourtsUseGlobalScope() {
        SecurityContextHolder.getContext()
                .setAuthentication(
                        new UsernamePasswordAuthenticationToken(
                                "admin",
                                "unused",
                                List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        when(bookingDetailRepository.topCompletedCourts(
                        null, org.springframework.data.domain.PageRequest.of(0, 5)))
                .thenReturn(List.of());
        assertTrue(dashboardService.adminTopCourts(5).isEmpty());
        verifyNoInteractions(authHelper);
    }
}
