package com.sporthub.controller;

import com.sporthub.dto.request.MatchResultRequest;
import com.sporthub.dto.response.MatchDto;
import com.sporthub.service.MatchLifecycleService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/staff/matches")
@RequiredArgsConstructor
public class StaffMatchController {
    private final MatchLifecycleService matches;

    @org.springframework.beans.factory.annotation.Autowired
    private com.sporthub.service.MatchManagementReadService reads;

    @GetMapping
    @PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAnyAuthority('VIEW_MATCHES','MANAGE_MATCHES')")
    public Page<MatchDto> list(
            @RequestParam(required = false) Long tournamentId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) java.time.LocalDate day,
            @RequestParam(defaultValue = "") String keyword,
            Authentication auth) {
        return reads.list(auth, tournamentId, status, day, keyword, page, size);
    }

    @GetMapping("/tournaments")
    @PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAnyAuthority('VIEW_MATCHES','MANAGE_MATCHES')")
    public List<MatchLifecycleService.MatchTournamentOption> tournamentOptions(
            Authentication auth) {
        return reads.tournaments(auth);
    }

    @GetMapping("/roster/{tournamentTeamId}")
    @PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAuthority('MANAGE_MATCHES') and @contractScope.matchRosterAllowed(authentication, #tournamentTeamId)")
    public List<Long> roster(@PathVariable Long tournamentTeamId) {
        return matches.roster(tournamentTeamId);
    }

    @GetMapping("/roster/{tournamentTeamId}/players")
    @PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAuthority('MANAGE_MATCHES') and @contractScope.matchRosterAllowed(authentication, #tournamentTeamId)")
    public List<MatchLifecycleService.RosterPlayer> rosterPlayers(
            @PathVariable Long tournamentTeamId) {
        return matches.rosterPlayers(tournamentTeamId);
    }

    @PutMapping("/{id}/start")
    @PreAuthorize(
            "hasAuthority('MANAGE_MATCHES') and @contractScope.matchAllowed(authentication, #id)")
    public MatchDto start(@PathVariable Long id) {
        return matches.start(id);
    }

    @PutMapping("/{id}/result")
    @PreAuthorize(
            "hasAuthority('MANAGE_MATCHES') and @contractScope.matchAllowed(authentication, #id)")
    public MatchDto result(
            @PathVariable Long id,
            @Valid @RequestBody MatchResultRequest request,
            Authentication auth) {
        return matches.complete(id, request, auth.getName());
    }
}
