package com.sporthub.service;

import com.sporthub.dto.request.CreateVoucherRequest;
import com.sporthub.dto.request.UpdateVoucherRequest;
import com.sporthub.dto.response.VoucherQuoteResponse;
import com.sporthub.dto.response.VoucherResponse;
import com.sporthub.dto.response.VoucherUsageReportResponse;
import com.sporthub.enums.BookingStatus;
import com.sporthub.entity.Booking;
import com.sporthub.entity.Voucher;
import com.sporthub.entity.VoucherUsage;
import com.sporthub.enums.DiscountType;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.UserRepository;
import com.sporthub.repository.VoucherRepository;
import com.sporthub.repository.VoucherUsageRepository;
import com.sporthub.repository.PaymentRepository;
import com.sporthub.security.AuthHelper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class VoucherService {
    private final VoucherRepository voucherRepository;
    private final VoucherUsageRepository usageRepository;
    private final UserRepository userRepository;
    private final AuthHelper authHelper;
    private final BookingTime bookingTime;
    private final PaymentRepository paymentRepository;

    @Transactional
    public VoucherResponse create(CreateVoucherRequest request) {
        String code = normalizeCode(request.getCode());
        validateTerms(request);
        if (voucherRepository.existsByCodeIgnoreCase(code)) {
            throw new ConflictException("Voucher code already exists");
        }
        Voucher voucher = new Voucher();
        voucher.setCode(code);
        voucher.setCreatedBy(
                userRepository
                        .findById(authHelper.getCurrentUserId())
                        .orElseThrow(() -> new ResourceNotFoundException("User not found")));
        applyTerms(voucher, request);
        voucher.setCreatedAt(bookingTime.now());
        voucher.setUpdatedAt(voucher.getCreatedAt());
        return toResponse(voucherRepository.save(voucher));
    }

    private void validateTerms(CreateVoucherRequest request) {
        if (request.getStartAt() == null
                || request.getEndAt() == null
                || !request.getStartAt().isBefore(request.getEndAt())
                || request.getDiscountType() == null
                || request.getDiscountValue() == null
                || request.getDiscountValue().signum() <= 0
                || (request.getDiscountType() == DiscountType.PERCENTAGE
                        && request.getDiscountValue().compareTo(new BigDecimal("100")) > 0)) {
            throw new IllegalArgumentException("Invalid voucher dates or discount");
        }
    }

    private void applyTerms(Voucher voucher, CreateVoucherRequest request) {
        voucher.setName(request.getName());
        voucher.setDescription(request.getDescription());
        voucher.setDiscountType(request.getDiscountType());
        voucher.setDiscountValue(request.getDiscountValue());
        voucher.setMinOrderAmount(request.getMinOrderAmount());
        voucher.setMaxDiscountAmount(request.getMaxDiscountAmount());
        voucher.setStartAt(request.getStartAt());
        voucher.setEndAt(request.getEndAt());
        voucher.setUsageLimit(request.getUsageLimit());
        voucher.setPerUserLimit(request.getPerUserLimit());
    }

    @Transactional(readOnly = true)
    public VoucherResponse detail(Long id) {
        return toResponse(
                voucherRepository
                        .findById(id)
                        .orElseThrow(() -> new ResourceNotFoundException("Voucher not found")));
    }

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public VoucherResponse update(Long id, UpdateVoucherRequest request) {
        validateTerms(request);
        Voucher voucher =
                voucherRepository
                        .lockById(id)
                        .orElseThrow(() -> new ResourceNotFoundException("Voucher not found"));
        if (!voucher.getCode().equals(normalizeCode(request.getCode())))
            throw new ConflictException(
                    "Voucher code is immutable; create a new voucher for a new code");
        if (!revision(voucher).equals(request.getExpectedRevision()))
            throw new ConflictException("Voucher changed; reload its current terms before editing");
        LocalDateTime now = bookingTime.now();
        if (request.getUsageLimit() != null && request.getUsageLimit() < reserved(id, null, now))
            throw new ConflictException("Total quota cannot be below currently occupied usage");
        if (request.getPerUserLimit() != null
                && !usageRepository
                        .findUsersOverReservedLimit(
                                id,
                                bookingTime.holdCutoff(now),
                                now.toLocalDate(),
                                bookingTime.queryTime(now),
                                request.getPerUserLimit(),
                                org.springframework.data.domain.PageRequest.of(0, 1))
                        .isEmpty())
            throw new ConflictException("Per-user quota cannot be below currently occupied usage");
        applyTerms(voucher, request);
        voucher.setUpdatedAt(now);
        return toResponse(voucherRepository.save(voucher));
    }

    @Transactional(readOnly = true)
    public Page<VoucherResponse> search(int page, int size, String keyword, String status) {
        var paging = BookingService.pageRequest(page, size);
        if (page > Integer.MAX_VALUE / size)
            throw new IllegalArgumentException("Page is too large");
        String term = keyword == null ? "" : keyword.strip();
        if (term.length() > 150
                || status != null && !java.util.Set.of("ACTIVE", "INACTIVE").contains(status))
            throw new IllegalArgumentException("Invalid voucher search");
        String pattern =
                "%"
                        + term.toLowerCase(Locale.ROOT)
                                .replace("!", "!!")
                                .replace("%", "!%")
                                .replace("_", "!_")
                        + "%";
        org.springframework.data.jpa.domain.Specification<Voucher> specification =
                (root, query, cb) -> {
                    var text =
                            cb.or(
                                    cb.like(cb.lower(root.get("code")), pattern, '!'),
                                    cb.like(cb.lower(root.get("name")), pattern, '!'),
                                    cb.like(cb.lower(root.get("description")), pattern, '!'));
                    return status == null
                            ? text
                            : cb.and(text, cb.equal(root.get("status"), status));
                };
        return voucherRepository.findAll(specification, paging).map(this::toResponse);
    }

    private String revision(Voucher voucher) {
        return BookingRequestIdentity.hash(
                java.util.Arrays.asList(
                        voucher.getId(),
                        voucher.getCode(),
                        voucher.getName(),
                        voucher.getDescription(),
                        voucher.getDiscountType(),
                        voucher.getDiscountValue(),
                        voucher.getMinOrderAmount(),
                        voucher.getMaxDiscountAmount(),
                        voucher.getStartAt(),
                        voucher.getEndAt(),
                        voucher.getUsageLimit(),
                        voucher.getPerUserLimit(),
                        voucher.getStatus(),
                        voucher.getUpdatedAt()));
    }

    @Transactional(readOnly = true)
    public Page<VoucherResponse> list(int page, int size) {
        return voucherRepository
                .findAll(BookingService.pageRequest(page, size))
                .map(this::toResponse);
    }

    @Transactional(
            readOnly = true,
            isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public VoucherUsageReportResponse usages(Long id, int page, int size) {
        var paging = BookingService.pageRequest(page, size);
        if (!voucherRepository.existsById(id))
            throw new ResourceNotFoundException("Voucher not found");
        LocalDateTime now = bookingTime.now();
        var rows = usageRepository.findByVoucherId(id, paging);
        var bookingIds = rows.stream().map(row -> row.getBooking().getId()).toList();
        var paidIds =
                bookingIds.isEmpty()
                        ? java.util.Set.<Long>of()
                        : paymentRepository.findConsumedBookingIds(bookingIds);
        long occupied = reserved(id, null, now), consumed = usageRepository.countConsumed(id);
        long inconsistent = usageRepository.countInconsistent(id);
        var entries =
                rows.map(
                        row -> {
                            Booking booking = row.getBooking();
                            String state;
                            if (paidIds.contains(booking.getId())) state = "CONSUMED";
                            else if (booking.getStatus() == BookingStatus.CONFIRMED
                                    || booking.getStatus() == BookingStatus.COMPLETED)
                                state = "INCONSISTENT";
                            else if (booking.getStatus() == BookingStatus.PENDING
                                    && booking.getCreatedAt().isAfter(bookingTime.holdCutoff(now))
                                    && !booking.getBookingDate().isBefore(now.toLocalDate())
                                    && booking.getDetails().stream()
                                            .noneMatch(
                                                    detail ->
                                                            detail.getBookingDate()
                                                                            .equals(
                                                                                    now
                                                                                            .toLocalDate())
                                                                    && !detail.getTimeSlot()
                                                                            .getStartTime()
                                                                            .isAfter(
                                                                                    bookingTime
                                                                                            .queryTime(
                                                                                                    now))))
                                state = "RESERVED";
                            else state = "RELEASED";
                            return new VoucherUsageReportResponse.Entry(
                                    row.getId(),
                                    id,
                                    booking.getId(),
                                    row.getUser().getId(),
                                    row.getUser().getUsername(),
                                    row.getDiscountAmount(),
                                    row.getUsedAt(),
                                    booking.getStatus(),
                                    state);
                        });
        return new VoucherUsageReportResponse(
                entries,
                occupied - consumed - inconsistent,
                consumed,
                rows.getTotalElements() - occupied,
                inconsistent,
                occupied,
                now);
    }

    @Transactional
    public VoucherResponse updateStatus(Long id, String status) {
        if (!"ACTIVE".equals(status) && !"INACTIVE".equals(status)) {
            throw new IllegalArgumentException("Voucher status must be ACTIVE or INACTIVE");
        }
        Voucher voucher =
                voucherRepository
                        .lockById(id)
                        .orElseThrow(() -> new ResourceNotFoundException("Voucher not found"));
        voucher.setStatus(status);
        voucher.setUpdatedAt(bookingTime.now());
        return toResponse(voucherRepository.save(voucher));
    }

    @Transactional(readOnly = true)
    public VoucherQuoteResponse preview(String code, BigDecimal subtotal) {
        validateSubtotal(subtotal);
        Voucher voucher =
                voucherRepository
                        .findByCodeIgnoreCase(normalizeCode(code))
                        .orElseThrow(() -> new ResourceNotFoundException("Voucher not found"));
        validateAvailability(voucher, authHelper.getCurrentUserId(), subtotal, bookingTime.now());
        BigDecimal discount = discount(voucher, subtotal);
        return new VoucherQuoteResponse(
                voucher.getCode(), subtotal, discount, subtotal.subtract(discount));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void applyVoucher(Booking booking, String code) {
        priceVoucher(booking, code);
    }

    @Transactional(
            propagation = Propagation.MANDATORY,
            noRollbackFor = {ConflictException.class, ResourceNotFoundException.class})
    public void applyForQuote(Booking booking, String code) {
        priceVoucher(booking, code);
    }

    private void priceVoucher(Booking booking, String code) {
        if (code == null || code.isBlank()) {
            return;
        }
        Voucher voucher =
                voucherRepository
                        .lockByCode(normalizeCode(code))
                        .orElseThrow(() -> new ResourceNotFoundException("Voucher not found"));
        validateAvailability(
                voucher, booking.getUser().getId(), booking.getSubtotal(), bookingTime.now());
        booking.setVoucher(voucher);
        booking.setDiscountAmount(discount(voucher, booking.getSubtotal()));
        booking.setTotalAmount(booking.getSubtotal().subtract(booking.getDiscountAmount()));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordUsage(Booking booking) {
        if (booking.getVoucher() == null) {
            return;
        }
        VoucherUsage usage = new VoucherUsage();
        usage.setVoucher(booking.getVoucher());
        usage.setUser(booking.getUser());
        usage.setBooking(booking);
        usage.setDiscountAmount(booking.getDiscountAmount());
        usage.setUsedAt(booking.getCreatedAt());
        usageRepository.save(usage);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void lockForPayment(Booking booking) {
        if (booking.getVoucher() != null) {
            voucherRepository
                    .lockById(booking.getVoucher().getId())
                    .orElseThrow(() -> new ResourceNotFoundException("Voucher not found"));
        }
    }

    private void validateAvailability(
            Voucher voucher, Long userId, BigDecimal subtotal, LocalDateTime now) {
        if (!"ACTIVE".equals(voucher.getStatus())
                || now.isBefore(voucher.getStartAt())
                || !now.isBefore(voucher.getEndAt())) {
            throw new ConflictException("Voucher is inactive or outside its valid period");
        }
        BigDecimal minimum =
                voucher.getMinOrderAmount() == null ? BigDecimal.ZERO : voucher.getMinOrderAmount();
        if (subtotal.compareTo(minimum) < 0) {
            throw new ConflictException("Booking does not meet the voucher minimum amount");
        }
        if (voucher.getUsageLimit() != null
                && reserved(voucher.getId(), null, now) >= voucher.getUsageLimit()) {
            throw new ConflictException("Voucher usage limit reached");
        }
        if (voucher.getPerUserLimit() != null
                && reserved(voucher.getId(), userId, now) >= voucher.getPerUserLimit()) {
            throw new ConflictException("Your voucher usage limit has been reached");
        }
    }

    private long reserved(Long voucherId, Long userId, LocalDateTime now) {
        return usageRepository.countReserved(
                voucherId,
                userId,
                bookingTime.holdCutoff(now),
                now.toLocalDate(),
                bookingTime.queryTime(now));
    }

    private BigDecimal discount(Voucher voucher, BigDecimal subtotal) {
        BigDecimal amount =
                voucher.getDiscountType() == DiscountType.PERCENTAGE
                        ? subtotal.multiply(voucher.getDiscountValue())
                                .divide(new BigDecimal("100"))
                        : voucher.getDiscountValue();
        if (voucher.getMaxDiscountAmount() != null) {
            amount = amount.min(voucher.getMaxDiscountAmount());
        }
        return amount.min(subtotal).setScale(2, RoundingMode.HALF_UP);
    }

    private void validateSubtotal(BigDecimal subtotal) {
        if (subtotal == null
                || subtotal.signum() <= 0
                || subtotal.scale() > 2
                || subtotal.compareTo(new BigDecimal("9999999999.99")) > 0) {
            throw new IllegalArgumentException(
                    "Amount must be positive with at most two decimal places");
        }
    }

    private String normalizeCode(String code) {
        if (code == null || !code.strip().toUpperCase(Locale.ROOT).matches("[A-Z0-9_-]{3,50}")) {
            throw new IllegalArgumentException(
                    "Voucher code must contain 3 to 50 letters, digits, underscores or hyphens");
        }
        return code.strip().toUpperCase(Locale.ROOT);
    }

    private VoucherResponse toResponse(Voucher voucher) {
        return new VoucherResponse(
                voucher.getId(),
                voucher.getCode(),
                voucher.getName(),
                voucher.getDescription(),
                voucher.getDiscountType(),
                voucher.getDiscountValue(),
                voucher.getMinOrderAmount(),
                voucher.getMaxDiscountAmount(),
                voucher.getStartAt(),
                voucher.getEndAt(),
                voucher.getUsageLimit(),
                voucher.getPerUserLimit(),
                voucher.getStatus(),
                revision(voucher));
    }
}
