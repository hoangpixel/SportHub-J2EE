package com.sporthubrank.persistence;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import org.hibernate.annotations.DynamicUpdate;

@Entity
@Table(name = "tournament_teams")
@Getter
@DynamicUpdate
public class RankedRegistrationEntryEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tournament_id", nullable = false)
    private long tournamentId;

    @Column(name = "team_id", nullable = false)
    private long teamId;

    @Column(name = "registration_status", length = 30)
    private String registrationStatus;

    @Column(name = "registration_version")
    private Long registrationVersion;

    @Convert(converter = UtcInstantConverter.class)
    @Column(name = "registered_at", columnDefinition = "datetime(6)")
    private Instant registeredAt;

    protected RankedRegistrationEntryEntity() {}

    static RankedRegistrationEntryEntity pending(long tournament, long team, Instant now) {
        var r = new RankedRegistrationEntryEntity();
        r.tournamentId = tournament;
        r.teamId = team;
        r.registrationStatus = "PENDING";
        r.registrationVersion = 1L;
        r.registeredAt = now;
        return r;
    }

    void approve(long expectedVersion) {
        if (expectedVersion != 1
                || registrationVersion == null
                || registrationVersion != 1
                || !"PENDING".equals(registrationStatus))
            throw new com.sporthub.exception.ConflictException(
                    "REGISTRATION_VERSION_CHANGED_OR_LEGACY");
        registrationStatus = "APPROVED";
        registrationVersion = 2L;
    }
}
