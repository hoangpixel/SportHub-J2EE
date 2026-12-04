package com.sporthub.service;

import com.sporthub.dto.response.DashboardResponse;
import com.sporthub.dto.response.TopCourtResponse;
import com.sporthub.repository.BookingDetailRepository;
import com.sporthub.enums.BookingStatus;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.repository.BookingRepository;
import com.sporthub.repository.PaymentRepository;
import com.sporthub.repository.ReviewRepository;
import com.sporthub.security.AuthHelper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.math.BigDecimal;
import java.util.List;

@Service
@RequiredArgsConstructor
public class DashboardService {
    private final BookingRepository bookingRepository;
    private final PaymentRepository paymentRepository;
    private final ReviewRepository reviewRepository;
    private final AuthHelper authHelper;
    private final BookingDetailRepository bookingDetailRepository;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DashboardResponse ownerDashboard() {
        return summary(authHelper.getCurrentUserId());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DashboardResponse adminDashboard() {
        requireAdmin();
        return summary(null);
    }

    @Transactional(readOnly = true)
    public List<TopCourtResponse> ownerTopCourts(int limit) {
        return bookingDetailRepository.topCompletedCourts(
                authHelper.getCurrentUserId(), topPage(limit));
    }

    @Transactional(readOnly = true)
    public List<TopCourtResponse> adminTopCourts(int limit) {
        requireAdmin();
        return bookingDetailRepository.topCompletedCourts(null, topPage(limit));
    }

    private PageRequest topPage(int limit) {
        if (limit < 1 || limit > 100) {
            throw new IllegalArgumentException("Limit must be between 1 and 100");
        }
        return PageRequest.of(0, limit);
    }

    private void requireAdmin() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || authentication.getAuthorities().stream()
                        .noneMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()))) {
            throw new ForbiddenException("Administrator access required");
        }
    }

    private DashboardResponse summary(Long ownerId) {
        BigDecimal revenue = paymentRepository.revenueForDashboard(ownerId);
        return new DashboardResponse(
                bookingRepository.countForDashboard(ownerId, null),
                bookingRepository.countForDashboard(ownerId, BookingStatus.COMPLETED),
                revenue == null ? BigDecimal.ZERO : revenue,
                reviewRepository.countForDashboard(ownerId),
                reviewRepository.ratingForDashboard(ownerId),
                paymentRepository.monthlyRevenueForDashboard(ownerId, PageRequest.of(0, 12)),
                zeroIfNull(paymentRepository.grossRevenueForDashboard(ownerId)),
                zeroIfNull(paymentRepository.refundedForDashboard(ownerId)));
    }

    private BigDecimal zeroIfNull(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
