package com.sporthub.controller;

import com.sporthub.service.RankSeasonLifecycleService;
import com.sporthub.service.RankSeasonLifecycleService.Season;
import com.sporthub.service.SeasonRankingReader;
import com.sporthub.service.SeasonRankingReader.Leaderboard;
import com.sporthub.service.SeasonRankingReader.Page;
import com.sporthub.service.SeasonRankingReader.PublicSeason;
import com.sporthub.service.SeasonRankingReader.OwnRank;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class RankSeasonController {
    private final RankSeasonLifecycleService seasons;
    private final SeasonRankingReader rankings;

    @GetMapping("/season-rankings/sports/{sportId}/seasons")
    public Page<PublicSeason> list(@PathVariable long sportId, @RequestParam(defaultValue = "1") int page,
                                   @RequestParam(defaultValue = "20") int size,
                                   @RequestParam(required = false) String search) {
        return rankings.list(sportId, page, size, search);
    }

    @GetMapping("/season-rankings/sports/{sportId}/current")
    public Leaderboard current(@PathVariable long sportId, @RequestParam(defaultValue = "1") int page,
                               @RequestParam(defaultValue = "20") int size) {
        return rankings.current(sportId, page, size);
    }

    @GetMapping("/season-rankings/seasons/{id}/leaderboard")
    public Leaderboard leaderboard(@PathVariable long id, @RequestParam(defaultValue = "1") int page,
                                   @RequestParam(defaultValue = "20") int size) {
        return rankings.leaderboard(id, page, size);
    }

    @GetMapping("/season-rankings/me")
    public Page<OwnRank> mine(Authentication actor, @RequestParam(required = false) Long sportId,
                              @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return rankings.mine(actor.getName(), sportId, page, size);
    }

    @GetMapping("/rank-seasons/{id}")
    @PreAuthorize("hasAuthority('MANAGE_RANK_SEASONS')")
    public Season get(@PathVariable long id) {
        return seasons.get(id);
    }

    @PostMapping("/rank-seasons")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('MANAGE_RANK_SEASONS')")
    public Season create(@Valid @RequestBody Create request) {
        return seasons.create(request.sportId(), request.seasonNumber(), request.name(), request.startAt(), request.endAt());
    }

    @PostMapping("/rank-seasons/{id}/activate")
    @PreAuthorize("hasAuthority('MANAGE_RANK_SEASONS')")
    public Season activate(@PathVariable long id, @RequestBody(required = false) Activate request) {
        return seasons.activate(id, request != null && request.adoptLegacyRank());
    }

    @PostMapping("/rank-seasons/{id}/close")
    @PreAuthorize("hasAuthority('MANAGE_RANK_SEASONS')")
    public Season close(@PathVariable long id) {
        return seasons.close(id);
    }

    @PostMapping("/rank-seasons/{id}/finalize")
    @PreAuthorize("hasAuthority('MANAGE_RANK_SEASONS')")
    public Season finalizeSeason(@PathVariable long id) {
        return seasons.finalizeSeason(id);
    }

    @GetMapping("/rank-seasons/{id}/readiness")
    @PreAuthorize("hasAuthority('MANAGE_RANK_SEASONS')")
    public RankSeasonLifecycleService.Readiness readiness(@PathVariable long id) {
        return seasons.readiness(id);
    }

    @PostMapping("/rank-seasons/{id}/void")
    @PreAuthorize("hasAuthority('MANAGE_RANK_SEASONS')")
    public RankSeasonLifecycleService.VoidResult voidSeason(@PathVariable long id, @Valid @RequestBody VoidSeason request,
                                                            Authentication actor) {
        return seasons.voidSeason(id, actor.getName(), request.reason());
    }

    public record Create(@Positive long sportId, @Positive int seasonNumber, @NotBlank @Size(max = 150) String name,
                         @NotNull Instant startAt, @NotNull Instant endAt) {}
    public record Activate(boolean adoptLegacyRank) {}
    public record VoidSeason(@NotBlank @Size(max = 500) String reason) {}
}
