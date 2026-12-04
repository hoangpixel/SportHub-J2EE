package com.sporthub.controller;

import com.sporthub.security.CustomUserDetails;
import com.sporthub.service.TournamentDiscoveryService;
import org.springframework.http.*;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/tournaments")
public class TournamentDiscoveryController {
    private final TournamentDiscoveryService reads;

    public TournamentDiscoveryController(TournamentDiscoveryService reads) {
        this.reads = reads;
    }

    @GetMapping
    public ResponseEntity<TournamentDiscoveryService.Listing> list(
            Authentication auth,
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(required = false) Long sportId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return response(
                sportId == null && status == null
                        ? reads.list(actor(auth), keyword, page, size)
                        : reads.list(actor(auth), keyword, sportId, status, page, size));
    }

    @GetMapping("/{id}")
    public ResponseEntity<TournamentDiscoveryService.View> detail(
            Authentication auth, @PathVariable long id) {
        return response(reads.detail(actor(auth), id));
    }

    private static long actor(Authentication auth) {
        if (auth == null
                || !auth.isAuthenticated()
                || !(auth.getPrincipal() instanceof CustomUserDetails u)
                || !u.isEnabled()
                || u.getId() == null
                || u.getId() <= 0)
            throw new BadCredentialsException("TOURNAMENT_AUTHENTICATION_REQUIRED");
        return u.getId();
    }

    private static <T> ResponseEntity<T> response(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
