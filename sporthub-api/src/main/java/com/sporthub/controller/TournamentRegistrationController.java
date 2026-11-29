package com.sporthub.controller;

import com.sporthub.dto.request.TournamentRegistrationRequests.*;
import com.sporthub.security.CustomUserDetails;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Registered transport boundary, deliberately NO database writer, receipt or success path.
 * V10/V11 deployment, audit/retry protocol and full lifecycle admission remain unapproved.
 */
@RestController @RequestMapping("/api/tournaments/{tournamentId}/registrations")
public class TournamentRegistrationController {
    @PostMapping({"", "/"})
    public void submit(Authentication auth, @PathVariable long tournamentId, @RequestBody Submit request) {
        actor(auth); scope(tournamentId); throw unavailable();
    }
    @PostMapping({"/{entryId}/approve", "/{entryId}/approve/"})
    public void approve(Authentication auth, @PathVariable long tournamentId, @PathVariable long entryId,
            @RequestBody Approve request) {
        actor(auth); scope(tournamentId); scope(entryId); throw unavailable();
    }
    private static void actor(Authentication auth) {
        if (auth == null || !auth.isAuthenticated() || !(auth.getPrincipal() instanceof CustomUserDetails user)
                || !user.isEnabled() || user.getId() == null || user.getId() <= 0)
            throw new BadCredentialsException("TOURNAMENT_AUTHENTICATION_REQUIRED");
    }
    private static void scope(long id) { if (id <= 0) throw new IllegalArgumentException("INVALID_TOURNAMENT_SCOPE"); }
    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "TOURNAMENT_REGISTRATION_RUNTIME_NOT_READY");
    }
}
