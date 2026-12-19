package com.sporthub.controller;

import com.sporthub.exception.*;
import com.sporthub.security.AuthHelper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static com.sporthub.service.ContractScope.contractDate;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
@Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
public class ContractPaymentController {
    private final JdbcTemplate jdbc;
    private final AuthHelper auth;

    private boolean role(Authentication a, String role) {
        return a.getAuthorities().stream().anyMatch(x -> x.getAuthority().equals("ROLE_" + role));
    }

    private Map<String, Object> row(String sql, Object... args) {
        return jdbc.queryForList(sql, args).stream()
                .findFirst()
                .orElseThrow(
                        () ->
                                new ResourceNotFoundException(
                                        "Không tìm thấy dữ liệu trong phạm vi của bạn."));
    }

    @GetMapping("/contracts/receiving-account")
    @PreAuthorize("hasAnyRole('ADMIN','STAFF')")
    public Map<String, Object> receiving() {
        var rows =
                jdbc.queryForList(
                        "SELECT bank_bin,account_number,account_holder FROM contract_receiving_accounts WHERE user_id=?",
                        auth.getCurrentUserId());
        return rows.isEmpty() ? Map.of() : rows.getFirst();
    }

    @PutMapping("/contracts/receiving-account")
    @PreAuthorize("hasAnyRole('ADMIN','STAFF')")
    public void receiving(@Valid @RequestBody Bank request) {
        if (!com.sporthub.service.SupportedBanks.contains(request.bankBin()))
            throw new IllegalArgumentException(
                    "Ngân hàng không hỗ trợ VietQR. Vui lòng chọn ngân hàng trong danh sách thay vì nhập BIN thủ công.");
        long actor = auth.getCurrentUserId();
        row("SELECT id FROM users WHERE id=? AND status='ACTIVE' FOR UPDATE", actor);
        if (request.accountHolder().isBlank()
                || request.accountHolder().chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Tên chủ tài khoản không hợp lệ.");
        if (jdbc.update(
                        "UPDATE contract_receiving_accounts SET bank_bin=?,account_number=?,account_holder=?,updated_at=? WHERE user_id=?",
                        request.bankBin(),
                        request.accountNumber(),
                        request.accountHolder().strip(),
                        LocalDateTime.now(ZoneOffset.UTC),
                        actor)
                == 0)
            jdbc.update(
                    "INSERT INTO contract_receiving_accounts(user_id,bank_bin,account_number,account_holder,updated_at) VALUES(?,?,?,?,?)",
                    actor,
                    request.bankBin(),
                    request.accountNumber(),
                    request.accountHolder().strip(),
                    LocalDateTime.now(ZoneOffset.UTC));
    }

    @GetMapping("/contracts/platform-invoices/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','OWNER')")
    public Map<String, Object> invoice(@PathVariable long id, Authentication actor) {
        var invoice =
                row(
                        """
   SELECT i.*,c.currency,c.status AS contract_status,c.term_end_at,c.owner_user_id,c.approved_by_admin_id,
    COALESCE(c.plan_name_snapshot,p.name) AS plan_name,u.username AS owner_username,
    payment.provider_ref,payment.verified_at,v.username AS verified_by_username
   FROM platform_invoices i JOIN owner_platform_contracts c ON c.id=i.contract_id
   JOIN platform_plans p ON p.id=c.plan_id JOIN users u ON u.id=c.owner_user_id
   LEFT JOIN platform_payments payment ON payment.invoice_id=i.id LEFT JOIN users v ON v.id=payment.verified_by
   WHERE i.id=?
   """
                                + (role(actor, "ADMIN") ? "" : " AND c.owner_user_id=?"),
                        role(actor, "ADMIN")
                                ? new Object[] {id}
                                : new Object[] {id, auth.getCurrentUserId()});
        invoice.put(
                "overdue",
                "UNPAID".equals(invoice.get("status"))
                        && invoice.get("due_at") != null
                        && contractDate(invoice.get("due_at"))
                                .isBefore(LocalDateTime.now(ZoneOffset.UTC)));
        return invoice;
    }

    @PostMapping("/owner/platform-invoices/{id}/vietqr")
    @PreAuthorize("hasRole('OWNER')")
    public Map<String, Object> qr(@PathVariable long id) {

        var identity =
                row(
                        "SELECT c.id FROM owner_platform_contracts c JOIN platform_invoices i ON i.contract_id=c.id WHERE i.id=? AND c.owner_user_id=?",
                        id,
                        auth.getCurrentUserId());
        var c =
                row(
                        "SELECT * FROM owner_platform_contracts WHERE id=? FOR UPDATE",
                        identity.get("id"));
        var i = row("SELECT * FROM platform_invoices WHERE id=? FOR UPDATE", id);
        if (!"UNPAID".equals(i.get("status"))
                || !List.of("PENDING_PAYMENT", "ACTIVE").contains(c.get("status"))
                || !contractDate(c.get("term_end_at")).isAfter(LocalDateTime.now(ZoneOffset.UTC)))
            throw new ConflictException("Hóa đơn không còn nhận thanh toán.");
        var amount = (BigDecimal) i.get("amount_due");
        if (!"VND".equals(c.get("currency"))
                || amount.signum() <= 0
                || amount.stripTrailingZeros().scale() > 0)
            throw new ConflictException("VietQR chỉ hỗ trợ số tiền VND nguyên lớn hơn 0.");
        if (i.get("qr_issued_at") == null) {
            var bank =
                    row(
                            "SELECT bank_bin,account_number,account_holder FROM contract_receiving_accounts WHERE user_id=?",
                            c.get("approved_by_admin_id"));
            if (!com.sporthub.service.SupportedBanks.contains(bank.get("bank_bin")))
                throw new ConflictException(
                        "Admin duyệt hợp đồng đang cấu hình mã ngân hàng không hợp lệ. Vui lòng chọn lại ngân hàng nhận tiền trong phần Hợp đồng.");
            jdbc.update(
                    "UPDATE platform_invoices SET bank_bin=?,bank_account=?,bank_holder=?,qr_issued_at=? WHERE id=?",
                    bank.get("bank_bin"),
                    bank.get("account_number"),
                    bank.get("account_holder"),
                    LocalDateTime.now(ZoneOffset.UTC),
                    id);
            i = row("SELECT * FROM platform_invoices WHERE id=?", id);
        }
        if (!com.sporthub.service.SupportedBanks.contains(i.get("bank_bin")))
            throw new ConflictException(
                    "Hóa đơn đang lưu mã ngân hàng không hợp lệ. Cần Admin kiểm tra và sửa thông tin nhận tiền của hóa đơn trước khi tạo lại QR.");
        String url =
                "https://img.vietqr.io/image/"
                        + i.get("bank_bin")
                        + "-"
                        + i.get("bank_account")
                        + "-compact2.png?amount="
                        + amount.toBigIntegerExact()
                        + "&addInfo="
                        + enc(i.get("transfer_reference"))
                        + "&accountName="
                        + enc(i.get("bank_holder"));
        return Map.of(
                "bankBin",
                i.get("bank_bin"),
                "accountNumber",
                i.get("bank_account"),
                "accountHolder",
                i.get("bank_holder"),
                "amount",
                amount,
                "transferContent",
                i.get("transfer_reference"),
                "qrUrl",
                url);
    }

    private String enc(Object value) {
        return java.net.URLEncoder.encode(
                value.toString(), java.nio.charset.StandardCharsets.UTF_8);
    }

    @GetMapping("/contracts/payroll/{id}/payments")
    @PreAuthorize("hasAnyRole('OWNER','STAFF')")
    public Map<String, Object> salaryHistory(@PathVariable long id, Authentication actor) {
        String column = role(actor, "OWNER") ? "c.owner_user_id" : "c.staff_user_id";
        var period =
                row(
                        "SELECT p.*,c.currency,c.staff_user_id FROM staff_payroll_periods p JOIN owner_staff_contracts c ON c.id=p.staff_contract_id WHERE p.id=? AND "
                                + column
                                + "=?",
                        id,
                        auth.getCurrentUserId());
        var payments =
                jdbc.queryForList(
                        "SELECT y.id,y.amount,y.external_ref,y.verified_at,u.username AS verified_by_username FROM staff_salary_payments y JOIN users u ON u.id=y.verified_by WHERE y.payroll_period_id=? ORDER BY y.verified_at,y.id",
                        id);
        var receipts = new com.sporthub.service.SalaryReceiptService(jdbc);
        receipts.enrich(payments);
        receipts.totals(period, payments);
        period.put(
                "can_acknowledge",
                ((Number) period.get("staff_user_id")).longValue() == auth.getCurrentUserId()
                        && role(actor, "STAFF"));
        var paid =
                payments.stream()
                        .map(x -> (BigDecimal) x.get("amount"))
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
        var remaining = ((BigDecimal) period.get("net_amount")).subtract(paid);
        period.put("payments", payments);
        period.put("paid_amount", paid);
        period.put("remaining_amount", remaining);
        period.put(
                "payment_status",
                remaining.signum() == 0 ? "PAID" : paid.signum() > 0 ? "PARTIAL" : "UNPAID");
        period.put(
                "overdue",
                remaining.signum() > 0
                        && contractDate(period.get("due_at"))
                                .isBefore(LocalDateTime.now(ZoneOffset.UTC)));

        var bank =
                jdbc.queryForList(
                        "SELECT bank_bin,account_number,account_holder FROM contract_receiving_accounts WHERE user_id=?",
                        period.get("staff_user_id"));
        period.put("receiving_account", bank.isEmpty() ? Map.of() : bank.getFirst());
        return period;
    }

    @GetMapping("/contracts/payment-history")
    @PreAuthorize("hasAnyRole('ADMIN','OWNER','STAFF')")
    public Map<String, Object> history(Authentication actor) {
        long user = auth.getCurrentUserId();
        var platform =
                role(actor, "STAFF") && !role(actor, "ADMIN") && !role(actor, "OWNER")
                        ? List.of()
                        : jdbc.queryForList(
                                """
   SELECT p.id,p.invoice_id,p.amount,p.currency,p.provider_ref,p.verified_at,v.username AS verified_by_username,
    u.username AS owner_username,COALESCE(c.plan_name_snapshot,plan.name) AS plan_name
   FROM platform_payments p JOIN platform_invoices i ON i.id=p.invoice_id JOIN owner_platform_contracts c ON c.id=i.contract_id
   JOIN platform_plans plan ON plan.id=c.plan_id JOIN users u ON u.id=c.owner_user_id JOIN users v ON v.id=p.verified_by
   """
                                        + (role(actor, "ADMIN") ? "" : " WHERE c.owner_user_id=?")
                                        + " ORDER BY p.verified_at DESC,p.id DESC",
                                role(actor, "ADMIN") ? new Object[] {} : new Object[] {user});
        List<Map<String, Object>> salary =
                role(actor, "ADMIN")
                        ? List.of()
                        : jdbc.queryForList(
                                """
   SELECT y.id,y.payroll_period_id,y.amount,c.currency,y.external_ref,y.verified_at,s.username AS staff_username,
    o.username AS owner_username,v.username AS verified_by_username
   FROM staff_salary_payments y JOIN staff_payroll_periods p ON p.id=y.payroll_period_id
   JOIN owner_staff_contracts c ON c.id=p.staff_contract_id JOIN users s ON s.id=c.staff_user_id
   JOIN users o ON o.id=c.owner_user_id JOIN users v ON v.id=y.verified_by
   WHERE
   """
                                        + (role(actor, "OWNER")
                                                ? " c.owner_user_id=?"
                                                : " c.staff_user_id=?")
                                        + " ORDER BY y.verified_at DESC,y.id DESC",
                                user);
        new com.sporthub.service.SalaryReceiptService(jdbc).enrich(salary);
        return Map.of("platform", platform, "salary", salary);
    }

    @PostMapping("/staff/salary-payments/{id}/receipt")
    @PreAuthorize("hasRole('STAFF')")
    public void receipt(@PathVariable long id, @Valid @RequestBody Receipt request) {
        new com.sporthub.service.SalaryReceiptService(jdbc)
                .respond(id, auth.getCurrentUserId(), request.status(), request.note());
    }

    public record Receipt(
            @NotNull @Pattern(regexp = "CONFIRMED|DISPUTED") String status,
            @Size(max = 500) String note) {}

    public record Bank(
            @NotNull @Pattern(regexp = "[0-9]{6}") String bankBin,
            @NotNull @Pattern(regexp = "[0-9]{1,34}") String accountNumber,
            @NotBlank @Size(max = 150) String accountHolder) {}
}
