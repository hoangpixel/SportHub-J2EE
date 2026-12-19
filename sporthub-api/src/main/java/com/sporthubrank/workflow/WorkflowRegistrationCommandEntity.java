package com.sporthubrank.workflow;

import jakarta.persistence.*;
import java.time.Instant;
import com.sporthubrank.persistence.UtcInstantConverter;
import lombok.Getter;

@Entity
@Table(name = "registration_workflow_commands")
@Getter
public class WorkflowRegistrationCommandEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Long id;

    @Column(name = "command_id", nullable = false, length = 36)
    private String commandId;

    @Column(name = "operation", nullable = false, length = 30)
    private String operation;

    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.CHAR)
    @Column(name = "command_fingerprint", nullable = false, length = 64)
    private String commandFingerprint;

    @Column(name = "actor_user_id", nullable = false)
    private Long actorUserId;

    @Column(name = "request_id", nullable = false)
    private Long requestId;

    @Column(name = "expected_version", nullable = false)
    private Long expectedVersion;

    @Column(name = "resulting_version", nullable = false)
    private Long resultingVersion;

    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(name = "receipt_json", nullable = false)
    private String receiptJson;

    @Convert(converter = UtcInstantConverter.class)
    @Column(name = "occurred_at", nullable = false, columnDefinition = "datetime(6)")
    private Instant occurredAt;

    protected WorkflowRegistrationCommandEntity() {}
}
