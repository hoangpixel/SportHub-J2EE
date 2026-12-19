package com.sporthubrank.persistence;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import org.hibernate.annotations.Immutable;

@Entity
@Table(
        name = "rank_season_finalization_audits",
        uniqueConstraints =
                @UniqueConstraint(name = "uk_season_finalize_receipt", columnNames = "season_id"))
@Immutable
@Getter
public class RankSeasonFinalizationAuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "season_id", nullable = false, updatable = false)
    private long seasonId;

    @Column(name = "sport_id", nullable = false, updatable = false)
    private long sportId;

    @Column(name = "actor_user_id", nullable = false, updatable = false)
    private long actorUserId;

    @Column(name = "previous_version", nullable = false, updatable = false)
    private int previousVersion;

    @Column(name = "new_version", nullable = false, updatable = false)
    private int newVersion;

    @Column(name = "policy_id", nullable = false, updatable = false, length = 50)
    private String policyId;

    @Column(name = "outcome", nullable = false, updatable = false, length = 20)
    private String outcome;

    @Column(name = "evidence_fingerprint", nullable = false, updatable = false, length = 64)
    private String evidenceFingerprint;

    @Column(name = "snapshot_fingerprint", nullable = false, updatable = false, length = 64)
    private String snapshotFingerprint;

    @Column(name = "snapshot_count", nullable = false, updatable = false)
    private int snapshotCount;

    @Convert(converter = UtcInstantConverter.class)
    @Column(
            name = "finalized_at",
            nullable = false,
            updatable = false,
            columnDefinition = "datetime(6)")
    private Instant finalizedAt;

    protected RankSeasonFinalizationAuditEntity() {}

    public record Data(
            long seasonId,
            long sportId,
            long actorUserId,
            int previousVersion,
            int newVersion,
            String policyId,
            String outcome,
            String evidenceFingerprint,
            String snapshotFingerprint,
            int snapshotCount,
            Instant finalizedAt) {}

    public static RankSeasonFinalizationAuditEntity from(Data data) {
        java.util.Objects.requireNonNull(data);
        var entity = new RankSeasonFinalizationAuditEntity();
        entity.seasonId = data.seasonId();
        entity.sportId = data.sportId();
        entity.actorUserId = data.actorUserId();
        entity.previousVersion = data.previousVersion();
        entity.newVersion = data.newVersion();
        entity.policyId = data.policyId();
        entity.outcome = data.outcome();
        entity.evidenceFingerprint = data.evidenceFingerprint();
        entity.snapshotFingerprint = data.snapshotFingerprint();
        entity.snapshotCount = data.snapshotCount();
        entity.finalizedAt = data.finalizedAt();
        return entity;
    }
}
