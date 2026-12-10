package com.sporthub.service;

import com.sporthub.dto.request.CreateBookingRequest;
import com.sporthub.dto.request.CustomerCancelBookingRequest;
import com.sporthub.dto.response.AvailableSlotResponse;
import com.sporthub.dto.response.BookingDetailResponse;
import com.sporthub.dto.response.BookingResponse;
import com.sporthub.entity.*;
import com.sporthub.enums.BookingStatus;
import com.sporthub.enums.BookingType;
import com.sporthub.enums.PaymentStatus;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.*;
import com.sporthub.security.AuthHelper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class BookingService {
    private final BookingRepository bookingRepository;
    private final BookingCourtRepository bookingCourtRepository;
    private final TimeSlotRepository timeSlotRepository;
    private final UserRepository userRepository;
    private final PaymentRepository paymentRepository;
    private final BookingAvailabilityService availabilityService;
    private final AuthHelper authHelper;
    private final BookingTime bookingTime;
    private final VoucherService voucherService;
    private final BookingCancellationService cancellationService;
    private final BookingQuoteService quoteService;
    private final BookingRefundRequestRepository refundRequests;

    public record Creation(BookingResponse booking, boolean created) {}

    boolean supportsRefundRequests() {
        return refundRequests.enabled();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BookingResponse createBooking(CreateBookingRequest request) {
        return create(authHelper.getCurrentUserId(), request, false).booking();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Creation createReservation(Long userId, CreateBookingRequest request) {
        return create(userId, request, true);
    }

    static void validateSlots(CreateBookingRequest request) {
        if (request.getTimeSlotIds() == null
                || request.getTimeSlotIds().isEmpty()
                || request.getTimeSlotIds().size() > 48
                || new HashSet<>(request.getTimeSlotIds()).size()
                        != request.getTimeSlotIds().size()) {
            throw new IllegalArgumentException("Choose 1 to 48 distinct time slots");
        }
    }

    private Creation create(Long userId, CreateBookingRequest request, boolean reservation) {
        validateSlots(request);
        if (request.getRevision() != null && request.getExpectedTotal() == null)
            throw new IllegalArgumentException("Revision requires expectedTotal");
        if (new UUID(0, 0).equals(request.getRequestId()))
            throw new IllegalArgumentException("Request ID must not be zero");
        String fingerprint =
                request.getRequestId() == null
                        ? null
                        : BookingRequestIdentity.request(userId, request);
        if (request.getRequestId() != null) {

            User user =
                    userRepository
                            .findLockedById(userId)
                            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
            if (user.getStatus() != com.sporthub.enums.UserStatus.ACTIVE)
                throw new ForbiddenException("Account is inactive");
            var existing =
                    bookingRepository.findByBookingCode(
                            BookingRequestIdentity.code(request.getRequestId()));
            if (existing.isPresent()) {
                Booking prior = existing.get();
                boolean matches =
                        prior.getUser().getId().equals(userId)
                                && (prior.getRequestFingerprint() != null
                                        ? prior.getRequestFingerprint().equals(fingerprint)
                                        : legacyReplay(prior, request));
                if (!matches)
                    throw new ConflictException(
                            "Request ID has already been used for different content");
                return new Creation(toResponse(prior), false);
            }
        }
        if (reservation
                && (request.getBookingDate().equals(java.time.LocalDate.of(9999, 12, 31))
                        || request.getBookingDate().isBefore(bookingTime.now().toLocalDate())))
            throw new IllegalArgumentException("Invalid reservation date");
        Court court =
                bookingCourtRepository
                        .lockById(request.getCourtId())
                        .orElseThrow(() -> new ResourceNotFoundException("Court not found"));
        SportService.requireActive(court.getSport());
        LocalDateTime now = bookingTime.now();
        Map<Long, AvailableSlotResponse> quotes =
                availabilityService
                        .getAvailableSlots(court.getId(), request.getBookingDate())
                        .stream()
                        .collect(
                                Collectors.toMap(
                                        AvailableSlotResponse::getTimeSlotId, Function.identity()));
        List<TimeSlot> slots =
                timeSlotRepository.findAllById(request.getTimeSlotIds()).stream()
                        .sorted(Comparator.comparing(TimeSlot::getStartTime))
                        .toList();
        if (slots.size() != request.getTimeSlotIds().size()) {
            throw new ResourceNotFoundException("One or more time slots do not exist");
        }
        for (int index = 0; index < slots.size(); index++) {
            TimeSlot slot = slots.get(index);
            AvailableSlotResponse quote = quotes.get(slot.getId());
            if (quote == null || !quote.isAvailable()) {
                throw new ConflictException("A selected slot is unavailable or has no valid price");
            }
            if (index > 0 && slot.getStartTime().isBefore(slots.get(index - 1).getEndTime())) {
                throw new IllegalArgumentException("Selected slots overlap each other");
            }
        }
        validateType(
                request, request.getBookingDate().atTime(slots.getFirst().getStartTime()), now);
        Booking booking = new Booking();
        booking.setUser(
                userRepository
                        .findById(userId)
                        .orElseThrow(() -> new ResourceNotFoundException("User not found")));
        booking.setBookingCode(
                request.getRequestId() == null
                        ? "BK-" + UUID.randomUUID()
                        : BookingRequestIdentity.code(request.getRequestId()));
        booking.setRequestFingerprint(fingerprint);
        booking.setBookingDate(request.getBookingDate());
        booking.setBookingType(request.getBookingType());
        booking.setMinPlayers(request.getMinPlayers());
        booking.setMaxPlayers(request.getMaxPlayers());
        booking.setJoinDeadline(request.getJoinDeadline());
        booking.setNote(request.getNote());
        booking.setCreatedAt(now);
        booking.setUpdatedAt(now);
        BigDecimal subtotal = BigDecimal.ZERO;
        for (TimeSlot slot : slots) {
            subtotal =
                    subtotal.add(
                            addPricedSlot(
                                    booking,
                                    court,
                                    slot,
                                    quotes.get(slot.getId()).getPrice(),
                                    now));
        }
        if (subtotal.compareTo(new BigDecimal("9999999999.99")) > 0) {
            throw new IllegalArgumentException("Booking total exceeds the supported amount");
        }
        booking.setSubtotal(subtotal);
        booking.setTotalAmount(subtotal);
        try {
            voucherService.applyVoucher(booking, request.getVoucherCode());
        } catch (ConflictException | ResourceNotFoundException failure) {
            if (request.getExpectedTotal() == null && request.getRevision() == null) throw failure;
            throw new com.sporthub.exception.BookingQuoteChangedException(
                    quoteService.snapshot(booking, request.getVoucherCode(), failure.getMessage()));
        }
        if (request.getExpectedTotal() != null || request.getRevision() != null) {
            var quote = quoteService.snapshot(booking, request.getVoucherCode(), null);
            if ((request.getExpectedTotal() != null
                            && request.getExpectedTotal().compareTo(booking.getTotalAmount()) != 0)
                    || (request.getRevision() != null
                            && !request.getRevision().equals(quote.revision())))
                throw new com.sporthub.exception.BookingQuoteChangedException(quote);
            booking.setQuoteRevision(quote.revision());
        }
        if (!bookingTime.now().isBefore(bookingTime.expiresAt(booking))) {
            throw new ConflictException("Booking hold expired while waiting; please retry");
        }
        Booking saved = bookingRepository.saveAndFlush(booking);
        voucherService.recordUsage(saved);
        return new Creation(toResponse(saved), true);
    }

    BigDecimal addPricedSlot(
            Booking booking, Court court, TimeSlot slot, BigDecimal price, LocalDateTime now) {
        BookingDetail detail = new BookingDetail();
        detail.setBooking(booking);
        detail.setCourt(court);
        detail.setTimeSlot(slot);
        detail.setBookingDate(booking.getBookingDate());
        detail.setUnitPrice(price.setScale(2, RoundingMode.HALF_UP));
        detail.setCreatedAt(now);
        booking.getDetails().add(detail);
        return detail.getUnitPrice();
    }

    private boolean legacyReplay(Booking prior, CreateBookingRequest request) {
        return request.getRevision() == null
                && BookingRequestIdentity.voucher(request.getVoucherCode()) == null
                && request.getMinPlayers() == null
                && request.getMaxPlayers() == null
                && request.getJoinDeadline() == null
                && prior.getBookingType() == request.getBookingType()
                && Objects.equals(prior.getNote(), request.getNote())
                && prior.getBookingDate().equals(request.getBookingDate())
                && request.getExpectedTotal() != null
                && request.getExpectedTotal().compareTo(prior.getTotalAmount()) == 0
                && prior.getDetails().stream()
                        .allMatch(d -> d.getCourt().getId().equals(request.getCourtId()))
                && prior.getDetails().stream()
                        .map(d -> d.getTimeSlot().getId())
                        .sorted()
                        .toList()
                        .equals(request.getTimeSlotIds().stream().sorted().toList());
    }

    static void validateType(CreateBookingRequest request, LocalDateTime start, LocalDateTime now) {
        if (request.getBookingType() == null) {
            throw new IllegalArgumentException("Booking type is required");
        }
        if (request.getBookingType() == BookingType.OPEN_PLAY) {
            if (request.getMinPlayers() == null
                    || request.getMaxPlayers() == null
                    || request.getMinPlayers() < 1
                    || request.getMaxPlayers() < 2
                    || request.getMinPlayers() > request.getMaxPlayers()
                    || request.getJoinDeadline() == null
                    || !request.getJoinDeadline().isAfter(now)
                    || request.getJoinDeadline().isAfter(start)) {
                throw new IllegalArgumentException("Invalid OPEN_PLAY capacity or join deadline");
            }
        } else if (request.getMinPlayers() != null
                || request.getMaxPlayers() != null
                || request.getJoinDeadline() != null) {
            throw new IllegalArgumentException(
                    "PRIVATE bookings must not contain OPEN_PLAY settings");
        }
    }

    @Transactional(readOnly = true)
    public Page<BookingResponse> getMyBookings(int page, int size) {
        return bookingRepository
                .findByUserId(authHelper.getCurrentUserId(), pageRequest(page, size))
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<BookingResponse> getMySingleBookings(int page, int size) {
        return bookingRepository
                .findByUserIdAndBookingGroupIsNull(
                        authHelper.getCurrentUserId(), pageRequest(page, size))
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<BookingResponse> getOwnerBookings(int page, int size) {
        return bookingRepository
                .findByOwnerId(authHelper.getCurrentUserId(), pageRequest(page, size))
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<BookingResponse> getAdminBookings(int page, int size) {
        if (!isAdmin()) {
            throw new ForbiddenException("Administrator access required");
        }
        return bookingRepository.findAll(pageRequest(page, size)).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public BookingResponse getBooking(Long id) {
        Booking booking =
                bookingRepository
                        .findById(id)
                        .orElseThrow(() -> new ResourceNotFoundException("Booking not found"));
        Long userId = authHelper.getCurrentUserId();
        if (!booking.getUser().getId().equals(userId)
                && !isAdmin()
                && !ownsAllCourts(booking, userId)) {
            throw new ForbiddenException("You cannot view this booking");
        }
        return toResponse(booking);
    }

    @Transactional
    public BookingResponse cancelBooking(Long id) {
        return toResponse(cancellationService.cancelByBooker(id));
    }

    @Transactional
    public BookingResponse cancelBooking(Long id, BigDecimal expectedRefundAmount) {
        return toResponse(cancellationService.cancelByBooker(id, expectedRefundAmount));
    }

    @Transactional
    public BookingResponse cancelBookingWithRefund(
            Long id, CustomerCancelBookingRequest request) {
        return toResponse(cancellationService.cancelByBookerWithRefund(id, request));
    }

    @Transactional
    public BookingResponse cancelByCourt(Long id, String reason) {
        return toResponse(cancellationService.cancelByCourt(id, reason));
    }

    @Transactional
    public BookingResponse completeBooking(Long id) {
        Booking booking = lockBooking(id);
        if (!isAdmin() && !ownsAllCourts(booking, authHelper.getCurrentUserId())) {
            throw new ForbiddenException(
                    "Only the court owner or an administrator can complete a booking");
        }
        if (booking.getStatus() != BookingStatus.CONFIRMED
                || bookingTime.now().isBefore(bookingTime.endsAt(booking))
                || !hasCompletedPayment(booking)) {
            throw new ConflictException(
                    "Booking must be paid, confirmed and finished before completion");
        }
        booking.setStatus(BookingStatus.COMPLETED);
        booking.setUpdatedAt(bookingTime.now());
        return toResponse(bookingRepository.save(booking));
    }

    private boolean hasCompletedPayment(Booking booking) {
        return booking.getBookingGroup() == null
                ? paymentRepository.existsByBookingIdAndStatus(
                        booking.getId(), PaymentStatus.COMPLETED)
                : paymentRepository.existsByBookingGroupIdAndStatus(
                        booking.getBookingGroup().getId(), PaymentStatus.COMPLETED);
    }

    static void requireSingleBooking(Booking booking) {
        if (booking.getBookingGroup() != null)
            throw new ConflictException(
                    "Buổi này thuộc lịch đặt cố định. Vui lòng thao tác trên nhóm hoặc liên hệ chủ sân.");
    }

    Booking lockBooking(Long id) {
        return bookingRepository
                .lockById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found"));
    }

    void lockCourtsForPayment(Booking booking) {
        booking.getDetails().stream()
                .map(detail -> detail.getCourt().getId())
                .distinct()
                .sorted()
                .forEach(
                        courtId ->
                                bookingCourtRepository
                                        .lockById(courtId)
                                        .orElseThrow(
                                                () ->
                                                        new ResourceNotFoundException(
                                                                "Court not found")));
        availabilityService.requireNoMatchConflict(booking);
    }

    void requireBooker(Booking booking) {
        if (!booking.getUser().getId().equals(authHelper.getCurrentUserId())) {
            throw new ForbiddenException("Only the person who booked can perform this action");
        }
    }

    private boolean ownsAllCourts(Booking booking, Long userId) {
        return !booking.getDetails().isEmpty()
                && booking.getDetails().stream()
                        .allMatch(
                                detail ->
                                        detail.getCourt()
                                                .getVenue()
                                                .getOwner()
                                                .getId()
                                                .equals(userId));
    }

    private boolean isAdmin() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null
                && authentication.getAuthorities().stream()
                        .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
    }

    static PageRequest pageRequest(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException(
                    "Page must be nonnegative and size between 1 and 100");
        }
        return PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
    }

    BookingResponse toResponse(Booking booking) {
        LocalDateTime now = bookingTime.now();
        LocalDateTime expiry =
                booking.getStatus() == BookingStatus.PENDING
                        ? bookingTime.expiresAt(booking)
                        : null;
        BookingStatus visibleStatus =
                booking.getStatus() == BookingStatus.PENDING && !now.isBefore(expiry)
                        ? BookingStatus.EXPIRED
                        : booking.getStatus();
        List<BookingDetailResponse> details =
                booking.getDetails().stream()
                        .map(
                                detail ->
                                        new BookingDetailResponse(
                                                detail.getCourt().getId(),
                                                detail.getCourt().getName(),
                                                detail.getTimeSlot().getId(),
                                                detail.getTimeSlot().getStartTime(),
                                                detail.getTimeSlot().getEndTime(),
                                                detail.getUnitPrice()))
                        .toList();
        return new BookingResponse(
                booking.getId(),
                booking.getBookingCode(),
                booking.getUser().getId(),
                booking.getBookingDate(),
                booking.getBookingType(),
                visibleStatus,
                booking.getSubtotal(),
                booking.getDiscountAmount(),
                booking.getTotalAmount(),
                booking.getMinPlayers(),
                booking.getMaxPlayers(),
                booking.getJoinDeadline(),
                booking.getNote(),
                booking.getVoucher() == null ? null : booking.getVoucher().getCode(),
                booking.getStatus() == BookingStatus.PENDING ? expiry : null,
                booking.getCreatedAt(),
                details,
                booking.getCancelledBy(),
                booking.getCancelledAt(),
                booking.getCancellationSource(),
                booking.getCancellationReason(),
                booking.getCreatedBy(),
                booking.getBookingGroup() == null ? null : booking.getBookingGroup().getId(),
                booking.getStatus() == BookingStatus.CANCELLED
                        ? refundRequests.findStatus(booking.getId()).orElse(null) : null,
                visibleStatus == BookingStatus.PENDING && booking.getBookingType() == BookingType.PRIVATE
                        && booking.getBookingGroup() == null
                        && refundRequests.usedFreeWindowForOverlap(booking.getId(), booking.getUser().getId()),
                booking.getBookingGroup() == null && !details.isEmpty()
                        && (visibleStatus == BookingStatus.PENDING || (visibleStatus == BookingStatus.CONFIRMED
                                && booking.getBookingType() == BookingType.PRIVATE))
                        && now.isBefore(bookingTime.startsAt(booking)));
    }
}
