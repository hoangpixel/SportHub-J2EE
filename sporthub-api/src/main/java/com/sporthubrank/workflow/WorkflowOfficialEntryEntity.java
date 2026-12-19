package com.sporthubrank.workflow;

import jakarta.persistence.*;
import lombok.Getter;

@Entity
@Table(name = "tournament_official_entries")
@Getter
public class WorkflowOfficialEntryEntity {
    @Id
    @Column(name = "request_id", nullable = false, updatable = false)
    private Long requestId;

    @Column(name = "tournament_team_id", nullable = false, updatable = false)
    private Long tournamentTeamId;

    @Column(name = "tournament_id", nullable = false, updatable = false)
    private Long tournamentId;

    @Column(name = "team_id", nullable = false, updatable = false)
    private Long teamId;

    @Column(name = "sport_id", nullable = false, updatable = false)
    private Long sportId;

    @Column(name = "season_id", nullable = false, updatable = false)
    private Long seasonId;

    @Column(name = "approve_command_id", nullable = false, updatable = false, length = 36)
    private String approveCommandId;

    @Column(name = "approval_version", nullable = false, updatable = false)
    private Long approvalVersion;

    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.CHAR)
    @Column(name = "roster_fingerprint", nullable = false, updatable = false, length = 64)
    private String rosterFingerprint;

    @Column(name = "materialization_command_id", nullable = false, updatable = false, length = 36)
    private String materializationCommandId;

    @Convert(converter = com.sporthubrank.persistence.UtcInstantConverter.class)
    @Column(
            name = "materialized_at",
            nullable = false,
            updatable = false,
            columnDefinition = "datetime(6)")
    private java.time.Instant materializedAt;

    protected WorkflowOfficialEntryEntity() {}
}
