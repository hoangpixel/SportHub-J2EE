package com.sporthub.repository;

import com.sporthub.entity.PayosWebhookEvent;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PayosWebhookEventRepository extends JpaRepository<PayosWebhookEvent, String> {
    boolean existsByPaymentIdAndReference(Long paymentId, String reference);
}
