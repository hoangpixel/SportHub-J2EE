package com.sporthubrank.persistence;

import com.sporthub.domain.ranking.RankCreationPolicy.Season;
import com.sporthub.domain.ranking.RankCreationPolicy.SeasonStatus;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import lombok.Getter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Outside com.sporthub scanning until approved V5/V6 and explicit persistence-unit opt-in. */
@Entity @Table(name = "rank_seasons") @Getter
public class RankSeasonEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "sport_id", nullable = false) private long sportId;
    @Column(name = "season_number", nullable = false) private int seasonNumber;
    @Column(nullable = false, length = 150) private String name;
    @Convert(converter = UtcInstantConverter.class)
    @Column(name = "start_at", nullable = false, columnDefinition = "datetime(6)") private Instant startAt;
    @Convert(converter = UtcInstantConverter.class)
    @Column(name = "end_at", nullable = false, columnDefinition = "datetime(6)") private Instant endAt;
    @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 30) private SeasonStatus status;
    @Column(name = "reset_ratio", nullable = false, precision = 3, scale = 2) private BigDecimal resetRatio;
    // Intentionally NOT @Version: J7 owns checked lifecycle version/expected-version validation.
    @Column(nullable = false) private int version;
    @Column(name = "result_sequence", nullable = false) private long resultSequence;
    @Convert(converter = UtcInstantConverter.class)
    @Column(name = "enrollment_activated_at", columnDefinition = "datetime(6)") private Instant enrollmentActivatedAt;
    @Convert(converter = UtcInstantConverter.class)
    @Column(name = "closed_at", columnDefinition = "datetime(6)") private Instant closedAt;
    @Convert(converter = UtcInstantConverter.class)
    @Column(name = "voided_at", columnDefinition = "datetime(6)") private Instant voidedAt;
    @Convert(converter = UtcInstantConverter.class)
    @Column(name = "created_at", nullable = false, updatable = false, columnDefinition = "datetime(6)") private Instant createdAt;
    @Convert(converter = UtcInstantConverter.class)
    @Column(name = "updated_at", columnDefinition = "datetime(6)") private Instant updatedAt;
    @Column(name = "occupied_sport_id", insertable = false, updatable = false) private Long occupiedSportId;

    protected RankSeasonEntity() {}
    public Season snapshot() { return new Season(id, sportId, status, version, startAt, endAt, enrollmentActivatedAt); }
}
