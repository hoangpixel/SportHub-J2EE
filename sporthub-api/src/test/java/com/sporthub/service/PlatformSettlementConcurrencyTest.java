package com.sporthub.service;

import com.sporthub.exception.ConflictException;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

class PlatformSettlementConcurrencyTest {
    JdbcTemplate jdbc;
    TransactionTemplate tx;
    PlatformSettlement ledger;

    @BeforeEach
    void setup() {
        var ds =
                new DriverManagerDataSource(
                        "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=5000",
                        "sa",
                        "");
        jdbc = new JdbcTemplate(ds);
        tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        tx.setIsolationLevel(
                org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
        ledger = new PlatformSettlement(jdbc);
        jdbc.execute(
                "CREATE TABLE owner_platform_contracts(id BIGINT PRIMARY KEY,currency VARCHAR(3),status VARCHAR(24),term_end_at TIMESTAMP,approved_by_admin_id BIGINT)");
        jdbc.execute(
                "CREATE TABLE platform_invoices(id BIGINT PRIMARY KEY,contract_id BIGINT,amount_due DECIMAL(18,2),status VARCHAR(20),transfer_reference VARCHAR(40),period_start_at TIMESTAMP)");
        jdbc.execute(
                "CREATE TABLE platform_payments(id BIGINT AUTO_INCREMENT PRIMARY KEY,invoice_id BIGINT UNIQUE,amount DECIMAL(18,2),currency VARCHAR(3),provider_ref VARCHAR(100) UNIQUE,verified_by BIGINT,verified_at TIMESTAMP)");
        jdbc.update(
                "INSERT INTO owner_platform_contracts VALUES(1,'VND','PENDING_PAYMENT',DATEADD('DAY',30,CURRENT_TIMESTAMP),3)");
        jdbc.update(
                "INSERT INTO platform_invoices VALUES(1,1,100,'UNPAID','SHPHI1',CURRENT_TIMESTAMP)");
    }

    List<String> race(String first, String second) throws Exception {
        var ready = new CountDownLatch(2);
        var go = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var futures = new ArrayList<Future<String>>();
            for (String ref : List.of(first, second)) {
                futures.add(
                        pool.submit(
                                () -> {
                                    ready.countDown();
                                    go.await();
                                    try {
                                        tx.executeWithoutResult(
                                                s ->
                                                        ledger.settle(
                                                                1,
                                                                new BigDecimal("100"),
                                                                "VND",
                                                                ref,
                                                                "SHPHI1",
                                                                3));
                                        return "OK";
                                    } catch (ConflictException e) {
                                        return "CONFLICT";
                                    }
                                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            go.countDown();
            return List.of(
                    futures.get(0).get(10, TimeUnit.SECONDS),
                    futures.get(1).get(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void sameBankTransactionDeliveredTwiceCommitsOnce() throws Exception {
        assertEquals(List.of("OK", "OK"), race("BANK1", "BANK1"));
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM platform_payments", Long.class));
        assertEquals(
                "ACTIVE",
                jdbc.queryForObject("SELECT status FROM owner_platform_contracts", String.class));
    }

    @Test
    void twoDifferentConfirmationsCannotPaySameInvoiceTwice() throws Exception {
        var result = race("BANK1", "BANK2");
        assertEquals(1, result.stream().filter("OK"::equals).count());
        assertEquals(1, result.stream().filter("CONFLICT"::equals).count());
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM platform_payments", Long.class));
    }

    @Test
    void terminatedContractAndWrongAmountNeverCreatePayments() {
        jdbc.update("UPDATE owner_platform_contracts SET status='TERMINATED'");
        assertThrows(
                ConflictException.class,
                () ->
                        tx.executeWithoutResult(
                                s ->
                                        ledger.settle(
                                                1,
                                                new BigDecimal("100"),
                                                "VND",
                                                "BANK",
                                                "SHPHI1",
                                                3)));
        jdbc.update("UPDATE owner_platform_contracts SET status='PENDING_PAYMENT'");
        assertThrows(
                ConflictException.class,
                () ->
                        tx.executeWithoutResult(
                                s ->
                                        ledger.settle(
                                                1,
                                                new BigDecimal("99"),
                                                "VND",
                                                "BANK",
                                                "SHPHI1",
                                                3)));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM platform_payments", Long.class));
    }
}
