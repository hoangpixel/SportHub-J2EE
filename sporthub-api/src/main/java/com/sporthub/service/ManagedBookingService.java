package com.sporthub.service;

import com.sporthub.dto.request.CreateBookingRequest;
import com.sporthub.dto.response.*;
import com.sporthub.entity.User;
import com.sporthub.enums.UserStatus;
import com.sporthub.exception.*;
import com.sporthub.repository.*;
import com.sporthub.security.AuthHelper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ManagedBookingService {
    private final BookingService bookings;
    private final BookingQuoteService quotes;
    private final BookingRepository repository;
    private final UserRepository users;
    private final AuthHelper auth;

    private void requireAdmin() {
        var a =
                org.springframework.security.core.context.SecurityContextHolder.getContext()
                        .getAuthentication();
        if (a == null
                || java.util.List.of("ROLE_ADMIN", "MANAGE_BOOKINGS", "CREATE_BOOKING").stream()
                        .anyMatch(
                                grant ->
                                        a.getAuthorities().stream()
                                                .noneMatch(v -> grant.equals(v.getAuthority()))))
            throw new ForbiddenException("Admin with CREATE_BOOKING and MANAGE_BOOKINGS required");
    }

    private User customer(Long id) {
        return users.findLockedById(id)
                .filter(u -> u.getStatus() == UserStatus.ACTIVE)
                .orElseThrow(() -> new ResourceNotFoundException("Active customer not found"));
    }

    @Transactional(readOnly = true)
    public java.util.List<java.util.Map<String, Object>> options(String search) {
        requireAdmin();
        String keyword = search == null ? "" : search.strip();
        if (keyword.length() > 100)
            throw new IllegalArgumentException("Search at most 100 characters");
        return users
                .findAll(
                        (root, query, cb) ->
                                cb.and(
                                        cb.equal(root.get("status"), UserStatus.ACTIVE),
                                        cb.like(
                                                cb.lower(root.get("username")),
                                                "%"
                                                        + keyword.toLowerCase(java.util.Locale.ROOT)
                                                        + "%")),
                        org.springframework.data.domain.PageRequest.of(
                                0, 30, org.springframework.data.domain.Sort.by("id")))
                .stream()
                .map(
                        u ->
                                java.util.Map.<String, Object>of(
                                        "id", u.getId(), "username", u.getUsername()))
                .toList();
    }

    @Transactional
    public BookingQuoteResponse quote(Long customerId, CreateBookingRequest request) {
        requireAdmin();
        customer(customerId);
        return quotes.quoteFor(customerId, request);
    }

    @Transactional
    public BookingService.Creation create(Long customerId, CreateBookingRequest request) {
        requireAdmin();
        customer(customerId);
        if (request.getExpectedTotal() == null
                || request.getRevision() == null
                || request.getRequestId() == null)
            throw new IllegalArgumentException(
                    "Confirm quote and supply requestId before creating on behalf");
        var created = bookings.createReservation(customerId, request);
        var booking = repository.lockById(created.booking().id()).orElseThrow();
        Long actor = auth.getCurrentUserId();
        if (!created.created() && !actor.equals(booking.getCreatedBy()))
            throw new ConflictException("Request ID belongs to another operator");
        booking.setCreatedBy(actor);
        repository.save(booking);
        return new BookingService.Creation(bookings.toResponse(booking), created.created());
    }
}
