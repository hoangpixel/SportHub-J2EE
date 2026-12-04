package com.sporthubrank.workflow;

import jakarta.persistence.*;
import java.time.Instant;
import com.sporthubrank.persistence.UtcInstantConverter;
import lombok.Getter;

@Entity
@Table(name = "tournament_approved_rosters")
@Getter
public class WorkflowFrozenRosterEntity {
    @Id
    @Column(name = "request_id", nullable = false)
    private Long requestId;

    @Column(name = "tournament_id", nullable = false)
    private Long tournamentId;

    @Column(name = "team_id", nullable = false)
    private Long teamId;

    @Column(name = "sport_id", nullable = false)
    private Long sportId;

    @Column(name = "season_id", nullable = false)
    private Long seasonId;

    @Column(name = "is_ranked", nullable = false)
    private Boolean isRanked;

    @Column(name = "nomination_version", nullable = false)
    private Long nominationVersion;

    @Column(name = "approval_version", nullable = false)
    private Long approvalVersion;

    @Column(name = "approved_by", nullable = false)
    private Long approvedBy;

    @Convert(converter = UtcInstantConverter.class)
    @Column(name = "approved_at", nullable = false, columnDefinition = "datetime(6)")
    private Instant approvedAt;

    @Column(name = "member_count", nullable = false)
    private Integer memberCount;

    @Column(name = "capture_state", nullable = false, length = 12)
    private String captureState;

    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.CHAR)
    @Column(name = "roster_fingerprint", nullable = false, length = 64)
    private String rosterFingerprint;

    protected WorkflowFrozenRosterEntity() {}
}
