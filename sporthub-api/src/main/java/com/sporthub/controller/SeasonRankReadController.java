package com.sporthub.controller;

import com.sporthub.service.SeasonRankReadService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.http.*;
import jakarta.persistence.PersistenceException;

@RestController
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
@RequestMapping("/api/ranks/sports/{sportId}/seasons")
public class SeasonRankReadController {
    private final SeasonRankReadService reads;

    @GetMapping
    public Object list(
            Authentication auth,
            @PathVariable long sportId,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return reads.seasons(auth.getName(), sportId, search, page, size);
    }

    @GetMapping("/current")
    public Object current(Authentication auth, @PathVariable long sportId) {
        return reads.current(auth.getName(), sportId);
    }

    @GetMapping("/{seasonId}/leaderboard")
    public Object board(
            Authentication auth,
            @PathVariable long sportId,
            @PathVariable long seasonId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return reads.leaderboard(auth.getName(), sportId, seasonId, page, size);
    }

    @GetMapping("/{seasonId}/me")
    public Object mine(
            Authentication auth, @PathVariable long sportId, @PathVariable long seasonId) {
        return reads.own(auth.getName(), sportId, seasonId);
    }

    @ExceptionHandler({
        PersistenceException.class,
        org.springframework.dao.DataAccessException.class,
        IllegalStateException.class,
        IllegalArgumentException.class
    })
    ResponseEntity<?> unavailable() {
        return ResponseEntity.status(503).body(java.util.Map.of("code", "SEASON_READ_NOT_READY"));
    }
}
