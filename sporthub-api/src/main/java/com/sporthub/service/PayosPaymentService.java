package com.sporthub.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.sporthub.entity.*;
import com.sporthub.enums.*;
import com.sporthub.exception.*;
import com.sporthub.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.*;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class PayosPaymentService {
    private static final ZoneId BOOKING_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final String EVENT_NAMESPACE = "sporthub-payos-event-v1";
    private final PayosGateway gateway;
    private final BookingService bookings;
    private final BookingRepository bookingRepository;
    private final RecurringBookingService groups;
    private final RecurringBookingNotifications notifications;
    private final PaymentRepository payments;
    private final PayosWebhookEventRepository events;
    private final BookingTime time;
    private final VoucherService vouchers;
    private final PlatformTransactionManager transactionManager;
    private final SecureRandom random = new SecureRandom();

    public record Receipt(
            Long id,
            Long bookingId,
            PaymentStatus status,
            BigDecimal amount,
            Long orderCode,
            String checkoutUrl,
            String qrCode,
            LocalDateTime expiresAt,
            String reconciliationReason,
            Long bookingGroupId) {}

    public Receipt start(Long bookingId) {
        gateway.requireEnabled();
        var tx = paymentTransaction();

        tx.executeWithoutResult(
                status -> {
                    Booking booking = bookings.lockBooking(bookingId);
                    bookings.requireBooker(booking);
                    BookingService.requireSingleBooking(booking);
                    requirePayable(booking);
                    Payment existing = payments.findByBookingId(bookingId).orElse(null);
                    if (existing != null) {
                        if (existing.getOrderCode() == null
                                || existing.getReconciliationReason() != null)
                            throw new ConflictException(
                                    "Giao dịch cần đối soát; không chuyển thêm tiền");
                        return;
                    }
                    BigDecimal amount = booking.getTotalAmount();
                    try {
                        if (amount.longValueExact() < 1000
                                || amount.longValueExact() > Integer.MAX_VALUE)
                            throw new ArithmeticException();
                    } catch (ArithmeticException e) {
                        throw new ConflictException(
                                "payOS yêu cầu số nguyên VND từ 1.000 đến 2.147.483.647");
                    }
                    bookings.lockCourtsForPayment(booking);
                    vouchers.lockForPayment(booking);
                    if (booking.getDetails().isEmpty())
                        throw new ConflictException("Booking không có sân");
                    var venue = booking.getDetails().getFirst().getCourt().getVenue();
                    if (booking.getDetails().stream()
                            .anyMatch(d -> !d.getCourt().getVenue().getId().equals(venue.getId())))
                        throw new ConflictException("Thanh toán yêu cầu booking thuộc một cơ sở");
                    Payment payment = new Payment();
                    payment.setBooking(booking);
                    payment.setUser(booking.getUser());
                    payment.setPaymentMethod(PaymentMethod.BANK_TRANSFER);
                    payment.setAmount(amount);
                    payment.setStatus(PaymentStatus.PENDING);

                    payment.setOrderCode(
                            1_000_000_000_000_000L + random.nextLong(1_000_000_000_000_000L));
                    payment.setProviderExpiresAt(time.expiresAt(booking));
                    payment.setRevenueOwnerId(venue.getOwner().getId());
                    payment.setRevenueVenueId(venue.getId());
                    payment.setCreatedAt(time.now());
                    payment.setUpdatedAt(time.now());
                    payments.saveAndFlush(payment);
                });
        return tx.execute(
                status -> {
                    Booking booking = bookings.lockBooking(bookingId);
                    bookings.requireBooker(booking);
                    BookingService.requireSingleBooking(booking);
                    Payment payment = payments.findByBookingId(bookingId).orElseThrow();

                    if (payment.getStatus() == PaymentStatus.COMPLETED) return receipt(payment);
                    requirePayable(booking);
                    if (payment.getReconciliationReason() != null)
                        throw new ConflictException(
                                "Giao dịch cần đối soát; không chuyển thêm tiền");
                    if (payment.getPaymentLinkId() == null) {
                        long expiry =
                                payment.getProviderExpiresAt().atZone(BOOKING_ZONE).toEpochSecond();
                        JsonNode link =
                                gateway.create(
                                        payment.getOrderCode(),
                                        payment.getAmount().longValueExact(),
                                        expiry,
                                        bookingId);
                        bindLink(payment, link);
                    }
                    return receipt(payment);
                });
    }

    private void bindLink(Payment payment, JsonNode link) {
        String id = link.path("paymentLinkId").asText(), url = link.path("checkoutUrl").asText();
        if (!sameOrder(link, payment.getOrderCode())
                || !sameAmount(link.path("amount"), payment.getAmount())
                || !id.matches("[a-zA-Z0-9-]{1,100}")
                || !url.equals("https://pay.payos.vn/web/" + id))
            throw new ConflictException("Link payOS không khớp giao dịch; cần đối soát");
        payment.setPaymentLinkId(id);
        payment.setCheckoutUrl(url);
        payment.setQrCode(link.path("qrCode").asText(null));
        payment.setUpdatedAt(time.now());
        payments.save(payment);
    }

    public Receipt startGroup(Long groupId) {
        gateway.requireEnabled();
        var tx = paymentTransaction();
        Receipt intent =
                tx.execute(
                        status -> {
                            BookingGroup group = groups.lock(groupId);
                            groups.requireBooker(group);
                            Payment existing = payments.findByBookingGroupId(groupId).orElse(null);
                            if (existing != null && existing.getStatus() == PaymentStatus.COMPLETED)
                                return receipt(existing);
                            requirePayable(group);
                            if (existing != null) {
                                if (existing.getReconciliationReason() != null)
                                    throw new ConflictException(
                                            "Giao dịch cần đối soát; không chuyển thêm tiền");
                                return receipt(existing);
                            }
                            Payment payment = new Payment();
                            payment.setBookingGroup(group);
                            payment.setUser(group.getUser());
                            payment.setPaymentMethod(PaymentMethod.BANK_TRANSFER);
                            payment.setAmount(group.getTotalAmount());
                            payment.setStatus(PaymentStatus.PENDING);
                            payment.setOrderCode(
                                    1_000_000_000_000_000L
                                            + random.nextLong(1_000_000_000_000_000L));
                            payment.setProviderExpiresAt(group.getExpiresAt());
                            var venue = group.getCourt().getVenue();
                            payment.setRevenueOwnerId(venue.getOwner().getId());
                            payment.setRevenueVenueId(venue.getId());
                            payment.setCreatedAt(time.now());
                            payment.setUpdatedAt(time.now());
                            return receipt(payments.saveAndFlush(payment));
                        });
        if (intent.checkoutUrl() != null || intent.status() == PaymentStatus.COMPLETED)
            return intent;
        long expiry = intent.expiresAt().atZone(BOOKING_ZONE).toEpochSecond();

        JsonNode link =
                gateway.createForGroup(
                        intent.orderCode(), intent.amount().longValueExact(), expiry, groupId);
        Receipt result =
                tx.execute(
                        status -> {
                            BookingGroup group = groups.lock(groupId);
                            groups.requireBooker(group);
                            Payment payment = payments.findByBookingGroupId(groupId).orElseThrow();
                            if (payment.getPaymentLinkId() == null) bindLink(payment, link);

                            if (group.getStatus() == BookingStatus.CONFIRMED
                                    || (group.getStatus() == BookingStatus.PENDING
                                            && time.now().isBefore(group.getExpiresAt())))
                                return receipt(payment);
                            return null;
                        });
        if (result == null)
            throw new ConflictException("Nhóm đặt sân không còn trong hạn thanh toán");
        return result;
    }

    public Receipt getGroup(Long groupId) {
        return paymentTransaction()
                .execute(
                        status -> {
                            BookingGroup group = groups.lock(groupId);
                            groups.requireBooker(group);
                            return payments.findByBookingGroupId(groupId)
                                    .map(this::receipt)
                                    .orElse(null);
                        });
    }

    private Target lockTarget(Payment payment) {
        return payment.getBookingGroup() != null
                ? new Target(null, groups.lock(payment.getBookingGroup().getId()))
                : new Target(bookings.lockBooking(payment.getBooking().getId()), null);
    }

    private record Target(Booking booking, BookingGroup group) {}

    public Receipt get(Long bookingId) {
        return new TransactionTemplate(transactionManager)
                .execute(
                        status -> {
                            Booking booking = bookings.lockBooking(bookingId);
                            bookings.requireBooker(booking);
                            BookingService.requireSingleBooking(booking);
                            return payments.findByBookingId(bookingId)
                                    .map(this::receipt)
                                    .orElse(null);
                        });
    }

    void reconcile(long paymentId, LocalDateTime cutoff) {
        Payment intent = payments.findById(paymentId).orElse(null);
        if (intent == null || !canReconcile(intent, cutoff)) return;
        long order = intent.getOrderCode();
        String linkId = intent.getPaymentLinkId();

        JsonNode link = gateway.lookup(linkId);
        JsonNode transfers = link.path("transactions");
        if (!sameOrder(link, order)
                || !linkId.equals(link.path("id").textValue())
                || !sameAmount(link.path("amount"), intent.getAmount())
                || !transfers.isArray()
                || transfers.size() != 1) return;

        JsonNode transfer = transfers.get(0);
        JsonNode transferAmount = transfer.path("amount");
        String reference = transfer.path("reference").textValue();
        LocalDateTime paidAt = providerPaidAt(transfer.path("transactionDateTime").textValue());
        if (!transferAmount.isIntegralNumber()
                || transferAmount.decimalValue().signum() <= 0
                || transferAmount.decimalValue().precision() > 12
                || !validReference(reference)
                || paidAt == null
                || paidAt.isBefore(intent.getCreatedAt().truncatedTo(ChronoUnit.SECONDS))
                || paidAt.isAfter(time.now().plusSeconds(5))) return;

        BigDecimal received = transferAmount.decimalValue();
        if (!sameAmount(link.path("amountPaid"), received)) return;
        if (received.compareTo(intent.getAmount()) == 0) {
            if (!"PAID".equals(link.path("status").textValue())
                    || !sameAmount(link.path("amountRemaining"), BigDecimal.ZERO)) return;
        } else if (intent.getBookingGroup() == null) {
            return;
        }

        paymentTransaction()
                .executeWithoutResult(
                        status -> {
                            Target target = lockTarget(intent);
                            Payment payment = payments.findById(paymentId).orElse(null);
                            if (payment == null
                                    || !canReconcile(payment, cutoff)
                                    || !Objects.equals(payment.getOrderCode(), order)
                                    || !linkId.equals(payment.getPaymentLinkId())
                                    || payment.getAmount().compareTo(intent.getAmount()) != 0)
                                return;
                            String eventId =
                                    PayosGateway.sign(
                                            "lookup:" + order + ":" + linkId + ":" + reference,
                                            EVENT_NAMESPACE);
                            applyReceipt(
                                    target, payment, eventId, reference, received, null, paidAt);
                        });
    }

    private static boolean canReconcile(Payment payment, LocalDateTime cutoff) {
        return payment.getStatus() == PaymentStatus.PENDING
                && payment.getReconciliationReason() == null
                && payment.getOrderCode() != null
                && payment.getPaymentLinkId() != null
                && payment.getProviderExpiresAt() != null
                && !payment.getProviderExpiresAt()
                        .isBefore(payment.getBookingGroup() == null ? cutoff : cutoff.minusDays(1));
    }

    private static boolean sameOrder(JsonNode link, long expected) {
        JsonNode order = link.path("orderCode");
        return order.isIntegralNumber()
                && order.canConvertToLong()
                && order.longValue() == expected;
    }

    private static boolean sameAmount(JsonNode amount, BigDecimal expected) {
        return amount.isIntegralNumber() && amount.decimalValue().compareTo(expected) == 0;
    }

    private static boolean validReference(String reference) {
        return reference != null && !reference.isBlank() && reference.length() <= 100;
    }

    private static LocalDateTime providerPaidAt(String value) {
        if (value == null) return null;
        try {
            return OffsetDateTime.parse(value).atZoneSameInstant(BOOKING_ZONE).toLocalDateTime();
        } catch (DateTimeParseException noOffset) {
            try {
                return LocalDateTime.parse(value.replace(' ', 'T'));
            } catch (DateTimeParseException invalid) {
                return null;
            }
        }
    }

    public void webhook(JsonNode envelope) {
        JsonNode data = gateway.verify(envelope);
        if (!data.path("orderCode").isIntegralNumber()
                || !data.path("orderCode").canConvertToLong()
                || !data.path("amount").isIntegralNumber())
            throw new IllegalArgumentException("Invalid payOS order or amount");
        Long order = data.path("orderCode").longValue();

        Payment found = payments.findByOrderCode(order).orElse(null);
        if (found == null) return;
        paymentTransaction()
                .executeWithoutResult(
                        status -> {
                            Target target = lockTarget(found);
                            Payment payment = payments.findByOrderCode(order).orElse(null);

                            String linkId = data.path("paymentLinkId").textValue();
                            if (payment == null
                                    || linkId == null
                                    || !linkId.equals(payment.getPaymentLinkId())) return;
                            String eventId =
                                    PayosGateway.sign(
                                            PayosGateway.canonical(data), EVENT_NAMESPACE);
                            String reference = data.path("reference").asText();
                            BigDecimal amount = data.path("amount").decimalValue();
                            String reason = null;
                            if (!"00".equals(data.path("code").asText())
                                    || !"VND".equals(data.path("currency").asText()))
                                reason = "PROVIDER_NOT_SUCCESS";
                            else if (!validReference(reference)
                                    || amount.signum() <= 0
                                    || amount.precision() > 12) reason = "INVALID_RECEIPT";
                            LocalDateTime paidAt =
                                    target.group() == null
                                            ? null
                                            : providerPaidAt(
                                                    data.path("transactionDateTime").textValue());
                            if (target.group() != null
                                    && reason == null
                                    && (paidAt == null
                                            || paidAt.isBefore(
                                                    payment.getCreatedAt()
                                                            .truncatedTo(ChronoUnit.SECONDS))
                                            || paidAt.isAfter(time.now().plusSeconds(5))))
                                reason = "INVALID_RECEIPT";
                            applyReceipt(
                                    target, payment, eventId, reference, amount, reason, paidAt);
                        });
    }

    private void applyReceipt(
            Target target,
            Payment payment,
            String eventId,
            String reference,
            BigDecimal amount,
            String reason,
            LocalDateTime providerPaidAt) {
        if (events.existsById(eventId)) return;
        boolean receipt = reason == null;
        if (receipt) {
            if (events.existsByPaymentIdAndReference(payment.getId(), reference)) return;
            payment.setReceivedAmount(payment.getReceivedAmount().add(amount));
            reason = resolveReceipt(target, payment, amount, providerPaidAt);
        }

        if (reason != null) payment.setReconciliationReason(reason);
        payment.setUpdatedAt(time.now());
        payments.save(payment);
        PayosWebhookEvent event = new PayosWebhookEvent();
        event.setId(eventId);
        event.setPaymentId(payment.getId());
        event.setOrderCode(payment.getOrderCode());
        event.setAmount(amount);
        event.setReference(receipt ? reference : null);
        event.setOutcome(reason == null ? "CONFIRMED" : reason);
        event.setReceivedAt(time.now());
        events.save(event);
    }

    private String resolveReceipt(
            Target target, Payment payment, BigDecimal amount, LocalDateTime providerPaidAt) {
        if (amount.compareTo(payment.getAmount()) != 0
                || payment.getReceivedAmount().compareTo(payment.getAmount()) != 0)
            return "AMOUNT_MISMATCH";
        if (payment.getStatus() != PaymentStatus.PENDING) return "EXTRA_TRANSFER";
        if (payment.getReconciliationReason() != null) return "RECONCILIATION_REQUIRED";
        if (target.group() != null) return confirmGroup(target.group(), payment, providerPaidAt);
        Booking booking = target.booking();
        if (booking.getStatus() != BookingStatus.PENDING
                || !time.now().isBefore(payment.getProviderExpiresAt())
                || (providerPaidAt != null
                        && !providerPaidAt.isBefore(payment.getProviderExpiresAt())))
            return "LATE_OR_CANCELLED";
        try {
            bookings.lockCourtsForPayment(booking);
            vouchers.lockForPayment(booking);
        } catch (ConflictException | ResourceNotFoundException conflict) {
            return "COURT_OR_VOUCHER_UNAVAILABLE";
        }
        LocalDateTime now = time.now();
        if (!now.isBefore(time.expiresAt(booking))) return "LATE_OR_CANCELLED";

        complete(payment, now);
        booking.setStatus(BookingStatus.CONFIRMED);
        booking.setUpdatedAt(now);
        bookingRepository.save(booking);
        return null;
    }

    private String confirmGroup(BookingGroup group, Payment payment, LocalDateTime providerPaidAt) {
        if (group.getStatus() != BookingStatus.PENDING
                || providerPaidAt == null
                || !providerPaidAt.isBefore(group.getExpiresAt())
                || !time.now().isBefore(group.getExpiresAt())) return "LATE_OR_CANCELLED";
        groups.lockCourt(group.getCourt().getId());
        var children = groups.sessions(group);
        if (children.size() < 2
                || children.stream()
                        .anyMatch(
                                booking ->
                                        booking.getStatus() != BookingStatus.PENDING
                                                || booking.getDetails().isEmpty()))
            return "RECONCILIATION_REQUIRED";
        try {
            children.forEach(bookings::lockCourtsForPayment);
        } catch (ConflictException | ResourceNotFoundException conflict) {
            return "COURT_OR_VOUCHER_UNAVAILABLE";
        }
        LocalDateTime now = time.now();
        if (!now.isBefore(group.getExpiresAt())) return "LATE_OR_CANCELLED";
        complete(payment, now);
        group.setStatus(BookingStatus.CONFIRMED);
        notifications.send(
                group.getUser().getEmail(),
                "Đã xác nhận thanh toán đặt sân cố định",
                group.getId());
        children.forEach(
                booking -> {
                    booking.setStatus(BookingStatus.CONFIRMED);
                    booking.setUpdatedAt(now);
                });
        return null;
    }

    private void complete(Payment payment, LocalDateTime now) {
        payment.setStatus(PaymentStatus.COMPLETED);
        payment.setPaidAt(now);
        payment.setTransactionCode("PAYOS-" + payment.getOrderCode());
    }

    private void requirePayable(BookingGroup group) {
        if (group.getStatus() != BookingStatus.PENDING
                || !time.now().isBefore(group.getExpiresAt()))
            throw new ConflictException("Nhóm đặt sân không còn trong hạn thanh toán");
    }

    private TransactionTemplate paymentTransaction() {
        var tx = new TransactionTemplate(transactionManager);
        tx.setIsolationLevel(
                org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
        return tx;
    }

    private void requirePayable(Booking booking) {
        if (booking.getStatus() != BookingStatus.PENDING
                || !time.now().isBefore(time.expiresAt(booking)))
            throw new ConflictException("Booking không còn trong hạn thanh toán");
    }

    private Receipt receipt(Payment p) {
        return new Receipt(
                p.getId(),
                p.getBooking() == null ? null : p.getBooking().getId(),
                p.getStatus(),
                p.getAmount(),
                p.getOrderCode(),
                p.getCheckoutUrl(),
                p.getQrCode(),
                p.getProviderExpiresAt(),
                p.getReconciliationReason(),
                p.getBookingGroup() == null ? null : p.getBookingGroup().getId());
    }
}
