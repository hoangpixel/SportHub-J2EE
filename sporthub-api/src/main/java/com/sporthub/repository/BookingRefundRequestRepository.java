package com.sporthub.repository;

import com.sporthub.config.DevelopmentV13Bootstrap;
import com.sporthub.entity.BookingRefundRequest;
import com.sporthub.entity.BookingRefundRequest.Status;
import java.time.LocalDateTime;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class BookingRefundRequestRepository {
    private final JdbcTemplate jdbc;
    private final Environment environment;

    public boolean enabled() {
        return DevelopmentV13Bootstrap.refundsAvailable(environment);
    }

    public Optional<Status> findStatus(Long bookingId) {
        if (!enabled()) return Optional.empty();
        return jdbc.query("""
                SELECT CASE WHEN COALESCE(transfer_workflow, FALSE)=FALSE AND status<>'REFUNDED'
                            THEN 'RECONCILING' ELSE status END
                FROM booking_refund_requests WHERE booking_id=?
                """,
                (row, index) -> Status.valueOf(row.getString(1)), bookingId).stream().findFirst();
    }

    public boolean usedFreeWindowForOverlap(Long bookingId, Long userId) {
        if (!enabled()) return false;
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM booking_refund_requests r
                    JOIN bookings b ON b.id=r.booking_id
                    JOIN booking_details prev ON prev.booking_id=r.booking_id
                    JOIN booking_details cur ON prev.court_id=cur.court_id AND prev.booking_date=cur.booking_date
                    JOIN time_slots prev_slot ON prev_slot.id=prev.time_slot_id
                    JOIN time_slots cur_slot ON cur_slot.id=cur.time_slot_id
                    WHERE cur.booking_id=? AND b.user_id=? AND r.used_free_window=TRUE
                      AND prev_slot.start_time<cur_slot.end_time AND prev_slot.end_time>cur_slot.start_time
                )
                """, Boolean.class, bookingId, userId));
    }

    public Optional<BookingRefundRequest> findById(long bookingId) {
        if (!enabled()) return Optional.empty();
        return jdbc.query("""
                SELECT booking_id, payment_id, amount, percentage, status, bank_name, account_number, account_holder,
                       customer_note, correction_note, requested_at, due_at, correction_requested_at, handled_by,
                       transfer_started_at, confirmed_at, confirmed_by, bill_type, transfer_workflow
                FROM booking_refund_requests WHERE booking_id=?
                """, (row, index) -> {
                    var request = new BookingRefundRequest();
                    request.setBookingId(row.getLong("booking_id"));
                    request.setPaymentId(row.getLong("payment_id"));
                    request.setAmount(row.getBigDecimal("amount"));
                    request.setPercentage(row.getInt("percentage"));
                    request.setLegacyTransfer(!row.getBoolean("transfer_workflow"));
                    request.setStatus(Status.valueOf(row.getString("status")));
                    if (request.isLegacyTransfer() && request.getStatus() != Status.REFUNDED)
                        request.setStatus(Status.RECONCILING);
                    request.setBankName(row.getString("bank_name"));
                    request.setAccountNumber(row.getString("account_number"));
                    request.setAccountHolder(row.getString("account_holder"));
                    request.setCustomerNote(row.getString("customer_note"));
                    request.setCorrectionNote(row.getString("correction_note"));
                    request.setRequestedAt(row.getObject("requested_at", LocalDateTime.class));
                    request.setDueAt(row.getObject("due_at", LocalDateTime.class));
                    request.setCorrectionRequestedAt(row.getObject("correction_requested_at", LocalDateTime.class));
                    request.setHandledBy(row.getObject("handled_by", Long.class));
                    request.setTransferStartedAt(row.getObject("transfer_started_at", LocalDateTime.class));
                    request.setConfirmedAt(row.getObject("confirmed_at", LocalDateTime.class));
                    request.setConfirmedBy(row.getObject("confirmed_by", Long.class));
                    request.setBillType(row.getString("bill_type"));
                    return request;
                }, bookingId).stream().findFirst();
    }

    public void insert(BookingRefundRequest request) {
        jdbc.update("""
                INSERT INTO booking_refund_requests (
                    booking_id, payment_id, amount, percentage, policy_version, used_free_window, status,
                    bank_name, account_number, account_holder, customer_note, correction_note,
                    requested_at, due_at, correction_requested_at, transfer_workflow
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, TRUE)
                """, request.getBookingId(), request.getPaymentId(), request.getAmount(), request.getPercentage(),
                request.getPolicyVersion(), request.isUsedFreeWindow(), request.getStatus().name(),
                request.getBankName(), request.getAccountNumber(), request.getAccountHolder(), request.getCustomerNote(),
                request.getCorrectionNote(), request.getRequestedAt(), request.getDueAt(), request.getCorrectionRequestedAt());
    }

    public void update(BookingRefundRequest request) {
        jdbc.update("""
                UPDATE booking_refund_requests SET status=?, bank_name=?, account_number=?, account_holder=?,
                    correction_note=?, due_at=?, correction_requested_at=?, handled_by=?, transfer_started_at=?,
                    confirmed_at=?, confirmed_by=?, bill_type=?
                WHERE booking_id=?
                """, request.getStatus().name(), request.getBankName(), request.getAccountNumber(),
                request.getAccountHolder(), request.getCorrectionNote(), request.getDueAt(),
                request.getCorrectionRequestedAt(), request.getHandledBy(), request.getTransferStartedAt(),
                request.getConfirmedAt(), request.getConfirmedBy(), request.getBillType(), request.getBookingId());
    }

    public void saveBill(long bookingId, byte[] bytes) {
        jdbc.update("UPDATE booking_refund_requests SET bill=? WHERE booking_id=?", bytes, bookingId);
    }

    public byte[] readBill(long bookingId) {
        return jdbc.queryForObject("SELECT bill FROM booking_refund_requests WHERE booking_id=?",
                (row, index) -> row.getBytes(1), bookingId);
    }
}
