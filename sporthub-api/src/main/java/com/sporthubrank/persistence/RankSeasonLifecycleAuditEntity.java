package com.sporthubrank.persistence;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import org.hibernate.annotations.Immutable;

@Entity
@Table(
        name = "rank_season_lifecycle_audits",
        uniqueConstraints =
                @UniqueConstraint(
                        name = "uk_lifecycle_audit_transition",
                        columnNames = {"season_id", "new_status"}))
@Immutable
@Getter
public class RankSeasonLifecycleAuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "season_id", nullable = false, updatable = false)
    private long seasonId;

    @Column(name = "sport_id", nullable = false, updatable = false)
    private long sportId;

    @Column(name = "previous_status", nullable = true, updatable = false, length = 30)
    private String previousStatus;

    @Column(name = "new_status", nullable = false, updatable = false, length = 30)
    private String newStatus;

    @Column(name = "previous_version", nullable = false, updatable = false)
    private int previousVersion;

    @Column(name = "new_version", nullable = false, updatable = false)
    private int newVersion;

    @Column(name = "source", nullable = false, updatable = false, length = 20)
    private String source;

    @Column(name = "actor_user_id", nullable = true, updatable = false)
    private Long actorUserId;

    @Convert(converter = UtcInstantConverter.class)
    @Column(
            name = "occurred_at",
            nullable = false,
            updatable = false,
            columnDefinition = "datetime(6)")
    private Instant occurredAt;

    protected RankSeasonLifecycleAuditEntity() {}

    public record Data(
            long seasonId,
            long sportId,
            String previousStatus,
            String newStatus,
            int previousVersion,
            int newVersion,
            String source,
            Long actorUserId,
            Instant occurredAt) {}

    public static RankSeasonLifecycleAuditEntity from(Data data) {
        java.util.Objects.requireNonNull(data);
        var entity = new RankSeasonLifecycleAuditEntity();
        entity.seasonId = data.seasonId();
        entity.sportId = data.sportId();
        entity.previousStatus = data.previousStatus();
        entity.newStatus = data.newStatus();
        entity.previousVersion = data.previousVersion();
        entity.newVersion = data.newVersion();
        entity.source = data.source();
        entity.actorUserId = data.actorUserId();
        entity.occurredAt = data.occurredAt();
        return entity;
    }
}
