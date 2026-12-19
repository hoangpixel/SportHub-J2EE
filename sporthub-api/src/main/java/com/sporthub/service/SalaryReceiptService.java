package com.sporthub.service;

import com.sporthub.exception.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

@RequiredArgsConstructor
public final class SalaryReceiptService {
    private final JdbcTemplate jdbc;

    public void respond(long paymentId, long staff, String status, String note) {
        if (!List.of("CONFIRMED", "DISPUTED").contains(status))
            throw new IllegalArgumentException("Phản hồi nhận lương không hợp lệ.");
        String reason = "DISPUTED".equals(status) && note != null ? note.strip() : "";
        if (reason.length() > 500 || ("DISPUTED".equals(status) && reason.isBlank()))
            throw new IllegalArgumentException(
                    "Vui lòng mô tả vấn đề nhận lương (tối đa 500 ký tự).");

        var owned =
                jdbc.queryForList(
                        """
            SELECT y.id FROM staff_salary_payments y JOIN staff_payroll_periods p ON p.id=y.payroll_period_id
            JOIN owner_staff_contracts c ON c.id=p.staff_contract_id WHERE y.id=? AND c.staff_user_id=?
            """,
                        paymentId,
                        staff);
        if (owned.isEmpty())
            throw new ResourceNotFoundException("Không tìm thấy khoản trả lương của bạn.");
        jdbc.queryForMap("SELECT id FROM staff_salary_payments WHERE id=? FOR UPDATE", paymentId);
        var events =
                jdbc.queryForList(
                        "SELECT status,note FROM staff_salary_receipt_events WHERE payment_id=? ORDER BY id",
                        paymentId);
        if (events.stream().anyMatch(e -> "CONFIRMED".equals(e.get("status")))) {
            if ("CONFIRMED".equals(status)) return;
            throw new ConflictException(
                    "Khoản tiền đã được bạn xác nhận nhận đủ. Không thể thay đổi lịch sử xác nhận.");
        }
        var prior = events.stream().filter(e -> status.equals(e.get("status"))).findFirst();
        if (prior.isPresent()) {
            if (reason.equals(prior.get().get("note"))) return;
            throw new ConflictException(
                    "Bạn đã báo vấn đề cho khoản tiền này. Hãy liên hệ chủ sân để đối chiếu; có thể xác nhận khi đã nhận đủ.");
        }
        jdbc.update(
                "INSERT INTO staff_salary_receipt_events(payment_id,staff_user_id,status,note,occurred_at) VALUES(?,?,?,?,?)",
                paymentId,
                staff,
                status,
                reason,
                LocalDateTime.now(ZoneOffset.UTC));
    }

    public void enrich(List<Map<String, Object>> payments) {
        if (payments.isEmpty()) return;
        var ids = payments.stream().map(p -> p.get("id")).toArray();
        String placeholders = String.join(",", Collections.nCopies(ids.length, "?"));
        var events =
                jdbc.queryForList(
                        """
            SELECT e.*,u.username AS staff_username FROM staff_salary_receipt_events e
            JOIN users u ON u.id=e.staff_user_id WHERE e.payment_id IN (
            """
                                + placeholders
                                + ") ORDER BY e.id",
                        ids);
        var grouped = new HashMap<Long, List<Map<String, Object>>>();
        for (var e : events)
            grouped.computeIfAbsent(
                            ((Number) e.get("payment_id")).longValue(), key -> new ArrayList<>())
                    .add(e);
        for (var payment : payments) {
            var history = grouped.getOrDefault(((Number) payment.get("id")).longValue(), List.of());
            payment.put("receipt_events", history);
            var latest = history.isEmpty() ? null : history.getLast();
            payment.put("receipt_status", latest == null ? "PENDING" : latest.get("status"));
            payment.put("receipt_at", latest == null ? null : latest.get("occurred_at"));
            payment.put(
                    "receipt_by_username", latest == null ? null : latest.get("staff_username"));
            payment.put("receipt_note", latest == null ? null : latest.get("note"));
        }
    }

    public void totals(Map<String, Object> period, List<Map<String, Object>> payments) {
        BigDecimal confirmed = BigDecimal.ZERO,
                disputed = BigDecimal.ZERO,
                pending = BigDecimal.ZERO;
        for (var p : payments) {
            var amount = (BigDecimal) p.get("amount");
            switch ((String) p.get("receipt_status")) {
                case "CONFIRMED" -> confirmed = confirmed.add(amount);
                case "DISPUTED" -> disputed = disputed.add(amount);
                default -> pending = pending.add(amount);
            }
        }
        period.put("confirmed_received_amount", confirmed);
        period.put("pending_receipt_amount", pending);
        period.put("disputed_receipt_amount", disputed);
    }
}
