package com.sporthub.controller;

import com.sporthub.domain.tournament.TournamentMatchResultCommand;
import com.sporthub.dto.response.ErrorResponse;
import com.sporthub.security.CustomUserDetails;
import com.sporthub.service.*;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/tournaments/{id}/matches/{match}")
public class TournamentResultV2Controller {
    private final ObjectProvider<TournamentResultV2Access> services;

    public TournamentResultV2Controller(ObjectProvider<TournamentResultV2Access> services) {
        this.services = services;
    }

    public record Attestation(
            String commandId, long expectedVersion, Integer homeFairPlay, Integer awayFairPlay) {
        public Attestation {
            new JpaTournamentFairPlayRecorder.Command(
                    commandId, expectedVersion, homeFairPlay, awayFairPlay);
        }

        @com.fasterxml.jackson.annotation.JsonAnySetter
        public void reject(String field, Object value) {
            throw new IllegalArgumentException("UNEXPECTED_ATTESTATION_FIELD");
        }

        JpaTournamentFairPlayRecorder.Command command() {
            return new JpaTournamentFairPlayRecorder.Command(
                    commandId, expectedVersion, homeFairPlay, awayFairPlay);
        }
    }

    public record Result(
            String commandId,
            long expectedVersion,
            Integer homeScore,
            Integer awayScore,
            List<Long> team1Players,
            List<Long> team2Players) {
        public Result {
            if (homeScore == null || awayScore == null)
                throw new IllegalArgumentException("EXPLICIT_SCORES_REQUIRED");
            new TournamentMatchResultCommand(
                    commandId, expectedVersion, homeScore, awayScore, team1Players, team2Players);
        }

        @com.fasterxml.jackson.annotation.JsonAnySetter
        public void reject(String field, Object value) {
            throw new IllegalArgumentException("UNEXPECTED_RESULT_FIELD");
        }

        TournamentMatchResultCommand command() {
            return new TournamentMatchResultCommand(
                    commandId, expectedVersion, homeScore, awayScore, team1Players, team2Players);
        }
    }

    private void authenticate(Authentication auth, long tournament, long match) {
        if (auth == null
                || !auth.isAuthenticated()
                || !(auth.getPrincipal() instanceof CustomUserDetails u)
                || !u.isEnabled()
                || u.getId() == null
                || u.getId() <= 0) throw new BadCredentialsException("AUTH_REQUIRED");
        if (tournament <= 0 || match <= 0)
            throw new IllegalArgumentException("INVALID_MATCH_SCOPE");
    }

    private TournamentResultV2Access service() {
        var s = services.getIfAvailable();
        if (s == null) throw new IllegalStateException("V2_UNAVAILABLE");
        s.requireAvailable();
        return s;
    }

    @org.springframework.security.access.prepost.PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAuthority('MANAGE_MATCHES') and @contractScope.matchAllowed(authentication,#match)")
    @PostMapping("/fair-play-attestation")
    public JpaTournamentFairPlayRecorder.Receipt attest(
            Authentication a,
            @PathVariable long id,
            @PathVariable long match,
            @RequestBody Attestation input) {
        authenticate(a, id, match);
        if (input == null) throw new IllegalArgumentException();
        return service().attest(id, match, input.command());
    }

    @org.springframework.security.access.prepost.PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAuthority('MANAGE_MATCHES') and @contractScope.matchAllowed(authentication,#match)")
    @PostMapping("/result-v2")
    public TournamentResultWorkflow.Receipt result(
            Authentication a,
            @PathVariable long id,
            @PathVariable long match,
            @RequestBody Result input) {
        authenticate(a, id, match);
        if (input == null) throw new IllegalArgumentException();
        return service().result(id, match, input.command());
    }

    @org.springframework.security.access.prepost.PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAuthority('MANAGE_MATCHES') and @contractScope.matchAllowed(authentication,#match)")
    @GetMapping("/result-v2")
    public JpaTournamentResultStore.MatchRead read(
            Authentication a, @PathVariable long id, @PathVariable long match) {
        authenticate(a, id, match);
        return service().read(id, match);
    }

    @org.springframework.security.access.prepost.PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAuthority('MANAGE_MATCHES') and @contractScope.matchAllowed(authentication,#match)")
    @GetMapping("/competition-results-v2")
    public TournamentResultWorkflow.View competition(
            Authentication a, @PathVariable long id, @PathVariable long match) {
        authenticate(a, id, match);
        return service().competition(id, match);
    }

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ErrorResponse> unauthorized() {
        return error(401, "AUTHENTICATION_REQUIRED");
    }

    @ExceptionHandler({
        SecurityException.class,
        org.springframework.security.access.AccessDeniedException.class
    })
    public ResponseEntity<ErrorResponse> forbidden() {
        return error(403, "RESULT_V2_FORBIDDEN");
    }

    @ExceptionHandler(com.sporthub.exception.ConflictException.class)
    public ResponseEntity<ErrorResponse> conflict(
            com.sporthub.exception.ConflictException exception) {
        String reason = exception.getMessage();
        if (reason != null && reason.matches("[A-Z][A-Z0-9_]{1,100}"))
            org.slf4j.LoggerFactory.getLogger(getClass()).warn("RESULT_V2_CONFLICT:{}", reason);
        return error(409, "RESULT_V2_CONFLICT");
    }

    @ExceptionHandler(com.sporthub.exception.ResourceNotFoundException.class)
    public ResponseEntity<ErrorResponse> missing() {
        return error(404, "RESULT_V2_NOT_FOUND");
    }

    @ExceptionHandler({
        IllegalArgumentException.class,
        org.springframework.http.converter.HttpMessageNotReadableException.class,
        org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<ErrorResponse> invalid() {
        return error(400, "INVALID_RESULT_V2_COMMAND");
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ErrorResponse> unavailable() {
        return error(503, "RESULT_V2_NOT_READY");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> failure() {
        return error(500, "RESULT_V2_FAILED_RECONCILE_ORIGINAL_COMMAND");
    }

    private ResponseEntity<ErrorResponse> error(int status, String message) {
        return ResponseEntity.status(status).body(new ErrorResponse(status, message));
    }
}
