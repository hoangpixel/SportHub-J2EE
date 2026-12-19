package com.sporthubrank.persistence;

import com.sporthub.domain.ranking.RankCreationPolicy.Season;
import com.sporthub.domain.ranking.RankCreationPolicy.SeasonStatus;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import lombok.Getter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "rank_seasons")
@Getter
public class RankSeasonEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "sport_id", nullable = false)
    private long sportId;

    @Column(name = "season_number", nullable = false)
    private int seasonNumber;

    @Column(nullable = false, length = 150)
    private String name;

    @Convert(converter = UtcInstantConverter.class)
    @Column(name = "start_at", nullable = false, columnDefinition = "datetime(6)")
    private Instant startAt;

    @Convert(converter = UtcInstantConverter.class)
    @Column(name = "end_at", nullable = false, columnDefinition = "datetime(6)")
    private Instant endAt;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 30)
    private SeasonStatus status;

    @Column(name = "reset_ratio", nullable = false, precision = 3, scale = 2)
    private BigDecimal resetRatio;

    @Column(nullable = false)
    private int version;

    @Column(name = "result_sequence", nullable = false)
    private long resultSequence;

    @Convert(converter = UtcInstantConverter.class)
    @Column(name = "enrollment_activated_at", columnDefinition = "datetime(6)")
    private Instant enrollmentActivatedAt;

    @Convert(converter = UtcInstantConverter.class)
    @Column(name = "closed_at", columnDefinition = "datetime(6)")
    private Instant closedAt;

    @Convert(converter = UtcInstantConverter.class)
    @Column(name = "voided_at", columnDefinition = "datetime(6)")
    private Instant voidedAt;

    @Convert(converter = UtcInstantConverter.class)
    @Column(
            name = "created_at",
            nullable = false,
            updatable = false,
            columnDefinition = "datetime(6)")
    private Instant createdAt;

    @Convert(converter = UtcInstantConverter.class)
    @Column(name = "updated_at", columnDefinition = "datetime(6)")
    private Instant updatedAt;

    @Column(name = "occupied_sport_id", insertable = false, updatable = false)
    private Long occupiedSportId;

    protected RankSeasonEntity() {}

    static RankSeasonEntity upcoming(
            com.sporthub.domain.ranking.SeasonLifecyclePolicy.CreatePlan plan) {
        var s = plan.candidate().season();
        if (s.id() != 0
                || s.status() != SeasonStatus.UPCOMING
                || s.version() != 1
                || s.enrollmentActivatedAt() != null)
            throw new IllegalArgumentException("Expected unpersisted UPCOMING plan");
        var row = new RankSeasonEntity();
        row.sportId = s.sportId();
        row.seasonNumber = plan.candidate().number();
        row.name = plan.candidate().name();
        row.startAt = s.startAt();
        row.endAt = s.endAt();
        row.status = s.status();
        row.version = 1;
        row.resetRatio = new BigDecimal("0.50");
        row.createdAt = plan.audit().occurredAt();
        return row;
    }

    void activate(int expected, int next, Instant proof) {
        if (status != SeasonStatus.UPCOMING
                || version != expected
                || next != Math.addExact(version, 1)
                || enrollmentActivatedAt != null
                || proof.isBefore(startAt)
                || !proof.isBefore(endAt))
            throw new IllegalStateException("Activation plan no longer matches locked Season");
        status = SeasonStatus.ACTIVE;
        version = next;
        enrollmentActivatedAt = updatedAt = proof;
    }

    void close(int expected, int next, Instant now) {
        if (status != SeasonStatus.ACTIVE
                || version != expected
                || next != Math.addExact(version, 1)
                || enrollmentActivatedAt == null
                || now.isBefore(endAt))
            throw new IllegalStateException("Closing plan no longer matches locked Season");
        status = SeasonStatus.CLOSING;
        version = next;
        updatedAt = now;
    }

    long recordMatchResult(int startVersion) {
        if (status != SeasonStatus.ACTIVE
                || version != startVersion
                || enrollmentActivatedAt == null)
            throw new com.sporthub.exception.ConflictException("Stale Match Season provenance");
        resultSequence = Math.addExact(resultSequence, 1L);
        return resultSequence;
    }

    void terminate(SeasonStatus target, int expected, Instant now) {
        if ((target != SeasonStatus.CLOSED && target != SeasonStatus.VOIDED)
                || status != SeasonStatus.CLOSING
                || version != expected
                || enrollmentActivatedAt == null
                || now.isBefore(endAt)
                || now.getNano() % 1000 != 0)
            throw new com.sporthub.exception.ConflictException(
                    "Terminal plan no longer matches locked Season");
        version = Math.addExact(version, 1);
        status = target;
        updatedAt = now;
        if (target == SeasonStatus.CLOSED) closedAt = now;
        else voidedAt = now;
    }

    public Season snapshot() {
        return new Season(id, sportId, status, version, startAt, endAt, enrollmentActivatedAt);
    }
}
