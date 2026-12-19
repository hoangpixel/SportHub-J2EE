package com.sporthub.controller;

import com.sporthub.service.TournamentQueryService;
import com.sporthub.service.TournamentStandingsService;
import com.sporthub.service.TournamentQueryService.RoundView;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/tournaments")
@RequiredArgsConstructor
public class TournamentQueryController {
    private final TournamentQueryService tournaments;
    private final TournamentStandingsService standings;

    @GetMapping("/{id}/bracket")
    public List<RoundView> bracket(@PathVariable long id) {
        return tournaments.bracket(id);
    }

    @GetMapping("/{id}/standings")
    public ResponseEntity<List<TournamentStandingsService.Standing>> standings(
            @PathVariable long id) {
        try {
            return ResponseEntity.ok(standings.standings(id));
        } catch (com.sporthub.exception.ResourceNotFoundException exception) {
            return ResponseEntity.notFound().build();
        }
    }
}
