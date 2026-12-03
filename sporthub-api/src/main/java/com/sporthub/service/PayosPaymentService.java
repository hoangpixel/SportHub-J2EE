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
import java.util.Objects;

@Service @RequiredArgsConstructor
public class PayosPaymentService {
    private final PayosGateway gateway;
    private final BookingService bookings;
    private final BookingRepository bookingRepository;
    private final PaymentRepository payments;
    private final PayosWebhookEventRepository events;
    private final BookingTime time;
    private final VoucherService vouchers;
    private final PlatformTransactionManager transactionManager;
    private final SecureRandom random = new SecureRandom();

    public record Receipt(Long id, Long bookingId, PaymentStatus status, BigDecimal amount, Long orderCode,
                          String checkoutUrl, String qrCode, LocalDateTime expiresAt, String reconciliationReason) {}

    public Receipt start(Long bookingId) {
        gateway.requireEnabled();
        var tx = new TransactionTemplate(transactionManager);
        tx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
        // Commit the stable order before the network request. Lost responses always recover this order.
        tx.executeWithoutResult(status -> {
            Booking booking = bookings.lockBooking(bookingId); bookings.requireBooker(booking);
            requirePayable(booking);
            Payment existing = payments.findByBookingId(bookingId).orElse(null);
            if (existing != null) {
                if (existing.getOrderCode() == null || existing.getReconciliationReason() != null)
                    throw new ConflictException("Giao dịch cần đối soát; không chuyển thêm tiền");
                return;
            }
            BigDecimal amount = booking.getTotalAmount();
            try { if (amount.longValueExact() < 1000 || amount.longValueExact() > Integer.MAX_VALUE) throw new ArithmeticException(); }
            catch (ArithmeticException e) { throw new ConflictException("payOS yêu cầu số nguyên VND từ 1.000 đến 2.147.483.647"); }
            bookings.lockCourtsForPayment(booking); vouchers.lockForPayment(booking);
            if (booking.getDetails().isEmpty()) throw new ConflictException("Booking không có sân");
            var venue = booking.getDetails().getFirst().getCourt().getVenue();
            if (booking.getDetails().stream().anyMatch(d -> !d.getCourt().getVenue().getId().equals(venue.getId())))
                throw new ConflictException("Thanh toán yêu cầu booking thuộc một cơ sở");
            Payment payment = new Payment(); payment.setBooking(booking); payment.setUser(booking.getUser());
            payment.setPaymentMethod(PaymentMethod.BANK_TRANSFER); payment.setAmount(amount); payment.setStatus(PaymentStatus.PENDING);
            // .NET reference uses [10^14,10^15). Java uses [10^15,2*10^15), below JS safe integer limit.
            payment.setOrderCode(1_000_000_000_000_000L + random.nextLong(1_000_000_000_000_000L));
            payment.setProviderExpiresAt(time.expiresAt(booking));
            payment.setRevenueOwnerId(venue.getOwner().getId()); payment.setRevenueVenueId(venue.getId());
            payment.setCreatedAt(time.now()); payment.setUpdatedAt(time.now()); payments.saveAndFlush(payment);
        });
        return tx.execute(status -> {
            Booking booking = bookings.lockBooking(bookingId); bookings.requireBooker(booking);
            Payment payment = payments.findByBookingId(bookingId).orElseThrow();
            // A webhook may have completed the same payment while the client retried.
            if (payment.getStatus() == PaymentStatus.COMPLETED) return receipt(payment);
            requirePayable(booking);
            if (payment.getReconciliationReason() != null) throw new ConflictException("Giao dịch cần đối soát; không chuyển thêm tiền");
            if (payment.getPaymentLinkId() == null) {
                long expiry = payment.getProviderExpiresAt().atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toEpochSecond();
                JsonNode link = gateway.create(payment.getOrderCode(), payment.getAmount().longValueExact(), expiry, bookingId);
                String id = link.path("paymentLinkId").asText(), url = link.path("checkoutUrl").asText();
                if (!link.path("orderCode").isIntegralNumber() || link.path("orderCode").longValue() != payment.getOrderCode()
                        || link.path("amount").decimalValue().compareTo(payment.getAmount()) != 0 || !id.matches("[a-zA-Z0-9-]{1,100}")
                        || !url.equals("https://pay.payos.vn/web/" + id))
                    throw new ConflictException("Link payOS không khớp giao dịch; cần đối soát");
                payment.setPaymentLinkId(id); payment.setCheckoutUrl(url); payment.setQrCode(link.path("qrCode").asText(null));
                payment.setUpdatedAt(time.now()); payments.save(payment);
            }
            return receipt(payment);
        });
    }
    public Receipt get(Long bookingId) {
        return new TransactionTemplate(transactionManager).execute(status -> {
            Booking booking = bookings.lockBooking(bookingId); bookings.requireBooker(booking);
            return payments.findByBookingId(bookingId).map(this::receipt).orElse(null);
        });
    }
    public void webhook(JsonNode envelope) {
        JsonNode data = gateway.verify(envelope);
        if (!data.path("orderCode").isIntegralNumber() || !data.path("orderCode").canConvertToLong()
                || !data.path("amount").isIntegralNumber())
            throw new IllegalArgumentException("Invalid payOS order or amount");
        Long order = data.path("orderCode").longValue();
        // Unknown orders include .NET orders and the provider's registration probe. Never mutate another system.
        Payment found = payments.findByOrderCode(order).orElse(null);
        if (found == null) return;
        var tx = new TransactionTemplate(transactionManager);
        tx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.executeWithoutResult(status -> {
            Booking booking = bookings.lockBooking(found.getBooking().getId());
            Payment payment = payments.findByOrderCode(order).orElseThrow();
            String eventId = PayosGateway.sign(PayosGateway.canonical(data), "sporthub-payos-event-v1");
            if (events.existsById(eventId)) return;
            String reference = data.path("reference").asText();
            BigDecimal amount = data.path("amount").decimalValue();
            String reason = null;
            boolean receipt = false;
            if (!Objects.equals(payment.getPaymentLinkId(), data.path("paymentLinkId").asText())) reason = "LINK_MISMATCH";
            else if (!"00".equals(data.path("code").asText()) || !"VND".equals(data.path("currency").asText())) reason = "PROVIDER_NOT_SUCCESS";
            else if (reference.isBlank() || reference.length() > 100 || amount.signum() <= 0 || amount.precision() > 12) reason = "INVALID_RECEIPT";
            else if (events.existsByPaymentIdAndReference(payment.getId(), reference)) reason = "REFERENCE_REPLAY";
            else {
                receipt = true;
                payment.setReceivedAmount(payment.getReceivedAmount().add(amount));
                if (amount.compareTo(payment.getAmount()) != 0 || payment.getReceivedAmount().compareTo(payment.getAmount()) != 0) reason = "AMOUNT_MISMATCH";
                else if (payment.getStatus() != PaymentStatus.PENDING) reason = "EXTRA_TRANSFER";
                else if (payment.getReconciliationReason() != null) reason = "RECONCILIATION_REQUIRED";
                else if (booking.getStatus() != BookingStatus.PENDING || !time.now().isBefore(payment.getProviderExpiresAt())) reason = "LATE_OR_CANCELLED";
                else {
                    try { bookings.lockCourtsForPayment(booking); vouchers.lockForPayment(booking); }
                    catch (ConflictException | ResourceNotFoundException conflict) { reason = "COURT_OR_VOUCHER_UNAVAILABLE"; }
                    if (reason == null && !time.now().isBefore(time.expiresAt(booking))) reason = "LATE_OR_CANCELLED";
                    if (reason == null) {
                        payment.setStatus(PaymentStatus.COMPLETED); payment.setPaidAt(time.now());
                        payment.setTransactionCode("PAYOS-" + order); booking.setStatus(BookingStatus.CONFIRMED);
                        booking.setUpdatedAt(time.now()); bookingRepository.save(booking);
                    }
                }
            }
            // Keep a confirmed payment confirmed; additional receipts are recorded for reconciliation.
            if (reason != null && !reason.equals("REFERENCE_REPLAY")) payment.setReconciliationReason(reason);
            payment.setUpdatedAt(time.now()); payments.save(payment);
            PayosWebhookEvent event = new PayosWebhookEvent(); event.setId(eventId); event.setPaymentId(payment.getId());
            event.setOrderCode(order); event.setAmount(amount); event.setReference(receipt ? reference : null);
            event.setOutcome(reason == null ? "CONFIRMED" : reason); event.setReceivedAt(time.now()); events.save(event);
        });
    }
    private void requirePayable(Booking booking) {
        if (booking.getStatus() != BookingStatus.PENDING || !time.now().isBefore(time.expiresAt(booking)))
            throw new ConflictException("Booking không còn trong hạn thanh toán");
    }
    private Receipt receipt(Payment p) {
        return new Receipt(p.getId(), p.getBooking().getId(), p.getStatus(), p.getAmount(), p.getOrderCode(),
                p.getCheckoutUrl(), p.getQrCode(), p.getProviderExpiresAt(), p.getReconciliationReason());
    }
}
