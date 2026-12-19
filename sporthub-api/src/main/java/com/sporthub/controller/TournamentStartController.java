package com.sporthub.controller;

import com.sporthub.dto.response.ErrorResponse;
import com.sporthub.security.CustomUserDetails;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.converter.HttpMessageNotReadableException;

@RestController
@RequestMapping("/api/admin/tournaments/{id}")
public class TournamentStartController {
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.beans.factory.ObjectProvider<
                    com.sporthubrank.persistence.TournamentStartWriter>
            writers;

    private com.sporthubrank.persistence.TournamentStartWriter writer() {
        return writers == null ? null : writers.getIfAvailable();
    }

    public static final String BLOCKED = "TOURNAMENT_STRUCTURE_STORAGE_NOT_APPROVED";

    public record Command(String commandId, long expectedVersion) {
        public Command {
            if (commandId == null
                    || !java.util.UUID.fromString(commandId).toString().equals(commandId)
                    || expectedVersion <= 0)
                throw new IllegalArgumentException("INVALID_START_COMMAND");
        }
    }

    public record Capabilities(boolean available, String reason) {}

    @GetMapping("/competition-capabilities")
    public Capabilities capabilities(Authentication auth, @PathVariable long id) {
        require(auth, id);
        var w = writer();
        return new Capabilities(w != null && w.available(), w == null ? BLOCKED : null);
    }

    @GetMapping("/start-readiness")
    public ResponseEntity<com.sporthubrank.persistence.TournamentStartWriter.Inspection> readiness(
            Authentication auth, @PathVariable long id) {
        require(auth, id);
        var w = writer();
        var result =
                w == null
                        ? new com.sporthubrank.persistence.TournamentStartWriter.Inspection(
                                false,
                                false,
                                Long.toString(id),
                                null,
                                null,
                                null,
                                false,
                                null,
                                java.util.List.of("RUNTIME_NOT_READY"))
                        : w.readiness(actor(auth), id);
        return ResponseEntity.ok()
                .cacheControl(org.springframework.http.CacheControl.noStore())
                .body(result);
    }

    @PostMapping("/start")
    public ResponseEntity<?> start(
            Authentication auth, @PathVariable long id, @RequestBody Command command) {
        require(auth, id);
        if (command == null) throw new IllegalArgumentException();
        var w = writer();
        return w == null
                ? unavailable()
                : ResponseEntity.ok(
                        w.start(
                                actor(auth),
                                id,
                                new com.sporthubrank.persistence.TournamentStartWriter.Command(
                                        command.commandId(), command.expectedVersion())));
    }

    @GetMapping("/structure")
    public ResponseEntity<?> structure(Authentication auth, @PathVariable long id) {
        require(auth, id);
        var w = writer();
        return w == null ? unavailable() : ResponseEntity.ok(w.readCurrent(actor(auth), id));
    }

    private ResponseEntity<ErrorResponse> unavailable() {
        return ResponseEntity.status(503).body(new ErrorResponse(503, BLOCKED));
    }

    private long actor(Authentication auth) {
        return ((CustomUserDetails) auth.getPrincipal()).getId();
    }

    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<ErrorResponse> denied() {
        return ResponseEntity.status(403)
                .body(new ErrorResponse(403, "TOURNAMENT_START_FORBIDDEN"));
    }

    @ExceptionHandler(com.sporthub.exception.ForbiddenException.class)
    public ResponseEntity<ErrorResponse> forbidden() {
        return ResponseEntity.status(403)
                .body(new ErrorResponse(403, "TOURNAMENT_VENUE_FORBIDDEN"));
    }

    @ExceptionHandler(com.sporthub.exception.ConflictException.class)
    public ResponseEntity<ErrorResponse> conflict(
            com.sporthub.exception.ConflictException failure) {
        return ResponseEntity.status(409)
                .body(
                        new ErrorResponse(
                                409,
                                "TOURNAMENT_LOCATION_UNAVAILABLE".equals(failure.getMessage())
                                        ? "TOURNAMENT_LOCATION_UNAVAILABLE"
                                        : "TOURNAMENT_START_CONFLICT"));
    }

    @ExceptionHandler(com.sporthub.exception.ResourceNotFoundException.class)
    public ResponseEntity<ErrorResponse> missing() {
        return ResponseEntity.status(404)
                .body(new ErrorResponse(404, "TOURNAMENT_STRUCTURE_NOT_FOUND"));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ErrorResponse> notReady() {
        return unavailable();
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> failed() {
        return ResponseEntity.status(500).body(new ErrorResponse(500, "TOURNAMENT_START_FAILED"));
    }

    private void require(Authentication auth, long id) {
        if (auth == null
                || !auth.isAuthenticated()
                || !(auth.getPrincipal() instanceof CustomUserDetails u)
                || !u.isEnabled()
                || u.getId() == null
                || u.getId() <= 0) throw new BadCredentialsException("AUTHENTICATION_REQUIRED");
        if (id <= 0) throw new IllegalArgumentException();
    }

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ErrorResponse> unauthorized() {
        return ResponseEntity.status(401).body(new ErrorResponse(401, "AUTHENTICATION_REQUIRED"));
    }

    @ExceptionHandler({
        IllegalArgumentException.class,
        HttpMessageNotReadableException.class,
        org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<ErrorResponse> invalid(Exception failure) {
        return ResponseEntity.badRequest()
                .body(
                        new ErrorResponse(
                                400,
                                "TOURNAMENT_VENUE_REQUIRED".equals(failure.getMessage())
                                        ? "TOURNAMENT_VENUE_REQUIRED"
                                        : "INVALID_START_COMMAND"));
    }
}
