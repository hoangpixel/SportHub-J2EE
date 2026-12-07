package com.sporthub.service;

import com.sporthub.dto.request.RefundBankDetails;
import com.sporthub.entity.Booking;
import com.sporthub.entity.BookingRefundRequest;
import com.sporthub.entity.BookingRefundRequest.Status;
import com.sporthub.entity.Payment;
import com.sporthub.enums.PaymentStatus;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.BookingRefundRequestRepository;
import com.sporthub.repository.BookingRepository;
import com.sporthub.repository.PaymentRepository;
import com.sporthub.security.AuthHelper;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.*;
import java.util.Arrays;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BookingRefundService {
    private static final int MAX_BILL_BYTES = 4_000_000;
    private final BookingRefundRequestRepository requests;
    private final BookingRepository bookings;
    private final PaymentRepository payments;
    private final JdbcTemplate jdbc;
    private final BookingTime time;
    private final AuthHelper auth;

    public record View(
            long bookingId, long paymentId, BigDecimal amount, int percentage, Status status,
            String bankName, String accountLastFour, String accountNumber, String accountHolder,
            String customerNote, String correctionNote, LocalDateTime requestedAt,
            LocalDateTime dueAt, boolean overdue, boolean handledByMe, LocalDateTime confirmedAt,
            LocalDateTime transferredAt, String transactionCode, boolean hasBill) {}

    public record Bill(String type, byte[] bytes) {}

    void requireUnused(long bookingId) {
        boolean used = Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM booking_details d JOIN booking_attendance a
                      ON a.booking_detail_id=d.id
                    WHERE d.booking_id=? AND a.checked_in_at IS NOT NULL
                )
                """, Boolean.class, bookingId));
        if (used) throw new ConflictException("Đơn đã check-in, không thể hủy");
    }

    boolean usedFreeWindow(Booking booking) {
        return requests.usedFreeWindowForOverlap(booking.getId(), booking.getUser().getId());
    }

    @Transactional
    public void create(Booking booking, Payment payment, BigDecimal amount, int percentage,
                       boolean usedFreeWindow, RefundBankDetails bank, String note, LocalDateTime now) {
        if (bank == null) throw new IllegalArgumentException("Vui lòng điền thông tin ngân hàng nhận hoàn tiền");
        if (note == null || note.isBlank()) throw new IllegalArgumentException("Vui lòng nhập lý do hủy");
        var request = new BookingRefundRequest();
        request.setBookingId(booking.getId());
        request.setPaymentId(payment.getId());
        request.setAmount(amount);
        request.setPercentage(percentage);
        request.setPolicyVersion(BookingRefundPolicy.VERSION);
        request.setUsedFreeWindow(usedFreeWindow);
        request.setStatus(Status.PENDING);
        setBank(request, bank);
        request.setCustomerNote(note.strip());
        request.setRequestedAt(now);
        request.setDueAt(moveWorkingTime(now, Duration.ofDays(3)));
        requests.save(request);
    }

    public View customerView(long bookingId) {
        requireCustomer(bookingId);
        return view(find(bookingId), false);
    }

    public View adminView(long bookingId) {
        return view(find(bookingId), true);
    }

    @Transactional
    public View claim(long bookingId) {
        var request = locked(bookingId);
        if (request.getStatus() == Status.PROCESSING) requireHandler(request);
        else {
            if (request.getStatus() != Status.PENDING) throw wrongStatus();
            request.setStatus(Status.PROCESSING);
            request.setHandledBy(auth.getCurrentUserId());
        }
        return view(request, true);
    }

    @Transactional
    public View release(long bookingId) {
        var request = locked(bookingId);
        requireProcessing(request);
        request.setStatus(Status.PENDING);
        request.setHandledBy(null);
        return view(request, true);
    }

    @Transactional
    public View requestCorrection(long bookingId, String note) {
        var request = locked(bookingId);
        requireProcessing(request);
        if (note == null || note.isBlank() || note.length() > 500)
            throw new IllegalArgumentException("Nhập lý do cần sửa, tối đa 500 ký tự");
        request.setStatus(Status.NEEDS_DETAILS);
        request.setCorrectionNote(note.strip());
        request.setCorrectionRequestedAt(time.now());
        request.setHandledBy(null);
        return view(request, true);
    }

    @Transactional
    public View correct(long bookingId, RefundBankDetails bank) {
        var request = locked(bookingId);
        requireCustomer(bookingId);
        if (request.getStatus() != Status.NEEDS_DETAILS) throw wrongStatus();
        setBank(request, bank);
        var remaining = workingTimeBetween(request.getCorrectionRequestedAt(), request.getDueAt());
        request.setDueAt(moveWorkingTime(time.now(), remaining));
        request.setStatus(Status.PENDING);
        request.setCorrectionRequestedAt(null);
        request.setCorrectionNote(null);
        return view(request, false);
    }

    @Transactional
    public View confirm(long bookingId, String transactionCode, LocalDateTime transferredAt,
                        BigDecimal amount, MultipartFile file) {
        var request = locked(bookingId);
        var payment = payments.findById(request.getPaymentId()).orElseThrow(() -> missing());
        String reference = transactionCode == null || transactionCode.isBlank()
                ? "SH-RF-" + payment.getId() : transactionCode.strip();
        if (request.getStatus() == Status.REFUNDED) {
            if (reference.equals(payment.getRefundTransactionCode())
                    && amount != null && amount.compareTo(payment.getRefundedAmount()) == 0
                    && Objects.equals(transferredAt, payment.getRefundedAt())) return view(request, true);
            throw wrongStatus();
        }
        requireProcessing(request);
        var now = time.now();
        if (reference.length() > 100) throw new IllegalArgumentException("Mã giao dịch tối đa 100 ký tự");
        if (transferredAt == null
                || transferredAt.isBefore(request.getRequestedAt().withSecond(0).withNano(0))
                || transferredAt.isAfter(now) || amount == null || amount.compareTo(request.getAmount()) != 0) {
            throw new IllegalArgumentException("Thời điểm và số tiền chuyển phải hợp lệ");
        }
        if (payment.getStatus() != PaymentStatus.COMPLETED
                || payment.getRefundTransactionCode() != null
                || payment.getRefundedAmount().signum() != 0
                || request.getAmount().compareTo(payment.getAmount()) > 0) throw wrongStatus();
        Bill bill = readBill(file);
        payment.setRefundedAmount(request.getAmount());
        payment.setRefundedAt(transferredAt);
        payment.setRefundTransactionCode(reference);
        payment.setStatus(request.getAmount().compareTo(payment.getAmount()) == 0
                ? PaymentStatus.REFUNDED : PaymentStatus.PARTIALLY_REFUNDED);
        if ("REFUND_REQUIRED".equals(payment.getReconciliationReason())) payment.setReconciliationReason(null);
        payment.setUpdatedAt(now);
        request.setBillType(bill.type());
        request.setBill(bill.bytes());
        request.setStatus(Status.REFUNDED);
        request.setConfirmedAt(now);
        return view(request, true);
    }

    public Bill bill(long bookingId, boolean admin) {
        if (!admin) requireCustomer(bookingId);
        var request = find(bookingId);
        if (request.getStatus() != Status.REFUNDED || request.getBill() == null) throw missing();
        return new Bill(request.getBillType(), request.getBill());
    }

    private BookingRefundRequest find(long bookingId) {
        return requests.findById(bookingId).orElseThrow(() -> missing());
    }

    private BookingRefundRequest locked(long bookingId) {
        bookings.lockById(bookingId).orElseThrow(() -> missing());
        return find(bookingId);
    }

    private void requireCustomer(long bookingId) {
        var booking = bookings.findById(bookingId).orElseThrow(() -> missing());
        if (!booking.getUser().getId().equals(auth.getCurrentUserId())) throw missing();
    }

    private void requireHandler(BookingRefundRequest request) {
        if (!Objects.equals(request.getHandledBy(), auth.getCurrentUserId()))
            throw new ForbiddenException("Yêu cầu đang được quản trị viên khác xử lý");
    }

    private void requireProcessing(BookingRefundRequest request) {
        if (request.getStatus() != Status.PROCESSING) throw wrongStatus();
        requireHandler(request);
    }

    private View view(BookingRefundRequest request, boolean admin) {
        Payment completed = request.getStatus() == Status.REFUNDED
                ? payments.findById(request.getPaymentId()).orElseThrow(() -> missing()) : null;
        String account = request.getAccountNumber();
        return new View(request.getBookingId(), request.getPaymentId(), request.getAmount(),
                request.getPercentage(), request.getStatus(), request.getBankName(),
                account.substring(account.length() - 4), admin ? account : null,
                admin ? request.getAccountHolder() : null, request.getCustomerNote(),
                request.getCorrectionNote(), request.getRequestedAt(), request.getDueAt(),
                (request.getStatus() == Status.PENDING || request.getStatus() == Status.PROCESSING)
                        && !time.now().isBefore(request.getDueAt()),
                admin && Objects.equals(request.getHandledBy(), auth.getCurrentUserId()),
                request.getConfirmedAt(), completed == null ? null : completed.getRefundedAt(),
                completed == null ? null : completed.getRefundTransactionCode(), request.getBill() != null);
    }

    private static void setBank(BookingRefundRequest request, RefundBankDetails bank) {
        request.setBankName(bank.bankName().strip());
        request.setAccountNumber(bank.accountNumber());
        request.setAccountHolder(bank.accountHolder().strip());
    }

    private static Bill readBill(MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() > MAX_BILL_BYTES)
            throw new IllegalArgumentException("Bill bắt buộc và tối đa 4 MB");
        try {
            byte[] bytes = file.getBytes();
            if (startsWith(bytes, 0x25, 0x50, 0x44, 0x46, 0x2d)) return new Bill("application/pdf", bytes);
            if (startsWith(bytes, 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a))
                return new Bill("image/png", bytes);
            if (startsWith(bytes, 0xff, 0xd8, 0xff)) return new Bill("image/jpeg", bytes);
        } catch (IOException failure) {
            throw new IllegalArgumentException("Không đọc được bill hoàn tiền");
        }
        throw new IllegalArgumentException("Bill phải là PDF, PNG hoặc JPEG");
    }

    private static boolean startsWith(byte[] bytes, int... signature) {
        byte[] prefix = new byte[signature.length];
        for (int i = 0; i < prefix.length; i++) prefix[i] = (byte) signature[i];
        return bytes.length > prefix.length && Arrays.equals(bytes, 0, prefix.length, prefix, 0, prefix.length);
    }

    private static boolean workingDay(LocalDate date) {
        return date.getDayOfWeek().getValue() <= 5;
    }

    private static Duration workingTimeBetween(LocalDateTime from, LocalDateTime to) {
        Duration result = Duration.ZERO;
        while (from.isBefore(to)) {
            var next = from.toLocalDate().plusDays(1).atStartOfDay();
            if (next.isAfter(to)) next = to;
            if (workingDay(from.toLocalDate())) result = result.plus(Duration.between(from, next));
            from = next;
        }
        return result;
    }

    private static LocalDateTime moveWorkingTime(LocalDateTime from, Duration remaining) {
        while (!remaining.isZero()) {
            var next = from.toLocalDate().plusDays(1).atStartOfDay();
            if (workingDay(from.toLocalDate())) {
                var today = Duration.between(from, next);
                if (remaining.compareTo(today) <= 0) return from.plus(remaining);
                remaining = remaining.minus(today);
            }
            from = next;
        }
        return from;
    }

    private static ResourceNotFoundException missing() {
        return new ResourceNotFoundException("Không tìm thấy yêu cầu hoàn tiền");
    }

    private static ConflictException wrongStatus() {
        return new ConflictException("Yêu cầu hoàn tiền đã đổi trạng thái. Vui lòng tải lại.");
    }
}
