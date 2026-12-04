package com.sporthub.service;

import com.sporthub.exception.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import java.math.BigDecimal;
import java.time.*;

@RequiredArgsConstructor
public final class PlatformSettlement {
    private final JdbcTemplate jdbc;

    public void settle(
            long id,
            BigDecimal amount,
            String currency,
            String reference,
            String invoiceReference,
            long actor) {
        var identity =
                jdbc.queryForList("SELECT contract_id FROM platform_invoices WHERE id=?", id);
        if (identity.isEmpty()) throw new ResourceNotFoundException("Không tìm thấy hóa đơn.");
        long contract = ((Number) identity.getFirst().get("contract_id")).longValue();
        var c =
                jdbc.queryForMap(
                        "SELECT * FROM owner_platform_contracts WHERE id=? FOR UPDATE", contract);
        var i = jdbc.queryForMap("SELECT * FROM platform_invoices WHERE id=? FOR UPDATE", id);
        String ref = reference == null ? "" : reference.strip();
        if (ref.isBlank() || ref.length() > 100)
            throw new IllegalArgumentException("Nhập mã giao dịch ngân hàng hợp lệ.");
        if (amount == null
                || amount.signum() < 0
                || ((BigDecimal) i.get("amount_due")).compareTo(amount) != 0
                || !currency.equals(c.get("currency")))
            throw new ConflictException("Số tiền hoặc loại tiền không khớp hóa đơn.");
        if (invoiceReference != null && !invoiceReference.equals(i.get("transfer_reference")))
            throw new ConflictException("Mã hóa đơn không khớp.");
        var prior =
                jdbc.queryForList(
                        "SELECT invoice_id,amount,currency FROM platform_payments WHERE provider_ref=?",
                        ref);
        if (!prior.isEmpty()) {
            var payment = prior.getFirst();
            if (((Number) payment.get("invoice_id")).longValue() == id
                    && amount.compareTo((BigDecimal) payment.get("amount")) == 0
                    && currency.equals(payment.get("currency"))
                    && "PAID".equals(i.get("status"))) return;
            throw new ConflictException("Mã giao dịch đã được đối soát cho hóa đơn khác.");
        }
        var now = LocalDateTime.now(ZoneOffset.UTC);
        if (!"UNPAID".equals(i.get("status"))
                || !java.util.List.of("PENDING_PAYMENT", "ACTIVE").contains(c.get("status"))
                || !ContractScope.contractDate(c.get("term_end_at")).isAfter(now))
            throw new ConflictException("Hóa đơn hoặc hợp đồng không còn nhận đối soát.");
        if ("PENDING_PAYMENT".equals(c.get("status"))) {
            if (c.get("approved_by_admin_id") == null)
                throw new ConflictException("Hợp đồng chưa được duyệt.");
            var earlier =
                    jdbc.queryForObject(
                            "SELECT COUNT(*) FROM platform_invoices WHERE contract_id=? AND period_start_at<? AND status<>'PAID'",
                            Long.class,
                            contract,
                            i.get("period_start_at"));
            if (earlier > 0)
                throw new ConflictException("Cần đối soát hóa đơn đầu tiên trước khi kích hoạt.");
        }
        try {
            jdbc.update(
                    "INSERT INTO platform_payments(invoice_id,amount,currency,provider_ref,verified_by,verified_at) VALUES(?,?,?,?,?,?)",
                    id,
                    amount,
                    currency,
                    ref,
                    actor,
                    now);
        } catch (org.springframework.dao.DuplicateKeyException ex) {
            throw new ConflictException(
                    "Mã giao dịch hoặc hóa đơn đã được đối soát. Hãy tải lại lịch sử.");
        }
        jdbc.update("UPDATE platform_invoices SET status='PAID' WHERE id=?", id);
        jdbc.update(
                "UPDATE owner_platform_contracts SET status='ACTIVE' WHERE id=? AND status='PENDING_PAYMENT'",
                contract);
    }
}
