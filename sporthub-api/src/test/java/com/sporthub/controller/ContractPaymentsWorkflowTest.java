package com.sporthub.controller;

import com.sporthub.exception.*;
import com.sporthub.security.AuthHelper;
import com.sporthub.service.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.transaction.BeforeTransaction;
import java.time.*;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@JdbcTest(properties = {"spring.flyway.enabled=false", "spring.sql.init.mode=never"})
@Import({
    OwnerContractController.class,
    ContractPaymentController.class,
    ContractPaymentsWorkflowTest.Security.class
})
class ContractPaymentsWorkflowTest {
    @TestConfiguration
    @EnableMethodSecurity
    static class Security {}

    @Autowired JdbcTemplate jdbc;
    @Autowired OwnerContractController contracts;
    @Autowired ContractPaymentController payments;
    @MockBean AuthHelper auth;
    @MockBean ContractScope scope;
    final LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

    TestingAuthenticationToken role(String role, long id) {
        var a = new TestingAuthenticationToken("actor", "unused", "ROLE_" + role);
        SecurityContextHolder.getContext().setAuthentication(a);
        when(auth.getCurrentUserId()).thenReturn(id);
        return a;
    }

    @BeforeTransaction
    void schema() {
        jdbc.execute(
                "CREATE TABLE IF NOT EXISTS users(id BIGINT PRIMARY KEY,username VARCHAR(100),status VARCHAR(20))");
        jdbc.execute("CREATE TABLE IF NOT EXISTS roles(id BIGINT PRIMARY KEY,name VARCHAR(20))");
        jdbc.execute("CREATE TABLE IF NOT EXISTS user_roles(user_id BIGINT,role_id BIGINT)");
        jdbc.execute(
                "CREATE TABLE IF NOT EXISTS platform_plans(id BIGINT AUTO_INCREMENT PRIMARY KEY,code VARCHAR(40),name VARCHAR(150),fee_amount DECIMAL(18,2),billing_cycle VARCHAR(10),currency VARCHAR(3),is_active BOOLEAN DEFAULT TRUE,terms VARCHAR(12000),terms_version VARCHAR(40),terms_hash VARCHAR(64),max_venues INT,max_staff INT)");
        jdbc.execute(
                "CREATE TABLE IF NOT EXISTS owner_platform_contracts(id BIGINT AUTO_INCREMENT PRIMARY KEY,owner_user_id BIGINT,plan_id BIGINT,term_start_at TIMESTAMP,term_end_at TIMESTAMP,agreed_fee DECIMAL(18,2),currency VARCHAR(3),billing_cycle VARCHAR(10),status VARCHAR(24),owner_accepted_at TIMESTAMP,approved_by_admin_id BIGINT,admin_approved_at TIMESTAMP,terms_snapshot VARCHAR(12000),terms_version VARCHAR(40),terms_hash VARCHAR(64),terms_accepted_at TIMESTAMP,max_venues INT,max_staff INT,plan_name_snapshot VARCHAR(150),rejected_by BIGINT,rejected_at TIMESTAMP,terminated_by BIGINT,terminated_at TIMESTAMP)");
        jdbc.execute(
                "CREATE TABLE IF NOT EXISTS platform_invoices(id BIGINT AUTO_INCREMENT PRIMARY KEY,contract_id BIGINT,period_start_at TIMESTAMP,period_end_at TIMESTAMP,amount_due DECIMAL(18,2),status VARCHAR(20),due_at TIMESTAMP,transfer_reference VARCHAR(40) UNIQUE,bank_bin VARCHAR(6),bank_account VARCHAR(34),bank_holder VARCHAR(150),qr_issued_at TIMESTAMP,UNIQUE(contract_id,period_start_at))");
        jdbc.execute(
                "CREATE TABLE IF NOT EXISTS platform_payments(id BIGINT AUTO_INCREMENT PRIMARY KEY,invoice_id BIGINT UNIQUE,amount DECIMAL(18,2),currency VARCHAR(3),provider_ref VARCHAR(100) UNIQUE,verified_by BIGINT,verified_at TIMESTAMP)");
        jdbc.execute(
                "CREATE TABLE IF NOT EXISTS owner_staff_contracts(id BIGINT AUTO_INCREMENT PRIMARY KEY,owner_user_id BIGINT,staff_user_id BIGINT,start_at TIMESTAMP,end_at TIMESTAMP,agreed_rate DECIMAL(18,2),currency VARCHAR(3),terms VARCHAR(2000),status VARCHAR(20),owner_signed_at TIMESTAMP,staff_signed_at TIMESTAMP,terminated_at TIMESTAMP,owner_activated_at TIMESTAMP)");
        jdbc.execute(
                "CREATE TABLE IF NOT EXISTS staff_payroll_periods(id BIGINT AUTO_INCREMENT PRIMARY KEY,staff_contract_id BIGINT,period_start_at TIMESTAMP,period_end_at TIMESTAMP,gross_amount DECIMAL(18,2),adjustment_amount DECIMAL(18,2),net_amount DECIMAL(18,2),due_at TIMESTAMP,finalized_by BIGINT,finalized_at TIMESTAMP,UNIQUE(staff_contract_id,period_start_at))");
        jdbc.execute(
                "CREATE TABLE IF NOT EXISTS staff_salary_payments(id BIGINT AUTO_INCREMENT PRIMARY KEY,payroll_period_id BIGINT,amount DECIMAL(18,2),external_ref VARCHAR(100) UNIQUE,verified_by BIGINT,verified_at TIMESTAMP)");
        jdbc.execute(
                "CREATE TABLE IF NOT EXISTS venue_staff_assignments(id BIGINT,staff_contract_id BIGINT,is_active BOOLEAN,revoked_at TIMESTAMP)");
        jdbc.execute(
                "CREATE TABLE IF NOT EXISTS staff_salary_receipt_events(id BIGINT AUTO_INCREMENT PRIMARY KEY,payment_id BIGINT,staff_user_id BIGINT,status VARCHAR(12),note VARCHAR(500),occurred_at TIMESTAMP,UNIQUE(payment_id,status))");
        jdbc.execute(
                "CREATE TABLE IF NOT EXISTS contract_receiving_accounts(user_id BIGINT PRIMARY KEY,bank_bin VARCHAR(6),account_number VARCHAR(34),account_holder VARCHAR(150),updated_at TIMESTAMP)");
    }

    @BeforeEach
    void data() {
        jdbc.update(
                "INSERT INTO users VALUES(1,'owner A','ACTIVE'),(2,'staff A','ACTIVE'),(3,'admin','ACTIVE'),(4,'owner B','ACTIVE'),(5,'staff B','ACTIVE')");
        jdbc.update("INSERT INTO roles VALUES(1,'STAFF')");
        jdbc.update("INSERT INTO user_roles VALUES(2,1)");
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    long subscription() {
        role("ADMIN", 3);
        contracts.plan(
                new OwnerContractController.Plan(
                        "Test", new BigDecimal("100"), "MONTHLY", "VND", "Terms", "1", 2, 3));
        var p = contracts.plans().getFirst();
        role("OWNER", 1);
        contracts.requestContract(
                new OwnerContractController.PlatformRequest(
                        ((Number) p.get("id")).longValue(),
                        now.minusDays(1).toInstant(ZoneOffset.UTC),
                        2,
                        true,
                        (String) p.get("terms_hash"),
                        (String) p.get("selection_hash")));
        return jdbc.queryForObject("SELECT MAX(id) FROM owner_platform_contracts", Long.class);
    }

    OwnerContractController.Verify money(String amount, String ref) {
        return new OwnerContractController.Verify(new BigDecimal(amount), "VND", ref);
    }

    @Test
    void fullPlatformFlowAndIdempotency() {
        long c = subscription();
        role("ADMIN", 3);
        contracts.approve(c);
        assertThrows(ConflictException.class, () -> contracts.approve(c));
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM platform_invoices", Long.class));
        long i = jdbc.queryForObject("SELECT MAX(id) FROM platform_invoices", Long.class);
        assertThrows(ConflictException.class, () -> contracts.verify(i, money("99", "bad")));
        assertThrows(
                ConflictException.class,
                () ->
                        contracts.verify(
                                i,
                                new OwnerContractController.Verify(
                                        new BigDecimal("100"), "VND", "bank", "SHPHI999")));
        contracts.verify(i, money("100", " bank "));
        contracts.verify(i, money("100", "bank"));
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM platform_payments", Long.class));
        assertEquals(
                "ACTIVE",
                jdbc.queryForObject(
                        "SELECT status FROM owner_platform_contracts WHERE id=?", String.class, c));
        contracts.nextInvoice(c);
        assertEquals(2L, jdbc.queryForObject("SELECT COUNT(*) FROM platform_invoices", Long.class));
        long next = jdbc.queryForObject("SELECT MAX(id) FROM platform_invoices", Long.class);
        assertThrows(ConflictException.class, () -> contracts.verify(next, money("100", "bank")));
        contracts.terminatePlatform(c);
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM platform_payments", Long.class));
    }

    @Test
    void receivingSnapshotAndOwnerIsolation() {
        long c = subscription();
        role("ADMIN", 3);
        contracts.approve(c);
        payments.receiving(new ContractPaymentController.Bank("970436", "123456", "ADMIN"));
        long i = jdbc.queryForObject("SELECT MAX(id) FROM platform_invoices", Long.class);
        role("OWNER", 4);
        assertThrows(ResourceNotFoundException.class, () -> payments.qr(i));
        assertThrows(ResourceNotFoundException.class, () -> payments.invoice(i, role("OWNER", 4)));
        role("OWNER", 1);
        var first = payments.qr(i);
        role("ADMIN", 3);
        payments.receiving(new ContractPaymentController.Bank("970422", "654321", "NEW"));
        role("OWNER", 1);
        assertEquals(first, payments.qr(i));
        assertEquals("UNPAID", payments.invoice(i, role("OWNER", 1)).get("status"));
    }

    @Test
    void acceptedOfferRequiresOwnerActivationThenPartialSalary() {
        role("OWNER", 1);
        contracts.offer(
                new OwnerContractController.StaffOffer(
                        2,
                        now.minusDays(5).toInstant(ZoneOffset.UTC),
                        1,
                        new BigDecimal("100"),
                        "VND",
                        "Terms"));
        long c = jdbc.queryForObject("SELECT MAX(id) FROM owner_staff_contracts", Long.class);
        role("STAFF", 2);
        contracts.accept(c);
        assertEquals(
                "ACCEPTED",
                jdbc.queryForObject(
                        "SELECT status FROM owner_staff_contracts WHERE id=?", String.class, c));
        role("OWNER", 4);
        assertThrows(ForbiddenException.class, () -> contracts.activate(c));
        role("OWNER", 1);
        contracts.activate(c);
        assertEquals(
                "ACTIVE",
                jdbc.queryForObject(
                        "SELECT status FROM owner_staff_contracts WHERE id=?", String.class, c));

        jdbc.update(
                "UPDATE owner_staff_contracts SET owner_activated_at=?,staff_signed_at=? WHERE id=?",
                now.minusDays(4),
                now.minusDays(4),
                c);
        var period =
                new OwnerContractController.Payroll(
                        now.minusDays(3).toInstant(ZoneOffset.UTC),
                        now.minusDays(2).toInstant(ZoneOffset.UTC),
                        now.minusDays(1).toInstant(ZoneOffset.UTC),
                        new BigDecimal("100"),
                        BigDecimal.ZERO);
        contracts.finalizePayroll(c, period);
        assertThrows(ConflictException.class, () -> contracts.finalizePayroll(c, period));
        long p = jdbc.queryForObject("SELECT MAX(id) FROM staff_payroll_periods", Long.class);
        role("OWNER", 4);
        assertThrows(
                ResourceNotFoundException.class,
                () -> contracts.recordSalary(p, money("40", "salary1")));
        role("OWNER", 1);
        contracts.recordSalary(p, money("40", "salary1"));
        contracts.recordSalary(p, money("40", "salary1"));
        assertThrows(
                ConflictException.class, () -> contracts.recordSalary(p, money("41", "salary1")));
        assertThrows(
                ConflictException.class, () -> contracts.recordSalary(p, money("61", "salary2")));
        var partial = payments.salaryHistory(p, role("STAFF", 2));
        assertEquals("PARTIAL", partial.get("payment_status"));
        assertEquals(new BigDecimal("60.00"), partial.get("remaining_amount"));
        assertEquals(true, partial.get("overdue"));
        role("OWNER", 1);
        contracts.recordSalary(p, money("60", "salary2"));
        assertEquals("PAID", payments.salaryHistory(p, role("STAFF", 2)).get("payment_status"));
        assertThrows(
                ResourceNotFoundException.class, () -> payments.salaryHistory(p, role("STAFF", 5)));
    }

    @Test
    void inactivePlansDisappearOnlyFromOwnerCatalog() {
        subscription();
        var p = contracts.plans().getFirst();
        role("ADMIN", 3);
        contracts.editPlan(
                ((Number) p.get("id")).longValue(),
                new OwnerContractController.Plan(
                        "Changed", BigDecimal.TEN, "MONTHLY", "VND", "Terms", "1", 2, 3, false));
        assertTrue(contracts.plans().isEmpty());
        assertEquals(1, contracts.allPlans().size());
        assertEquals("Test", contracts.adminBilling().getFirst().get("plan_name"));
    }

    void salaryFixture() {
        jdbc.update(
                "INSERT INTO owner_staff_contracts(id,owner_user_id,staff_user_id,status,start_at,end_at,currency) VALUES(101,1,2,'ENDED',?,?,'VND')",
                now.minusDays(10),
                now.minusDays(1));
        jdbc.update(
                "INSERT INTO staff_payroll_periods(id,staff_contract_id,period_start_at,period_end_at,net_amount,due_at) VALUES(201,101,?,?,100,?)",
                now.minusDays(9),
                now.minusDays(2),
                now.minusDays(1));
        jdbc.update(
                "INSERT INTO staff_salary_payments(id,payroll_period_id,amount,external_ref,verified_by,verified_at) VALUES(301,201,40,'SAL301',1,?),(302,201,60,'SAL302',1,?)",
                now,
                now);
    }

    @Test
    void staffReceiptIsScopedIdempotentAndSeparateFromRecordedSalary() {
        salaryFixture();
        role("OWNER", 1);
        assertThrows(
                org.springframework.security.access.AccessDeniedException.class,
                () ->
                        payments.receipt(
                                301, new ContractPaymentController.Receipt("CONFIRMED", null)));
        role("STAFF", 5);
        assertThrows(
                ResourceNotFoundException.class,
                () ->
                        payments.receipt(
                                301, new ContractPaymentController.Receipt("CONFIRMED", null)));
        var staff = role("STAFF", 2);
        var legacy = payments.salaryHistory(201, staff);
        assertEquals(new BigDecimal("0"), legacy.get("confirmed_received_amount"));
        assertEquals(new BigDecimal("100.00"), legacy.get("pending_receipt_amount"));
        assertEquals(true, legacy.get("can_acknowledge"));
        payments.receipt(301, new ContractPaymentController.Receipt("CONFIRMED", null));
        payments.receipt(301, new ContractPaymentController.Receipt("CONFIRMED", null));
        assertEquals(
                1L,
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM staff_salary_receipt_events", Long.class));
        var history = payments.salaryHistory(201, role("OWNER", 1));
        assertEquals(new BigDecimal("40.00"), history.get("confirmed_received_amount"));
        assertEquals(new BigDecimal("60.00"), history.get("pending_receipt_amount"));
        assertEquals(false, history.get("can_acknowledge"));
        assertThrows(
                ConflictException.class, () -> contracts.recordSalary(201, money("1", "OVERPAY")));
        assertEquals(
                2L, jdbc.queryForObject("SELECT COUNT(*) FROM staff_salary_payments", Long.class));
    }

    @Test
    void disputeRequiresReasonAndCanBeResolvedWithoutLosingHistory() {
        salaryFixture();
        role("STAFF", 2);
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        payments.receipt(
                                301, new ContractPaymentController.Receipt("DISPUTED", "   ")));
        payments.receipt(301, new ContractPaymentController.Receipt("DISPUTED", "Chưa nhận tiền"));
        payments.receipt(301, new ContractPaymentController.Receipt("DISPUTED", "Chưa nhận tiền"));
        assertThrows(
                ConflictException.class,
                () ->
                        payments.receipt(
                                301,
                                new ContractPaymentController.Receipt("DISPUTED", "Lý do khác")));
        assertEquals(
                new BigDecimal("40.00"),
                payments.salaryHistory(201, role("OWNER", 1)).get("disputed_receipt_amount"));
        role("STAFF", 2);
        payments.receipt(301, new ContractPaymentController.Receipt("CONFIRMED", null));
        assertThrows(
                ConflictException.class,
                () ->
                        payments.receipt(
                                301,
                                new ContractPaymentController.Receipt(
                                        "DISPUTED", "Lại chưa nhận")));
        var history = payments.salaryHistory(201, role("OWNER", 1));
        assertEquals(new BigDecimal("40.00"), history.get("confirmed_received_amount"));
        assertEquals(BigDecimal.ZERO, history.get("disputed_receipt_amount"));
        assertEquals(
                2L,
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM staff_salary_receipt_events WHERE payment_id=301",
                        Long.class));
        var publicHistory = payments.history(role("STAFF", 2));
        var entries = (java.util.List<java.util.Map<String, Object>>) publicHistory.get("salary");
        assertTrue(entries.stream().anyMatch(x -> "CONFIRMED".equals(x.get("receipt_status"))));
        assertTrue(
                ((java.util.List<?>) payments.history(role("OWNER", 4)).get("salary")).isEmpty());
    }

    @Test
    void unsupportedBankIsRejectedBeforeSavingOrGeneratingQr() {
        role("ADMIN", 3);
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        payments.receiving(
                                new ContractPaymentController.Bank("240105", "123456", "ADMIN")));
        assertEquals(
                0L,
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM contract_receiving_accounts", Long.class));
        long c = subscription();
        role("ADMIN", 3);
        contracts.approve(c);
        long i = jdbc.queryForObject("SELECT MAX(id) FROM platform_invoices", Long.class);
        jdbc.update(
                "INSERT INTO contract_receiving_accounts(user_id,bank_bin,account_number,account_holder,updated_at) VALUES(3,'240105','123456','ADMIN',CURRENT_TIMESTAMP)");
        role("OWNER", 1);
        assertThrows(ConflictException.class, () -> payments.qr(i));
        assertNull(
                jdbc.queryForObject(
                        "SELECT qr_issued_at FROM platform_invoices WHERE id=?",
                        java.sql.Timestamp.class,
                        i));
        jdbc.update(
                "UPDATE platform_invoices SET bank_bin='240105',bank_account='123456',bank_holder='ADMIN',qr_issued_at=CURRENT_TIMESTAMP WHERE id=?",
                i);
        jdbc.update("UPDATE contract_receiving_accounts SET bank_bin='970436' WHERE user_id=3");
        assertThrows(ConflictException.class, () -> payments.qr(i));
        assertEquals(
                "240105",
                jdbc.queryForObject(
                        "SELECT bank_bin FROM platform_invoices WHERE id=?", String.class, i));
    }
}
