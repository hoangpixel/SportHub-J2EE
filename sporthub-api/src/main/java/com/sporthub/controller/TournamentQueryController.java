package com.sporthub.controller;

import com.sporthub.service.TournamentQueryService;
import com.sporthub.service.TournamentStandingsService;
import com.sporthub.service.TournamentQueryService.RoundView;
import com.sporthub.service.TournamentQueryService.TournamentView;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/tournaments")
@RequiredArgsConstructor
public class TournamentQueryController {
    private final TournamentQueryService tournaments;
    private final TournamentStandingsService standings;

    @GetMapping
    public List<TournamentView> list() {
        return tournaments.list();
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> get(@PathVariable long id) {
        return tournaments.find(id)
            .<ResponseEntity<?>>map(ResponseEntity::ok)
            .orElseGet(() -> ResponseEntity.status(404)
                .body(Map.of("message", "Không tìm thấy giải đấu.")));
    }

    @GetMapping("/{id}/bracket")
    public List<RoundView> bracket(@PathVariable long id) {
        return tournaments.bracket(id);
    }

    @GetMapping("/{id}/standings")
    public ResponseEntity<List<TournamentStandingsService.Standing>> standings(@PathVariable long id) {
        try {
            return ResponseEntity.ok(standings.standings(id));
        } catch (com.sporthub.exception.ResourceNotFoundException exception) {
            return ResponseEntity.notFound().build();
        }
    }
}
