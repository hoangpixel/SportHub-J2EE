package com.sporthub.controller;

import com.sporthub.dto.request.TournamentWriteRequest;
import com.sporthub.service.TournamentBracketGenerationService;
import com.sporthub.service.TournamentManagementService;
import com.sporthub.service.TournamentQueryService;
import com.sporthub.service.TournamentManagementService.Definition;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/tournaments")
@RequiredArgsConstructor
public class TournamentManagementController {
    private final TournamentManagementService tournaments;
    private final TournamentBracketGenerationService brackets;
    private final TournamentQueryService queries;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('MANAGE_TOURNAMENTS')")
    public Map<String, Long> create(@Valid @RequestBody TournamentWriteRequest request, Authentication actor) {
        return Map.of("id", tournaments.create(request, actor.getName()));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('MANAGE_TOURNAMENTS')")
    public Definition update(@PathVariable long id, @Valid @RequestBody TournamentWriteRequest request) {
        return tournaments.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('DELETE_TOURNAMENTS')")
    public void delete(@PathVariable long id) {
        tournaments.delete(id);
    }

    @PostMapping("/{id}/status")
    @PreAuthorize("hasAuthority('MANAGE_TOURNAMENTS')")
    public Definition changeStatus(@PathVariable long id, @Valid @RequestBody StatusRequest request) {
        return tournaments.changeStatus(id, request.status(), request.reason());
    }

    @PostMapping("/{id}/bracket/generate")
    @PreAuthorize("hasAuthority('MANAGE_TOURNAMENTS')")
    public ResponseEntity<Map<String, Object>> generate(@PathVariable long id) {
        if (!brackets.generate(id)) {
            return ResponseEntity.badRequest().body(Map.of("message", "Không thể sinh nhánh đấu cho giải đấu này."));
        }
        return ResponseEntity.ok(Map.of("message", "Đã sinh lịch thi đấu.", "bracket", queries.bracket(id)));
    }

    public record StatusRequest(@NotBlank String status, @Size(max = 500) String reason) {}
}
