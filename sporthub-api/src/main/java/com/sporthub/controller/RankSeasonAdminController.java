package com.sporthub.controller;

import com.sporthub.config.CloudRuntime;
import com.sporthub.domain.ranking.SeasonAuthorizationPort.Grant;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.service.MatchLifecycleService;
import com.sporthub.service.RankSeasonAdminReader;
import com.sporthub.service.RankSeasonScheduler;
import com.sporthubrank.persistence.RankPersistenceException;
import com.sporthubrank.persistence.SeasonCommandAuthorization;
import com.sporthubrank.persistence.SeasonWorkflowV2;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.function.Supplier;

@RestController
@RequestMapping("/api/rank-seasons")
@PreAuthorize("hasAuthority('MANAGE_RANK_SEASONS')")
public class RankSeasonAdminController {
    private final RankSeasonAdminReader reader;
    private final ObjectProvider<SeasonWorkflowV2> workflows;
    private final ObjectProvider<RankSeasonScheduler> scheduler;
    private final SeasonCommandAuthorization authorization;
    private final Environment environment;

    public RankSeasonAdminController(
            RankSeasonAdminReader reader,
            ObjectProvider<SeasonWorkflowV2> workflows,
            ObjectProvider<RankSeasonScheduler> scheduler,
            MatchLifecycleService matches,
            JpaTransactionManager manager,
            Environment environment) {
        this.reader = reader;
        this.workflows = workflows;
        this.scheduler = scheduler;
        this.authorization =
                new SeasonCommandAuthorization(matches.seasonPersistenceContext(), manager);
        this.environment = environment;
    }

    @GetMapping
    public RankSeasonAdminReader.Page<RankSeasonAdminReader.Season> list(
            Authentication auth,
            @RequestParam(required = false) Long sportId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return read(auth, () -> reader.list(sportId, status, category, search, page, size));
    }

    @GetMapping("/{id:\\d+}")
    public RankSeasonAdminReader.Detail detail(
            Authentication auth,
            @PathVariable long id,
            @RequestParam(required = false) Long sportId,
            @RequestParam(defaultValue = "0") int auditPage,
            @RequestParam(defaultValue = "20") int auditSize) {
        return read(auth, () -> reader.detail(id, sportId, auditPage, auditSize));
    }

    @GetMapping("/readiness")
    public RankSeasonAdminReader.Overview overview(
            Authentication auth,
            @RequestParam(required = false) Long sportId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return read(auth, () -> reader.overview(sportId, page, size));
    }

    @GetMapping("/{id:\\d+}/readiness")
    public RankSeasonAdminReader.Readiness readiness(
            Authentication auth,
            @PathVariable long id,
            @RequestParam(required = false) Long sportId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return read(
                auth,
                () -> {
                    var season = reader.requiredSeason(id, sportId);
                    var result = reader.readiness(id, sportId, page, size);
                    if (!"CLOSING".equals(season.status()) || !"CLOSING".equals(result.status()))
                        return result;
                    long actor = SeasonRegistrationV2Controller.actor(auth);
                    var workflow = workflows.getObject();
                    String empty = terminal(workflow, actor, season, false);
                    String finalize =
                            auth.getAuthorities().stream()
                                            .anyMatch(
                                                    g ->
                                                            g.getAuthority()
                                                                    .equals(
                                                                            "FINALIZE_RANK_SEASONS"))
                                    ? terminal(workflow, actor, season, true)
                                    : "NOT_AUTHORIZED";
                    if (reader.requiredSeason(id, sportId).version() != season.version())
                        throw new ConflictException("SEASON_CHANGED_DURING_READ");
                    return result.withTerminalEvidence(finalize, empty);
                });
    }

    private static String terminal(
            SeasonWorkflowV2 workflow,
            long actor,
            RankSeasonAdminReader.Season season,
            boolean finalize) {
        try {
            var result =
                    workflow.terminalPreview(
                            actor,
                            Long.parseLong(season.sportId()),
                            Long.parseLong(season.id()),
                            finalize);
            if (result == null || result.scope() == null) return "UNKNOWN";
            if (result.scope().sportId() != Long.parseLong(season.sportId())
                    || result.scope().seasonId() != Long.parseLong(season.id())
                    || result.scope().version() != season.version()) return "UNKNOWN";
            if (!finalize
                    && result.scope().status().name().equals("VERIFIED")
                    && (result.classification() == null
                            || result.classification().name().equals("C"))) return "NOT_ELIGIBLE";
            return result.scope().status().name();
        } catch (SecurityException failure) {
            return "NOT_AUTHORIZED";
        } catch (ConflictException failure) {
            return "BLOCKED";
        } catch (IllegalStateException failure) {
            return "UNKNOWN";
        }
    }

    public record SchedulerStatus(
            boolean enabled,
            boolean configured,
            String runtimeMode,
            String reason,
            long pollIntervalSeconds,
            int batchSize,
            String instanceId,
            Object lastTick,
            String scope) {}

    @GetMapping("/scheduler")
    public SchedulerStatus scheduler(Authentication auth) {
        return read(
                auth,
                () -> {
                    boolean runtime = CloudRuntime.active(environment);
                    boolean configured =
                            environment.getProperty(
                                    "sporthub.rank-seasons.scheduler.enabled",
                                    Boolean.class,
                                    false);
                    long delay =
                            environment.getProperty(
                                    "sporthub.rank-seasons.scheduler.delay-ms", Long.class, 60000L);
                    boolean enabled = !runtime && scheduler.getIfAvailable() != null;
                    return new SchedulerStatus(
                            enabled,
                            configured,
                            runtime ? "V27_WORKFLOW_V2" : "LOCAL_LEGACY",
                            runtime
                                    ? "V27_AUTOMATION_UNAVAILABLE"
                                    : enabled ? null : "SCHEDULER_DISABLED",
                            Math.max(1, delay) / 1000,
                            RankSeasonScheduler.BATCH_SIZE,
                            null,
                            null,
                            "DUE_SEASONS");
                });
    }

    private <T> T read(Authentication auth, Supplier<T> operation) {
        try {
            long actor = SeasonRegistrationV2Controller.actor(auth);
            if (workflows.getIfAvailable() == null) throw unavailable();
            authorization.require(actor, Grant.MANAGE_RANK_SEASONS);
            return operation.get();
        } catch (BadCredentialsException failure) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "SEASON_AUTHENTICATION_REQUIRED");
        } catch (SecurityException | AccessDeniedException failure) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "SEASON_ADMIN_FORBIDDEN");
        } catch (ResourceNotFoundException failure) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, failure.getMessage());
        } catch (IllegalArgumentException failure) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "INVALID_SEASON_ADMIN_REQUEST");
        } catch (ConflictException failure) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "SEASON_ADMIN_CONFLICT");
        } catch (DataAccessException | RankPersistenceException | IllegalStateException failure) {
            throw unavailable();
        }
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE, "SEASON_ADMIN_NOT_READY");
    }
}
