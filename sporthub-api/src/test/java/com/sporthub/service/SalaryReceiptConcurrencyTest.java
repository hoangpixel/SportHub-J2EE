package com.sporthub.service;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import com.sporthub.exception.ConflictException;
import static org.junit.jupiter.api.Assertions.*;

class SalaryReceiptConcurrencyTest {
    JdbcTemplate jdbc;
    TransactionTemplate tx;
    SalaryReceiptService service;

    @BeforeEach
    void setup() {
        var ds =
                new DriverManagerDataSource(
                        "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=5000",
                        "sa",
                        "");
        jdbc = new JdbcTemplate(ds);
        tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        tx.setIsolationLevel(2);
        service = new SalaryReceiptService(jdbc);
        jdbc.execute(
                "CREATE TABLE owner_staff_contracts(id BIGINT PRIMARY KEY,staff_user_id BIGINT)");
        jdbc.execute(
                "CREATE TABLE staff_payroll_periods(id BIGINT PRIMARY KEY,staff_contract_id BIGINT)");
        jdbc.execute(
                "CREATE TABLE staff_salary_payments(id BIGINT PRIMARY KEY,payroll_period_id BIGINT,amount DECIMAL(18,2))");
        jdbc.execute(
                "CREATE TABLE staff_salary_receipt_events(id BIGINT AUTO_INCREMENT PRIMARY KEY,payment_id BIGINT,staff_user_id BIGINT,status VARCHAR(12),note VARCHAR(500),occurred_at TIMESTAMP,UNIQUE(payment_id,status))");
        jdbc.update("INSERT INTO owner_staff_contracts VALUES(1,2)");
        jdbc.update("INSERT INTO staff_payroll_periods VALUES(1,1)");
        jdbc.update("INSERT INTO staff_salary_payments VALUES(1,1,100)");
    }

    List<String> race(String a, String b) throws Exception {
        var ready = new CountDownLatch(2);
        var go = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var futures = new ArrayList<Future<String>>();
            for (String status : List.of(a, b))
                futures.add(
                        pool.submit(
                                () -> {
                                    ready.countDown();
                                    go.await();
                                    try {
                                        tx.executeWithoutResult(
                                                s ->
                                                        service.respond(
                                                                1,
                                                                2,
                                                                status,
                                                                "DISPUTED".equals(status)
                                                                        ? "Chưa nhận"
                                                                        : ""));
                                        return "OK";
                                    } catch (ConflictException e) {
                                        return "CONFLICT";
                                    }
                                }));
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            go.countDown();
            return List.of(
                    futures.get(0).get(10, TimeUnit.SECONDS),
                    futures.get(1).get(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void repeatedConcurrentConfirmationRecordsOneReceipt() throws Exception {
        assertEquals(List.of("OK", "OK"), race("CONFIRMED", "CONFIRMED"));
        assertEquals(
                1L,
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM staff_salary_receipt_events", Long.class));
        assertEquals(
                100,
                jdbc.queryForObject("SELECT amount FROM staff_salary_payments", Integer.class));
    }

    @Test
    void concurrentDisputeCannotOverwriteConfirmation() throws Exception {
        var result = race("CONFIRMED", "DISPUTED");
        assertTrue(result.contains("OK"));
        assertEquals(
                "CONFIRMED",
                jdbc.queryForObject(
                        "SELECT status FROM staff_salary_receipt_events ORDER BY id DESC LIMIT 1",
                        String.class));
        assertEquals(
                1L,
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM staff_salary_receipt_events WHERE status='CONFIRMED'",
                        Long.class));
    }
}
