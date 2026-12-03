package com.sporthub.service;

import com.sporthub.exception.ConflictException;
import com.sporthub.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnProperty(name = "PAYOS_ENABLED", havingValue = "true")
@RequiredArgsConstructor
@Slf4j
public class PayosReconciliation {
    private static final int BATCH_SIZE = 5;
    private final PayosGateway gateway;
    private final PayosPaymentService service;
    private final PaymentRepository payments;
    private final BookingTime time;
    private long afterId;

    @Scheduled(initialDelayString = "${sporthub.payment.payos-reconciliation.interval-ms:8000}",
            fixedDelayString = "${sporthub.payment.payos-reconciliation.interval-ms:8000}")
    public synchronized void tick() {
        if (!gateway.enabled()) return;

        var cutoff = time.now().minusMinutes(2);
        var batch = payments.findPayosIntentsToCheck(afterId, cutoff, cutoff.minusDays(1), PageRequest.of(0, BATCH_SIZE));
        if (batch.isEmpty() && afterId != 0) {
            afterId = 0;
            batch = payments.findPayosIntentsToCheck(0, cutoff, cutoff.minusDays(1), PageRequest.of(0, BATCH_SIZE));
        }
        for (long paymentId : batch) {
            afterId = paymentId;
            try {
                service.reconcile(paymentId, cutoff);
            } catch (ConflictException unavailable) {
                // Leave this payment pending. Stop the batch on a timeout, rate limit or invalid response.
                log.debug("payOS lookup unavailable for local payment {}", paymentId);
                return;
            }
        }
        if (batch.size() < BATCH_SIZE) afterId = 0;
    }
}
