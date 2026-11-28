package com.sporthub.controller;

import com.sporthub.domain.ranking.SeasonLifecyclePolicy;
import com.sporthub.domain.ranking.SeasonAuthorizationPort.Grant;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.security.CustomUserDetails;
import com.sporthubrank.persistence.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.net.URI;
import java.time.Instant;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

/** Thin HTTP boundary, no transaction annotation: receipts escape only after writer commit.
 * .NET 5e9a1c6c routes; Java VOID additionally requires its accepted version/fingerprint.
 * Authority strings/ADMIN are deliberately not proof of persisted Season grants.
 */
@RestController @RequestMapping("/api/rank-seasons") @Validated
@PreAuthorize("isAuthenticated()")
public class SeasonLifecycleController {
    private final ObjectProvider<JpaSeasonLifecycleWriter> writers;
    private final ObjectProvider<RankSeasonJpaRepository> seasons;
    private final ObjectProvider<SeasonCommandAuthorization> authorizations;
    private final Environment environment;
    public SeasonLifecycleController(ObjectProvider<JpaSeasonLifecycleWriter> writers,
            ObjectProvider<RankSeasonJpaRepository> seasons,ObjectProvider<SeasonCommandAuthorization> authorizations,Environment environment) {
        this.writers=writers; this.seasons=seasons; this.authorizations=authorizations; this.environment=environment;
    }
    private JpaSeasonLifecycleWriter writer(long actor,Grant grant) {
        if(!"true".equals(environment.getProperty("sporthub.rank.seasons.enabled"))) throw unavailable();
        var writer=writers.getIfAvailable(); var authorization=authorizations.getIfAvailable();
        if(writer==null || authorization==null) throw unavailable();
        authorization.require(actor,grant); // Completes BEFORE any sport()/Season query or writer call.
        return writer;
    }
    private ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"SEASON_RUNTIME_NOT_READY");
    }
    public record CreateRequest(@NotNull @Positive Long sportId,@NotNull @Positive Integer seasonNumber,
            @NotBlank @Size(max=150) String name,@NotNull Instant startAt,@NotNull Instant endAt) {}
    // Preserve the existing optional expectedVersion contract for activate/close.
    public record TransitionRequest(@Positive Integer expectedVersion) {}
    public record FinalizeRequest(@NotNull @Positive Integer expectedVersion,
            @NotNull @Pattern(regexp="[0-9A-Fa-f]{64}") String expectedEvidenceFingerprint,
            @NotNull @Pattern(regexp="FINALIZE_SEASON_V1") String confirmation) {}
    public record VoidRequest(@NotNull @Positive Integer expectedVersion,
            @NotNull @Pattern(regexp="[0-9A-Fa-f]{64}") String expectedEvidenceFingerprint,
            @NotBlank @Size(max=500) String reason) {}
    private long actor(Authentication auth) {
        if(auth==null || !auth.isAuthenticated() || !(auth.getPrincipal() instanceof CustomUserDetails user)
                || !user.isEnabled() || user.getId()==null || user.getId()<=0)
            throw new BadCredentialsException("Authenticated server user identity required");
        return user.getId();
    }
    private long sport(long season) {
        var repository=seasons.getIfAvailable(); if(repository==null) throw unavailable();
        return repository.findSportIdBySeasonId(season).orElseThrow(()->new ResourceNotFoundException("Season not found"));
    }
    @PostMapping({"","/"})
    public ResponseEntity<JpaSeasonLifecycleWriter.Receipt> create(Authentication auth,@Valid @RequestBody CreateRequest request) {
        long actor=actor(auth);
        // Strict microseconds remain the owner-approved Java boundary divergence.
        SeasonLifecyclePolicy.utcMicros(request.startAt()); SeasonLifecyclePolicy.utcMicros(request.endAt());
        var result=writer(actor,Grant.MANAGE_RANK_SEASONS).create(new SeasonLifecyclePolicy.Create(request.sportId(),request.seasonNumber(),request.name(),request.startAt(),request.endAt()),actor);
        return result.changed()?ResponseEntity.created(URI.create("/api/rank-seasons/"+result.seasonId())).body(result):ResponseEntity.ok(result);
    }
    @PostMapping({"/{seasonId}/activate","/{seasonId}/activate/"})
    public JpaSeasonLifecycleWriter.Receipt activate(Authentication auth,@PathVariable @Positive long seasonId,@Valid @RequestBody TransitionRequest request) {
        long actor=actor(auth); return writer(actor,Grant.MANAGE_RANK_SEASONS).activate(sport(seasonId),seasonId,request.expectedVersion(),actor);
    }
    @PostMapping({"/{seasonId}/close","/{seasonId}/close/"})
    public JpaSeasonLifecycleWriter.Receipt close(Authentication auth,@PathVariable @Positive long seasonId,@Valid @RequestBody TransitionRequest request) {
        long actor=actor(auth); return writer(actor,Grant.MANAGE_RANK_SEASONS).close(sport(seasonId),seasonId,request.expectedVersion(),actor);
    }
    @PostMapping({"/{seasonId}/finalize","/{seasonId}/finalize/"})
    public JpaSeasonLifecycleWriter.Receipt finalizeSeason(Authentication auth,@PathVariable @Positive long seasonId,@Valid @RequestBody FinalizeRequest request) {
        long actor=actor(auth); return writer(actor,Grant.FINALIZE_RANK_SEASONS).finalizeSeason(sport(seasonId),seasonId,request.expectedVersion(),actor,request.expectedEvidenceFingerprint(),request.confirmation());
    }
    @PostMapping({"/{seasonId}/void","/{seasonId}/void/"})
    public JpaSeasonLifecycleWriter.Receipt voidSeason(Authentication auth,@PathVariable @Positive long seasonId,@Valid @RequestBody VoidRequest request) {
        long actor=actor(auth); return writer(actor,Grant.MANAGE_RANK_SEASONS).voidSeason(sport(seasonId),seasonId,request.expectedVersion(),actor,request.expectedEvidenceFingerprint(),request.reason());
    }
}
