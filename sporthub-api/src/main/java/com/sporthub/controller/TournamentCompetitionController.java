package com.sporthub.controller;

import com.sporthub.service.TournamentCompetitionReadService;
import com.sporthub.security.CustomUserDetails;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/tournaments/{id}/competition")
public class TournamentCompetitionController {
    private final TournamentCompetitionReadService reads;

    public TournamentCompetitionController(TournamentCompetitionReadService reads) {
        this.reads = reads;
    }

    @GetMapping
    public ResponseEntity<?> read(Authentication auth, @PathVariable long id) {
        if (auth == null
                || !auth.isAuthenticated()
                || !(auth.getPrincipal() instanceof CustomUserDetails user)
                || !user.isEnabled()
                || user.getId() == null
                || user.getId() <= 0)
            throw new BadCredentialsException("TOURNAMENT_AUTHENTICATION_REQUIRED");
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(reads.read(user.getId(), id));
    }

    @ExceptionHandler(BadCredentialsException.class)
    ResponseEntity<?> authentication() {
        return error(401, "TOURNAMENT_AUTHENTICATION_REQUIRED");
    }

    @ExceptionHandler(SecurityException.class)
    ResponseEntity<?> denied() {
        return error(403, "TOURNAMENT_VIEW_FORBIDDEN");
    }

    @ExceptionHandler(com.sporthub.exception.ResourceNotFoundException.class)
    ResponseEntity<?> missing() {
        return error(404, "TOURNAMENT_NOT_FOUND");
    }

    @ExceptionHandler(com.sporthub.exception.ConflictException.class)
    ResponseEntity<?> evidence() {
        return error(409, "COMPETITION_EVIDENCE_UNAVAILABLE");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<?> invalid() {
        return error(400, "INVALID_COMPETITION_REQUEST");
    }

    @ExceptionHandler({
        IllegalStateException.class,
        jakarta.persistence.PersistenceException.class,
        org.springframework.dao.DataAccessException.class
    })
    ResponseEntity<?> unavailable() {
        return error(503, "COMPETITION_READ_NOT_READY");
    }

    @ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    ResponseEntity<?> unavailable(org.springframework.web.server.ResponseStatusException failure) {
        return error(failure.getStatusCode().value(), "COMPETITION_READ_NOT_READY");
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<?> failed() {
        return error(500, "COMPETITION_READ_FAILED");
    }

    private static ResponseEntity<?> error(int status, String code) {
        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .body(java.util.Map.of("code", code));
    }
}
