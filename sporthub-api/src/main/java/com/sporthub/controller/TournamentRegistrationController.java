package com.sporthub.controller;

import com.sporthub.dto.request.RegisterTournamentRequest;
import com.sporthub.dto.request.ReviewRegistrationRequest;
import com.sporthub.registration.RegistrationResponse;
import com.sporthub.service.TournamentRegistrationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/tournament-registrations")
@RequiredArgsConstructor
@Validated
public class TournamentRegistrationController {
    private final TournamentRegistrationService service;

    @GetMapping("/my")
    public List<RegistrationResponse> mine() {
        return service.mine();
    }

    @GetMapping("/tournaments/{tournamentId}/options")
    @PreAuthorize("hasAuthority('REGISTER_TOURNAMENT')")
    public TournamentRegistrationService.Options options(@PathVariable @Positive Long tournamentId) {
        return service.options(tournamentId);
    }

    @PostMapping("/tournaments/{tournamentId}")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('REGISTER_TOURNAMENT')")
    public RegistrationResponse register(@PathVariable @Positive Long tournamentId,
                                         @Valid @RequestBody RegisterTournamentRequest request) {
        return service.register(tournamentId, request);
    }

    @GetMapping("/tournaments/{tournamentId}")
    @PreAuthorize("hasAuthority('MANAGE_TOURNAMENTS')")
    public List<RegistrationResponse> reviewQueue(@PathVariable @Positive Long tournamentId) {
        return service.reviewQueue(tournamentId);
    }

    @GetMapping("/tournaments/{tournamentId}/approved")
    @PreAuthorize("hasAuthority('MANAGE_TOURNAMENTS')")
    public List<RegistrationResponse> approved(@PathVariable @Positive Long tournamentId) {
        return service.approvedForTournament(tournamentId);
    }

    @PutMapping("/tournaments/{tournamentId}/{registrationId}/decision")
    @PreAuthorize("hasAuthority('MANAGE_TOURNAMENTS')")
    public RegistrationResponse decide(@PathVariable @Positive Long tournamentId,
                                       @PathVariable @Positive Long registrationId,
                                       @Valid @RequestBody ReviewRegistrationRequest request) {
        return service.decide(tournamentId, registrationId, request);
    }
}
