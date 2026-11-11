package com.sporthub.entity;

import com.sporthub.enums.RankSeasonStatus;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Check;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Per-sport definition for the internal lifecycle. Legacy cutover/backfill is not enabled. */
@Entity
@Table(name = "rank_seasons", uniqueConstraints = {
    @UniqueConstraint(name = "uk_season_sport_number", columnNames = {"sport_id", "season_number"}),
    @UniqueConstraint(name = "uk_season_live_sport", columnNames = "active_sport_id")
}, indexes = {
    @Index(name = "idx_season_sport_window", columnList = "sport_id,start_at,end_at"),
    @Index(name = "idx_season_status_window", columnList = "status,start_at,end_at")
})
@Check(name = "ck_rank_season_definition", constraints = "season_number > 0 AND start_at < end_at AND reset_ratio = 0.50 AND version >= 0 AND status IN ('UPCOMING','ACTIVE','CLOSING','CLOSED') AND ((status = 'CLOSED' AND closed_at IS NOT NULL) OR (status <> 'CLOSED' AND closed_at IS NULL))")
@Getter @Setter @NoArgsConstructor
public class RankSeason {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sport_id", nullable = false, foreignKey = @ForeignKey(name = "fk_rank_season_sport"))
    private Sport sport;
    @Column(name = "season_number", nullable = false)
    private int seasonNumber;
    @Column(nullable = false, length = 150)
    private String name;
    /** New season instants use UTC LocalDateTime; API timezone conversion is a Phase 3 contract. */
    @Column(name = "start_at", nullable = false, columnDefinition = "datetime(6)")
    private LocalDateTime startAt;
    @Column(name = "end_at", nullable = false, columnDefinition = "datetime(6)")
    private LocalDateTime endAt;
    @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20) @ColumnDefault("'UPCOMING'")
    private RankSeasonStatus status = RankSeasonStatus.UPCOMING;
    @Column(name = "reset_ratio", nullable = false, precision = 3, scale = 2) @ColumnDefault("0.50")
    private BigDecimal resetRatio = new BigDecimal("0.50");
    @Column(name = "closed_at", columnDefinition = "datetime(6)")
    private LocalDateTime closedAt;
    @Column(name = "created_at", nullable = false, updatable = false, columnDefinition = "datetime(6)")
    private LocalDateTime createdAt;
    @Column(name = "updated_at", nullable = false, columnDefinition = "datetime(6)")
    private LocalDateTime updatedAt;
    @Version @Column(nullable = false) @ColumnDefault("0")
    private long version;
    // NULL for non-live rows; a UNIQUE key permits many NULLs, but only one live row per sport.
    @Column(name = "active_sport_id", insertable = false, updatable = false,
        columnDefinition = "bigint generated always as (case when status in ('ACTIVE','CLOSING') then sport_id else null end)")
    private Long activeSportId;

    @PrePersist
    void createAudit() {
        LocalDateTime now = LocalDateTime.now(Clock.systemUTC());
        createdAt = now; updatedAt = now;
    }
    @PreUpdate
    void updateAudit() { updatedAt = LocalDateTime.now(Clock.systemUTC()); }
}
