package com.sporthub.controller;

import com.sporthub.service.SeasonRankReadService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;

@RestController
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
@RequestMapping("/api/ranks/seasons/me")
public class PersonalSeasonHistoryController {
    private final SeasonRankReadService reads;

    @GetMapping
    public Object history(
            Authentication auth,
            @RequestParam(required = false) Long sportId,
            @RequestParam(required = false) Long seasonId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return reads.history(auth.getName(), sportId, seasonId, page, size);
    }
}
