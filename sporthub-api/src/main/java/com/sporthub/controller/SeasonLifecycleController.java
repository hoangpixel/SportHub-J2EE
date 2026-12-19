package com.sporthub.controller;

import com.sporthub.domain.ranking.SeasonLifecyclePolicy;
import com.sporthub.domain.ranking.SeasonEvidencePort;
import com.sporthub.domain.ranking.SeasonAuthorizationPort.Grant;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.security.CustomUserDetails;
import com.sporthubrank.persistence.*;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletResponse;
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

@RestController
@RequestMapping("/api/rank-seasons")
@Validated
@PreAuthorize("isAuthenticated()")
public class SeasonLifecycleController {
    private final ObjectProvider<JpaSeasonLifecycleWriter> writers;
    private final ObjectProvider<RankSeasonJpaRepository> seasons;
    private final ObjectProvider<SeasonCommandAuthorization> authorizations;
    private final Environment environment;

    public SeasonLifecycleController(
            ObjectProvider<JpaSeasonLifecycleWriter> writers,
            ObjectProvider<RankSeasonJpaRepository> seasons,
            ObjectProvider<SeasonCommandAuthorization> authorizations,
            Environment environment) {
        this.writers = writers;
        this.seasons = seasons;
        this.authorizations = authorizations;
        this.environment = environment;
    }

    private JpaSeasonLifecycleWriter writer(long actor, Grant grant) {
        if (!"true".equals(environment.getProperty("sporthub.rank.seasons.enabled")))
            throw unavailable();
        var writer = writers.getIfAvailable();
        var authorization = authorizations.getIfAvailable();
        if (writer == null || authorization == null) throw unavailable();
        authorization.require(actor, grant);
        return writer;
    }

    void requireManager(Authentication auth) {
        writer(actor(auth), Grant.MANAGE_RANK_SEASONS);
    }

    private ResponseStatusException unavailable() {
        return new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE, "SEASON_RUNTIME_NOT_READY");
    }

    public record CreateRequest(
            @NotNull @Positive Long sportId,
            @NotNull @Positive Integer seasonNumber,
            @NotBlank @Size(max = 150) String name,
            @NotNull Instant startAt,
            @NotNull Instant endAt) {}

    public record TransitionRequest(@Positive Integer expectedVersion) {}

    public record FinalizeRequest(
            @NotNull @Positive Integer expectedVersion,
            @NotNull @Pattern(regexp = "[0-9A-Fa-f]{64}") String expectedEvidenceFingerprint,
            @NotNull @Pattern(regexp = "FINALIZE_SEASON_V1") String confirmation) {}

    public record VoidRequest(
            @NotNull @Positive Integer expectedVersion,
            @NotNull @Pattern(regexp = "[0-9A-Fa-f]{64}") String expectedEvidenceFingerprint,
            @NotBlank @Size(max = 500) String reason) {}

    private long actor(Authentication auth) {
        if (auth == null
                || !auth.isAuthenticated()
                || !(auth.getPrincipal() instanceof CustomUserDetails user)
                || !user.isEnabled()
                || user.getId() == null
                || user.getId() <= 0)
            throw new BadCredentialsException("Authenticated server user identity required");
        return user.getId();
    }

    private long sport(long season) {
        var repository = seasons.getIfAvailable();
        if (repository == null) throw unavailable();
        return repository
                .findSportIdBySeasonId(season)
                .orElseThrow(() -> new ResourceNotFoundException("Season not found"));
    }

    public record PreviewResponse(
            String operation,
            long sportId,
            long seasonId,
            int expectedVersion,
            SeasonEvidencePort.Status evidenceStatus,
            String expectedEvidenceFingerprint,
            SeasonEvidencePort.EmptyClassification classification) {}

    @GetMapping({"/{seasonId}/finalize-preview", "/{seasonId}/finalize-preview/"})
    public PreviewResponse finalizePreview(
            Authentication auth,
            @PathVariable @Positive long seasonId,
            HttpServletResponse response) {
        return preview(auth, seasonId, true, response);
    }

    @GetMapping({"/{seasonId}/void-preview", "/{seasonId}/void-preview/"})
    public PreviewResponse voidPreview(
            Authentication auth,
            @PathVariable @Positive long seasonId,
            HttpServletResponse response) {
        return preview(auth, seasonId, false, response);
    }

    private PreviewResponse preview(
            Authentication auth, long seasonId, boolean finalize, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        long actor = actor(auth);
        var writer =
                writer(actor, finalize ? Grant.FINALIZE_RANK_SEASONS : Grant.MANAGE_RANK_SEASONS);
        var result = writer.terminalEvidence(sport(seasonId), seasonId, actor, finalize);
        var scope = result.scope();
        switch (scope.status()) {
            case MISSING ->
                    throw new ResponseStatusException(
                            HttpStatus.SERVICE_UNAVAILABLE, "SEASON_EVIDENCE_UNAVAILABLE");
            case UNKNOWN, BLOCKED ->
                    throw new ConflictException("SEASON_EVIDENCE_" + scope.status());
            case VERIFIED -> {}
        }
        return new PreviewResponse(
                finalize ? "FINALIZE" : "VOID",
                scope.sportId(),
                scope.seasonId(),
                scope.version(),
                scope.status(),
                result.fingerprint(),
                result.classification());
    }

    @PostMapping({"", "/"})
    public ResponseEntity<JpaSeasonLifecycleWriter.Receipt> create(
            Authentication auth, @Valid @RequestBody CreateRequest request) {
        long actor = actor(auth);

        SeasonLifecyclePolicy.utcMicros(request.startAt());
        SeasonLifecyclePolicy.utcMicros(request.endAt());
        var result =
                writer(actor, Grant.MANAGE_RANK_SEASONS)
                        .create(
                                new SeasonLifecyclePolicy.Create(
                                        request.sportId(),
                                        request.seasonNumber(),
                                        request.name(),
                                        request.startAt(),
                                        request.endAt()),
                                actor);
        return result.changed()
                ? ResponseEntity.created(URI.create("/api/rank-seasons/" + result.seasonId()))
                        .body(result)
                : ResponseEntity.ok(result);
    }

    @PostMapping({"/{seasonId}/activate", "/{seasonId}/activate/"})
    public JpaSeasonLifecycleWriter.Receipt activate(
            Authentication auth,
            @PathVariable @Positive long seasonId,
            @Valid @RequestBody TransitionRequest request) {
        long actor = actor(auth);
        return writer(actor, Grant.MANAGE_RANK_SEASONS)
                .activate(sport(seasonId), seasonId, request.expectedVersion(), actor);
    }

    @PostMapping({"/{seasonId}/close", "/{seasonId}/close/"})
    public JpaSeasonLifecycleWriter.Receipt close(
            Authentication auth,
            @PathVariable @Positive long seasonId,
            @Valid @RequestBody TransitionRequest request) {
        long actor = actor(auth);
        return writer(actor, Grant.MANAGE_RANK_SEASONS)
                .close(sport(seasonId), seasonId, request.expectedVersion(), actor);
    }

    @PostMapping({"/{seasonId}/finalize", "/{seasonId}/finalize/"})
    public JpaSeasonLifecycleWriter.Receipt finalizeSeason(
            Authentication auth,
            @PathVariable @Positive long seasonId,
            @Valid @RequestBody FinalizeRequest request) {
        long actor = actor(auth);
        return writer(actor, Grant.FINALIZE_RANK_SEASONS)
                .finalizeSeason(
                        sport(seasonId),
                        seasonId,
                        request.expectedVersion(),
                        actor,
                        request.expectedEvidenceFingerprint(),
                        request.confirmation());
    }

    @PostMapping({"/{seasonId}/void", "/{seasonId}/void/"})
    public JpaSeasonLifecycleWriter.Receipt voidSeason(
            Authentication auth,
            @PathVariable @Positive long seasonId,
            @Valid @RequestBody VoidRequest request) {
        long actor = actor(auth);
        return writer(actor, Grant.MANAGE_RANK_SEASONS)
                .voidSeason(
                        sport(seasonId),
                        seasonId,
                        request.expectedVersion(),
                        actor,
                        request.expectedEvidenceFingerprint(),
                        request.reason());
    }
}
