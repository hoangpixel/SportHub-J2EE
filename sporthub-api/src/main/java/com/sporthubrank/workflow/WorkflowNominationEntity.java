package com.sporthubrank.workflow;

import jakarta.persistence.*;
import java.time.Instant;
import com.sporthubrank.persistence.UtcInstantConverter;
import lombok.Getter;

/** V2 scalar mapping only; explicit same-unit opt-in, never broad package scanning. */
@Entity @Table(name="tournament_registration_nominations") @Getter
@IdClass(WorkflowNominationEntity.Key.class)
public class WorkflowNominationEntity {
    @Id
    @Column(name="request_id",nullable=false) private Long requestId;
    @Id
    @Column(name="nomination_version",nullable=false) private Long nominationVersion;
    @Id
    @Column(name="user_id",nullable=false) private Long userId;
    @Column(name="nominated_by",nullable=false) private Long nominatedBy;
    @Convert(converter=UtcInstantConverter.class)
    @Column(name="nominated_at",nullable=false,columnDefinition="datetime(6)") private Instant nominatedAt;
    protected WorkflowNominationEntity() {}
    @lombok.NoArgsConstructor @lombok.EqualsAndHashCode
    public static class Key implements java.io.Serializable {
        private Long requestId;
        private Long nominationVersion;
        private Long userId;
    }
}
