package com.sporthubrank.workflow;

import jakarta.persistence.*;
import java.time.Instant;
import com.sporthubrank.persistence.UtcInstantConverter;
import lombok.Getter;

/** V2 scalar mapping only; explicit same-unit opt-in, never broad package scanning. */
@Entity @Table(name="tournament_season_bindings") @Getter
public class WorkflowBindingEntity {
    @Id
    @Column(name="tournament_id",nullable=false) private Long tournamentId;
    @Column(name="season_id",nullable=false) private Long seasonId;
    @Column(name="sport_id",nullable=false) private Long sportId;
    @Column(name="created_by",nullable=false) private Long createdBy;
    @Convert(converter=UtcInstantConverter.class)
    @Column(name="bound_at",nullable=false,columnDefinition="datetime(6)") private Instant boundAt;
    @Convert(converter=UtcInstantConverter.class)
    @Column(name="registration_closed_at",nullable=true,columnDefinition="datetime(6)") private Instant registrationClosedAt;
    @Column(name="close_version",nullable=false) private Long closeVersion;
    protected WorkflowBindingEntity() {}
}
