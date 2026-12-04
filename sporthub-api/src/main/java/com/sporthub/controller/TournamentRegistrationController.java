package com.sporthub.controller;

import com.sporthub.dto.request.RankedRegistrationCommandRequest;
import com.sporthub.dto.request.RankedRegistrationApprovalRequest;
import com.sporthub.security.CustomUserDetails;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/tournaments/{tournamentId}/registrations")
public class TournamentRegistrationController {
    @PostMapping({"", "/"})
    public void submit(
            Authentication auth,
            @PathVariable long tournamentId,
            @RequestBody RankedRegistrationCommandRequest request) {
        actor(auth);
        scope(tournamentId);
        throw unavailable();
    }

    @PostMapping({"/{entryId}/approve", "/{entryId}/approve/"})
    public void approve(
            Authentication auth,
            @PathVariable long tournamentId,
            @PathVariable long entryId,
            @RequestBody RankedRegistrationApprovalRequest request) {
        actor(auth);
        scope(tournamentId);
        scope(entryId);
        throw unavailable();
    }

    public record Capabilities(
            boolean submitAvailable,
            boolean approveAvailable,
            boolean inventoryAvailable,
            String reason) {}

    @GetMapping("/capabilities")
    public org.springframework.http.ResponseEntity<Capabilities> capabilities(
            Authentication auth, @PathVariable long tournamentId) {
        actor(auth);
        scope(tournamentId);
        return org.springframework.http.ResponseEntity.ok()
                .cacheControl(org.springframework.http.CacheControl.noStore())
                .body(
                        new Capabilities(
                                false, false, false, "TOURNAMENT_REGISTRATION_RUNTIME_NOT_READY"));
    }

    @GetMapping({"", "/"})
    public void registrations(
            Authentication auth,
            @PathVariable long tournamentId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        actor(auth);
        scope(tournamentId);
        if (status != null && !java.util.Set.of("PENDING", "APPROVED").contains(status)
                || page < 0
                || size < 1
                || size > 50
                || page > Integer.MAX_VALUE / size)
            throw new IllegalArgumentException("INVALID_REGISTRATION_PAGE");
        throw unavailable();
    }

    private static void actor(Authentication auth) {
        if (auth == null
                || !auth.isAuthenticated()
                || !(auth.getPrincipal() instanceof CustomUserDetails user)
                || !user.isEnabled()
                || user.getId() == null
                || user.getId() <= 0)
            throw new BadCredentialsException("TOURNAMENT_AUTHENTICATION_REQUIRED");
    }

    private static void scope(long id) {
        if (id <= 0) throw new IllegalArgumentException("INVALID_TOURNAMENT_SCOPE");
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE, "TOURNAMENT_REGISTRATION_RUNTIME_NOT_READY");
    }
}
