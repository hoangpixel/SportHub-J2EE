package com.sporthub.controller;

import com.sporthub.dto.request.RefundBankDetails;
import com.sporthub.service.BookingRefundService;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class BookingRefundController {
    private static final String CUSTOMER =
            "hasAuthority(T(com.sporthub.constant.Permissions).VIEW_OWN_BOOKINGS)";
    private static final String ADMIN =
            "hasRole('ADMIN') and hasAuthority(T(com.sporthub.constant.Permissions).VIEW_PAYMENTS)"
                    + " and hasAuthority(T(com.sporthub.constant.Permissions).REFUND_PAYMENT)";
    private final BookingRefundService refunds;

    @GetMapping("/bookings/{id}/refund")
    @PreAuthorize(CUSTOMER)
    public ResponseEntity<BookingRefundService.View> customer(@PathVariable long id) {
        return privateView(refunds.customerView(id));
    }

    @PutMapping("/bookings/{id}/refund/bank")
    @PreAuthorize(CUSTOMER)
    public ResponseEntity<BookingRefundService.View> correct(
            @PathVariable long id, @Valid @RequestBody RefundBankDetails bank) {
        return privateView(refunds.correct(id, bank));
    }

    @GetMapping("/bookings/{id}/refund/bill")
    @PreAuthorize(CUSTOMER)
    public ResponseEntity<byte[]> customerBill(@PathVariable long id) {
        return download(refunds.bill(id, false));
    }

    @GetMapping("/admin/bookings/{id}/refund")
    @PreAuthorize(ADMIN)
    public ResponseEntity<BookingRefundService.View> admin(@PathVariable long id) {
        return privateView(refunds.adminView(id));
    }

    @PutMapping("/admin/bookings/{id}/refund/claim")
    @PreAuthorize(ADMIN)
    public ResponseEntity<BookingRefundService.View> claim(@PathVariable long id) {
        return privateView(refunds.claim(id));
    }

    @PutMapping("/admin/bookings/{id}/refund/release")
    @PreAuthorize(ADMIN)
    public ResponseEntity<BookingRefundService.View> release(@PathVariable long id) {
        return privateView(refunds.release(id));
    }

    public record Correction(String reason) {}

    @PutMapping("/admin/bookings/{id}/refund/correction")
    @PreAuthorize(ADMIN)
    public ResponseEntity<BookingRefundService.View> correction(
            @PathVariable long id, @RequestBody Correction request) {
        return privateView(refunds.requestCorrection(id, request.reason()));
    }

    @PutMapping("/admin/bookings/{id}/refund/begin-transfer")
    @PreAuthorize(ADMIN)
    public ResponseEntity<BookingRefundService.View> beginTransfer(@PathVariable long id) {
        return privateView(refunds.beginTransfer(id));
    }

    @PostMapping(value = "/admin/bookings/{id}/refund/confirm", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(ADMIN)
    public ResponseEntity<BookingRefundService.View> confirm(
            @PathVariable long id, @RequestParam String transactionCode,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime transferredAt,
            @RequestParam BigDecimal amount, @RequestPart("bill") MultipartFile bill) {
        return privateView(refunds.confirm(id, transactionCode, transferredAt, amount, bill));
    }

    @GetMapping("/admin/bookings/{id}/refund/bill")
    @PreAuthorize(ADMIN)
    public ResponseEntity<byte[]> adminBill(@PathVariable long id) {
        return download(refunds.bill(id, true));
    }

    private static ResponseEntity<BookingRefundService.View> privateView(BookingRefundService.View view) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(view);
    }

    private static ResponseEntity<byte[]> download(BookingRefundService.Bill bill) {
        String extension = switch (bill.type()) {
            case "application/pdf" -> ".pdf";
            case "image/png" -> ".png";
            default -> ".jpg";
        };
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(bill.type()))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=refund-bill" + extension)
                .header("X-Content-Type-Options", "nosniff")
                .body(bill.bytes());
    }
}
