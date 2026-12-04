package com.sporthubrank.persistence;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import org.hibernate.annotations.Immutable;

@Entity
@Table(
        name = "rank_season_void_audits",
        uniqueConstraints =
                @UniqueConstraint(name = "uk_season_void_receipt", columnNames = "season_id"))
@Immutable
@Getter
public class RankSeasonVoidAuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "season_id", nullable = false, updatable = false)
    private long seasonId;

    @Column(name = "sport_id", nullable = false, updatable = false)
    private long sportId;

    @Column(name = "actor_user_id", nullable = false, updatable = false)
    private long actorUserId;

    @Column(name = "previous_status", nullable = false, updatable = false, length = 30)
    private String previousStatus;

    @Column(name = "previous_version", nullable = false, updatable = false)
    private int previousVersion;

    @Column(name = "policy_id", nullable = false, updatable = false, length = 50)
    private String policyId;

    @Column(name = "empty_classification", nullable = false, updatable = false, length = 1)
    private String emptyClassification;

    @Column(name = "reason", nullable = false, updatable = false, length = 500)
    private String reason;

    @Column(name = "evidence_fingerprint", nullable = false, updatable = false, length = 64)
    private String evidenceFingerprint;

    @Convert(converter = UtcInstantConverter.class)
    @Column(
            name = "voided_at",
            nullable = false,
            updatable = false,
            columnDefinition = "datetime(6)")
    private Instant voidedAt;

    @Convert(converter = UtcInstantConverter.class)
    @Column(
            name = "created_at",
            nullable = false,
            updatable = false,
            columnDefinition = "datetime(6)")
    private Instant createdAt;

    protected RankSeasonVoidAuditEntity() {}

    public record Data(
            long seasonId,
            long sportId,
            long actorUserId,
            String previousStatus,
            int previousVersion,
            String policyId,
            String emptyClassification,
            String reason,
            String evidenceFingerprint,
            Instant voidedAt,
            Instant createdAt) {}

    public static RankSeasonVoidAuditEntity from(Data data) {
        java.util.Objects.requireNonNull(data);
        var entity = new RankSeasonVoidAuditEntity();
        entity.seasonId = data.seasonId();
        entity.sportId = data.sportId();
        entity.actorUserId = data.actorUserId();
        entity.previousStatus = data.previousStatus();
        entity.previousVersion = data.previousVersion();
        entity.policyId = data.policyId();
        entity.emptyClassification = data.emptyClassification();
        entity.reason = data.reason();
        entity.evidenceFingerprint = data.evidenceFingerprint();
        entity.voidedAt = data.voidedAt();
        entity.createdAt = data.createdAt();
        return entity;
    }
}
