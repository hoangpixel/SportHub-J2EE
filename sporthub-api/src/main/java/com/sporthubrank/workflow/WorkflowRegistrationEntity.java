package com.sporthubrank.workflow;

import jakarta.persistence.*;
import java.time.Instant;
import com.sporthubrank.persistence.UtcInstantConverter;
import lombok.Getter;

@Entity
@Table(name = "tournament_registration_requests")
@Getter
public class WorkflowRegistrationEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Long id;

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

    @Column(name = "version", nullable = false)
    private Long version;

    @Column(name = "nomination_version", nullable = false)
    private Long nominationVersion;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "submitted_by", nullable = false)
    private Long submittedBy;

    @Convert(converter = UtcInstantConverter.class)
    @Column(name = "submitted_at", nullable = false, columnDefinition = "datetime(6)")
    private Instant submittedAt;

    @Column(name = "reviewed_by", nullable = true)
    private Long reviewedBy;

    @Convert(converter = UtcInstantConverter.class)
    @Column(name = "reviewed_at", nullable = true, columnDefinition = "datetime(6)")
    private Instant reviewedAt;

    @Column(name = "rejection_reason", nullable = true, length = 500)
    private String rejectionReason;

    protected WorkflowRegistrationEntity() {}
}
