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
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.*;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.Semaphore;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import lombok.RequiredArgsConstructor;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdfparser.PDFParser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BookingRefundService {
    private static final int MAX_BILL_BYTES = 4_000_000;
    private static final int MAX_IMAGE_PIXELS = 8_000_000;
    private static final int MAX_PDF_PAGES = 32;
    private static final Semaphore BILL_PARSERS = new Semaphore(2);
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
            LocalDateTime transferredAt, String transactionCode, boolean hasBill,
            String refundReference, LocalDateTime transferStartedAt) {}

    public record Bill(String type, byte[] bytes) {}

    void requireAvailable() {
        if (!requests.enabled()) throw new ConflictException("Schema chưa hỗ trợ hoàn tiền thủ công");
    }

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
                       boolean usedFreeWindow, RefundBankDetails bank, String note, LocalDateTime now,
                       boolean courtCancellation) {
        requireAvailable();
        if (bank == null && !courtCancellation)
            throw new IllegalArgumentException("Vui lòng điền thông tin ngân hàng nhận hoàn tiền");
        if (note == null || note.isBlank()) throw new IllegalArgumentException("Vui lòng nhập lý do hủy");
        var request = new BookingRefundRequest();
        request.setBookingId(booking.getId());
        request.setPaymentId(payment.getId());
        request.setAmount(amount);
        request.setPercentage(percentage);
        request.setPolicyVersion(BookingRefundPolicy.VERSION);
        request.setUsedFreeWindow(usedFreeWindow);
        if (bank == null) {
            request.setStatus(Status.NEEDS_DETAILS);
            request.setCorrectionNote("Sân đã hủy lượt đặt. Vui lòng cung cấp tài khoản nhận hoàn tiền.");
            request.setCorrectionRequestedAt(now);
        } else {
            request.setStatus(Status.PENDING);
            setBank(request, bank);
        }
        request.setCustomerNote(note.strip());
        request.setRequestedAt(now);
        request.setDueAt(moveWorkingTime(now, Duration.ofDays(3)));
        requests.insert(request);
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
            requests.update(request);
        }
        return view(request, true);
    }

    @Transactional
    public View release(long bookingId) {
        var request = locked(bookingId);
        requireProcessing(request);
        request.setStatus(Status.PENDING);
        request.setHandledBy(null);
        requests.update(request);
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
        requests.update(request);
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
        requests.update(request);
        return view(request, false);
    }

    @Transactional
    public View beginTransfer(long bookingId) {
        var request = locked(bookingId);
        if (request.getStatus() == Status.RECONCILING) {
            if (request.isLegacyTransfer()) throw wrongStatus();
            requireHandler(request);
            return view(request, true);
        }
        requireProcessing(request);
        if (request.getBankName() == null || request.getAccountNumber() == null || request.getAccountHolder() == null)
            throw wrongStatus();
        request.setStatus(Status.RECONCILING);
        request.setTransferStartedAt(time.now());
        requests.update(request);
        return view(request, true);
    }

    @Transactional
    public View confirm(long bookingId, String transactionCode, LocalDateTime transferredAt,
                        BigDecimal amount, MultipartFile file) {
        var request = locked(bookingId);
        var payment = payments.findById(request.getPaymentId()).orElseThrow(() -> missing());
        String reference = transactionCode == null ? "" : transactionCode.strip().toUpperCase(Locale.ROOT);
        if (!reference.matches("[A-Z0-9][A-Z0-9._:/-]{0,99}"))
            throw new IllegalArgumentException("Nhập mã giao dịch ngân hàng hợp lệ, tối đa 100 ký tự");
        if (request.getStatus() == Status.REFUNDED) {
            if (reference.equals(payment.getRefundTransactionCode())
                    && amount != null && amount.compareTo(payment.getRefundedAmount()) == 0
                    && Objects.equals(transferredAt, payment.getRefundedAt())) return view(request, true);
            throw wrongStatus();
        }
        if (request.getStatus() != Status.RECONCILING) throw wrongStatus();
        var earliestTransfer = request.isLegacyTransfer() ? request.getRequestedAt() : request.getTransferStartedAt();
        if (earliestTransfer == null) throw wrongStatus();
        var now = time.now();
        if (transferredAt == null
                || transferredAt.isBefore(earliestTransfer.withSecond(0).withNano(0))
                || transferredAt.isAfter(now) || amount == null || amount.compareTo(request.getAmount()) != 0) {
            throw new IllegalArgumentException("Thời điểm và số tiền chuyển phải hợp lệ");
        }
        if (payment.getStatus() != PaymentStatus.COMPLETED
                || payment.getRefundTransactionCode() != null
                || payment.getRefundedAmount().signum() != 0
                || request.getAmount().compareTo(payment.getAmount()) > 0) throw wrongStatus();
        if (payments.existsByRefundTransactionCode(reference))
            throw new ConflictException("Mã giao dịch ngân hàng đã được ghi nhận");
        Bill bill = readBill(file);
        payment.setRefundedAmount(request.getAmount());
        payment.setRefundedAt(transferredAt);
        payment.setRefundTransactionCode(reference);
        payment.setStatus(request.getAmount().compareTo(payment.getAmount()) == 0
                ? PaymentStatus.REFUNDED : PaymentStatus.PARTIALLY_REFUNDED);
        if ("REFUND_REQUIRED".equals(payment.getReconciliationReason())) payment.setReconciliationReason(null);
        payment.setUpdatedAt(now);
        request.setBillType(bill.type());
        request.setStatus(Status.REFUNDED);
        request.setConfirmedAt(now);
        request.setConfirmedBy(auth.getCurrentUserId());
        requests.update(request);
        requests.saveBill(bookingId, bill.bytes());
        return view(request, true);
    }

    public Bill bill(long bookingId, boolean admin) {
        if (!admin) requireCustomer(bookingId);
        var request = find(bookingId);
        if (request.getStatus() != Status.REFUNDED || request.getBillType() == null) throw missing();
        byte[] bytes = requests.readBill(bookingId);
        if (bytes == null) throw missing();
        return new Bill(request.getBillType(), bytes);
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
        boolean handledByMe = admin && Objects.equals(request.getHandledBy(), auth.getCurrentUserId());
        boolean revealBank = handledByMe && request.getStatus() == Status.RECONCILING
                && request.getTransferStartedAt() != null && !request.isLegacyTransfer();
        return new View(request.getBookingId(), request.getPaymentId(), request.getAmount(),
                request.getPercentage(), request.getStatus(), request.getBankName(),
                account == null ? null : account.substring(Math.max(0, account.length() - 4)), revealBank ? account : null,
                revealBank ? request.getAccountHolder() : null, request.getCustomerNote(),
                request.getCorrectionNote(), request.getRequestedAt(), request.getDueAt(),
                request.getStatus() != Status.NEEDS_DETAILS && request.getStatus() != Status.REFUNDED
                        && !time.now().isBefore(request.getDueAt()),
                handledByMe,
                request.getConfirmedAt(), completed == null ? null : completed.getRefundedAt(),
                completed == null ? null : completed.getRefundTransactionCode(), request.getBillType() != null,
                "SH-RF-" + request.getPaymentId(), request.getTransferStartedAt());
    }

    private static void setBank(BookingRefundRequest request, RefundBankDetails bank) {
        request.setBankName(bank.bankName().strip());
        request.setAccountNumber(bank.accountNumber());
        request.setAccountHolder(bank.accountHolder().strip());
    }

    private static Bill readBill(MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() > MAX_BILL_BYTES)
            throw new IllegalArgumentException("Bill bắt buộc và tối đa 4 MB");
        if (!BILL_PARSERS.tryAcquire())
            throw new ConflictException("Đang kiểm tra chứng từ khác. Vui lòng thử lại.");
        try {
            byte[] bytes = file.getBytes();
            if (startsWith(bytes, 0x25, 0x50, 0x44, 0x46, 0x2d)) {
                try (var input = new RandomAccessReadBuffer(bytes);
                        var document = new PDFParser(input).parse(false)) {
                    int pages = document.getNumberOfPages();
                    if (!document.isEncrypted() && pages > 0 && pages <= MAX_PDF_PAGES) {
                        for (int page = 0; page < pages; page++) document.getPage(page).getMediaBox();
                        return new Bill("application/pdf", bytes);
                    }
                }
            }
            if (startsWith(bytes, 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a))
                return readImage("image/png", bytes);
            if (startsWith(bytes, 0xff, 0xd8, 0xff)) return readImage("image/jpeg", bytes);
        } catch (IOException | RuntimeException failure) {
            throw new IllegalArgumentException("Chứng từ bị lỗi hoặc vượt quá giới hạn");
        } finally {
            BILL_PARSERS.release();
        }
        throw new IllegalArgumentException("Chứng từ phải là PDF, PNG hoặc JPEG hợp lệ");
    }

    private static Bill readImage(String type, byte[] bytes) throws IOException {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("Image reader unavailable");
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width < 1 || height < 1 || (long) width * height > MAX_IMAGE_PIXELS)
                    throw new IOException("Image dimensions exceed limit");
                reader.addIIOReadWarningListener((source, warning) -> {
                    throw new IllegalArgumentException("Invalid image stream");
                });
                reader.read(0).flush();
                return new Bill(type, bytes);
            } finally {
                reader.dispose();
            }
        }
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
