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

@RestController @RequestMapping("/api/staff/matches") @RequiredArgsConstructor
public class StaffMatchController {
    private final MatchLifecycleService matches;
    @GetMapping
    @PreAuthorize("hasRole('ADMIN') and (hasAuthority('VIEW_MATCHES') or hasAuthority('MANAGE_MATCHES'))")
    public Page<MatchDto> list(@RequestParam(required = false) Long tournamentId,
        @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
        @RequestParam(required=false) String status,@RequestParam(required=false) java.time.LocalDate day,
        @RequestParam(defaultValue="") String keyword) {
        return matches.filteredList(tournamentId,status,day,keyword,page,size);
    }
    @GetMapping("/tournaments")
    @PreAuthorize("hasRole('ADMIN') and (hasAuthority('VIEW_MATCHES') or hasAuthority('MANAGE_MATCHES'))")
    public List<MatchLifecycleService.MatchTournamentOption> tournamentOptions(){return matches.tournamentOptions();}
    @GetMapping("/roster/{tournamentTeamId}")
    @PreAuthorize("hasRole('ADMIN') and hasAuthority('MANAGE_MATCHES')")
    public List<Long> roster(@PathVariable Long tournamentTeamId) { return matches.roster(tournamentTeamId); }
    @GetMapping("/roster/{tournamentTeamId}/players")
    @PreAuthorize("hasRole('ADMIN') and hasAuthority('MANAGE_MATCHES')")
    public List<MatchLifecycleService.RosterPlayer> rosterPlayers(@PathVariable Long tournamentTeamId){return matches.rosterPlayers(tournamentTeamId);}
    @PutMapping("/{id}/start")
    @PreAuthorize("hasAuthority('MANAGE_MATCHES') and @contractScope.matchAllowed(authentication, #id)")
    public MatchDto start(@PathVariable Long id) { return matches.start(id); }
    @PutMapping("/{id}/result")
    @PreAuthorize("hasAuthority('MANAGE_MATCHES') and @contractScope.matchAllowed(authentication, #id)")
    public MatchDto result(@PathVariable Long id, @Valid @RequestBody MatchResultRequest request, Authentication auth) {
        return matches.complete(id, request, auth.getName());
    }
}
