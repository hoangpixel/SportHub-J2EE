package com.sporthub.controller;

import com.sporthub.dto.response.ErrorResponse;
import com.sporthub.security.CustomUserDetails;
import com.sporthub.service.TournamentResultWorkflow;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/tournaments/{id}")
public class TournamentResultController {
    private final ObjectProvider<TournamentResultWorkflow> writers;

    public TournamentResultController(ObjectProvider<TournamentResultWorkflow> writers) {
        this.writers = writers;
    }

    public record Capability(boolean writable, String reason) {}

    private TournamentResultWorkflow writer() {
        var w = writers.getIfAvailable();
        if (w == null) throw new IllegalStateException();
        return w;
    }

    private long actor(Authentication a, long id) {
        if (a == null
                || !a.isAuthenticated()
                || !(a.getPrincipal() instanceof CustomUserDetails u)
                || !u.isEnabled()
                || u.getId() == null
                || u.getId() <= 0) throw new BadCredentialsException("AUTH_REQUIRED");
        if (id <= 0) throw new IllegalArgumentException();
        return u.getId();
    }

    @GetMapping("/results-capabilities")
    public Capability capabilities(Authentication a, @PathVariable long id) {
        actor(a, id);
        var w = writers.getIfAvailable();
        return w == null
                ? new Capability(false, "RESULT_STORAGE_AND_SETTLEMENT_NOT_APPROVED")
                : new Capability(w.available(), null);
    }

    @GetMapping("/results")
    public TournamentResultWorkflow.View results(Authentication a, @PathVariable long id) {
        long actor = actor(a, id);
        return writer().read(actor, id);
    }

    @PostMapping("/matches/{match}/result")
    public TournamentResultWorkflow.Receipt record(
            Authentication a,
            @PathVariable long id,
            @PathVariable long match,
            @RequestBody TournamentResultWorkflow.Command command) {
        long actor = actor(a, id);
        if (match <= 0 || command == null) throw new IllegalArgumentException();
        return writer().record(actor, id, match, command);
    }

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ErrorResponse> auth() {
        return error(401, "AUTHENTICATION_REQUIRED");
    }

    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<ErrorResponse> denied() {
        return error(403, "RESULT_FORBIDDEN");
    }

    @ExceptionHandler(com.sporthub.exception.ConflictException.class)
    public ResponseEntity<ErrorResponse> conflict() {
        return error(409, "RESULT_CONFLICT");
    }

    @ExceptionHandler(com.sporthub.exception.ResourceNotFoundException.class)
    public ResponseEntity<ErrorResponse> missing() {
        return error(404, "RESULT_NOT_FOUND");
    }

    @ExceptionHandler({
        IllegalArgumentException.class,
        org.springframework.http.converter.HttpMessageNotReadableException.class,
        org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<ErrorResponse> invalid() {
        return error(400, "INVALID_RESULT_COMMAND");
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ErrorResponse> unavailable() {
        return error(503, "RESULT_STORAGE_AND_SETTLEMENT_NOT_APPROVED");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> failed() {
        return error(500, "RESULT_FAILED");
    }

    private ResponseEntity<ErrorResponse> error(int status, String message) {
        return ResponseEntity.status(status).body(new ErrorResponse(status, message));
    }
}
