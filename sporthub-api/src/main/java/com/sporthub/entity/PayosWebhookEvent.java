package com.sporthub.entity;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "payos_webhook_events")
@Getter
@Setter
@NoArgsConstructor
public class PayosWebhookEvent {
    @Id
    @Column(length = 64)
    private String id;

    private Long paymentId;
    private Long orderCode;

    @Column(length = 100)
    private String reference;

    @Column(precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(length = 40)
    private String outcome;

    private LocalDateTime receivedAt;
}
