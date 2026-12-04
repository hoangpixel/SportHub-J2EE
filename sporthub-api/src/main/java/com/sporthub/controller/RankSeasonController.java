package com.sporthub.controller;

import com.sporthub.service.RankSeasonLifecycleService;
import com.sporthub.service.RankSeasonLifecycleService.Season;
import com.sporthub.service.GuardedSeasonRankingReader;
import com.sporthub.service.SeasonRankingReader.Leaderboard;
import com.sporthub.service.SeasonRankingReader.Page;
import com.sporthub.service.SeasonRankingReader.PublicSeason;
import com.sporthub.service.SeasonRankingReader.OwnRank;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class RankSeasonController {
    private final RankSeasonLifecycleService seasons;
    private final GuardedSeasonRankingReader rankings;
    private final SeasonLifecycleController lifecycle;

    @GetMapping("/season-rankings/sports/{sportId}/seasons")
    public Page<PublicSeason> list(
            Authentication actor,
            @PathVariable long sportId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String search) {
        return rankings.list(actor.getName(), sportId, page, size, search);
    }

    @GetMapping("/season-rankings/sports/{sportId}/current")
    public Leaderboard current(
            Authentication actor,
            @PathVariable long sportId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return rankings.current(actor.getName(), sportId, page, size);
    }

    @GetMapping("/season-rankings/seasons/{id}/leaderboard")
    public Leaderboard leaderboard(
            Authentication actor,
            @PathVariable long id,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return rankings.leaderboard(actor.getName(), id, page, size);
    }

    @GetMapping("/season-rankings/me")
    public Page<OwnRank> mine(
            Authentication actor,
            @RequestParam(required = false) Long sportId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return rankings.mine(actor.getName(), sportId, page, size);
    }

    @GetMapping("/rank-seasons/{id}")
    @PreAuthorize("hasAuthority('MANAGE_RANK_SEASONS')")
    public Season get(Authentication actor, @PathVariable long id) {
        lifecycle.requireManager(actor);
        return seasons.get(id);
    }

    @GetMapping("/rank-seasons/{id}/readiness")
    @PreAuthorize("hasAuthority('MANAGE_RANK_SEASONS')")
    public RankSeasonLifecycleService.Readiness readiness(
            Authentication actor, @PathVariable long id, HttpServletResponse response) {
        var preview = lifecycle.finalizePreview(actor, id, response);
        var season = seasons.get(id);
        return new RankSeasonLifecycleService.Readiness(
                id,
                season.status(),
                true,
                preview.expectedVersion(),
                season.resultSequence(),
                List.of());
    }
}
