package com.sporthub.controller;

import com.sporthub.service.*;
import com.sporthub.security.CustomUserDetails;
import java.time.Instant;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@RestController
@RequestMapping("/api/admin/tournaments/{tournament}/matches/{match}")
public class TournamentMatchLifecycleV2Controller {
    private final ObjectProvider<JpaTournamentMatchLifecycle> writers;

    public TournamentMatchLifecycleV2Controller(
            ObjectProvider<JpaTournamentMatchLifecycle> writers) {
        this.writers = writers;
    }

    public record Schedule(
            String commandId, long expectedVersion, long courtId, Instant start, Instant end) {
        @com.fasterxml.jackson.annotation.JsonAnySetter
        public void reject(String field, Object value) {
            throw new IllegalArgumentException("UNEXPECTED_SCHEDULE_FIELD");
        }
    }

    public record Start(String commandId, long expectedVersion) {
        @com.fasterxml.jackson.annotation.JsonAnySetter
        public void reject(String field, Object value) {
            throw new IllegalArgumentException("UNEXPECTED_START_FIELD");
        }
    }

    public record Capability(
            boolean available, String reason, JpaTournamentMatchLifecycle.Context context) {}

    @org.springframework.security.access.prepost.PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAnyAuthority('MANAGE_MATCHES','MANAGE_TOURNAMENTS') and @contractScope.matchAllowed(authentication,#match)")
    @GetMapping("/lifecycle-capabilities")
    public Capability capabilities(
            Authentication auth, @PathVariable long tournament, @PathVariable long match) {
        actor(auth);
        if (tournament <= 0 || match <= 0)
            throw new IllegalArgumentException("INVALID_MATCH_SCOPE");
        var w = writers.getIfAvailable();
        if (w == null) return new Capability(false, "MATCH_LIFECYCLE_NOT_READY", null);
        try {
            w.requireAvailable();
            return new Capability(true, null, w.context(actor(auth), tournament, match));
        } catch (com.sporthub.exception.ConflictException | IllegalStateException unavailable) {
            return new Capability(false, "MATCH_SCHEMA_NOT_READY", null);
        }
    }

    @org.springframework.security.access.prepost.PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAuthority('MANAGE_MATCHES') and @contractScope.matchAllowed(authentication,#match)")
    @GetMapping("/lifecycle-commands/{commandId}")
    public JpaTournamentMatchLifecycle.Inspection inspect(
            Authentication auth,
            @PathVariable long tournament,
            @PathVariable long match,
            @PathVariable String commandId,
            @RequestParam String operation,
            @RequestParam long expectedVersion,
            @RequestParam String context) {
        return writer().inspectCommand(
                        actor(auth),
                        tournament,
                        match,
                        commandId,
                        operation,
                        expectedVersion,
                        context);
    }

    @org.springframework.security.access.prepost.PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAuthority('MANAGE_TOURNAMENTS') and @contractScope.matchAllowed(authentication,#match) and @contractScope.courtAllowed(authentication,#c.courtId)")
    @PostMapping("/schedule-v2")
    public Object schedule(
            Authentication auth,
            @PathVariable long tournament,
            @PathVariable long match,
            @RequestBody Schedule c) {
        return writer().execute(
                        actor(auth),
                        tournament,
                        match,
                        new JpaTournamentMatchLifecycle.Command(
                                c.commandId(),
                                c.expectedVersion(),
                                c.courtId(),
                                c.start(),
                                c.end()));
    }

    @org.springframework.security.access.prepost.PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAuthority('MANAGE_MATCHES') and @contractScope.matchAllowed(authentication,#match)")
    @PostMapping("/start-v2")
    public Object start(
            Authentication auth,
            @PathVariable long tournament,
            @PathVariable long match,
            @RequestBody Start c) {
        return writer().execute(
                        actor(auth),
                        tournament,
                        match,
                        JpaTournamentMatchLifecycle.Command.start(
                                c.commandId(), c.expectedVersion()));
    }

    @ExceptionHandler(SecurityException.class)
    public org.springframework.http.ResponseEntity<com.sporthub.dto.response.ErrorResponse>
            forbidden() {
        return org.springframework.http.ResponseEntity.status(403)
                .body(
                        new com.sporthub.dto.response.ErrorResponse(
                                403, "PERSISTED_LIFECYCLE_PERMISSION_REQUIRED"));
    }

    private JpaTournamentMatchLifecycle writer() {
        var w = writers.getIfAvailable();
        if (w == null)
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, "MATCH_LIFECYCLE_NOT_READY");
        return w;
    }

    private long actor(Authentication a) {
        if (a == null
                || !a.isAuthenticated()
                || !(a.getPrincipal() instanceof CustomUserDetails u)
                || !u.isEnabled()
                || u.getId() == null
                || u.getId() <= 0) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return ((CustomUserDetails) a.getPrincipal()).getId();
    }
}
