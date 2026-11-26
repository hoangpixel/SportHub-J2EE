package com.sporthub.controller;

import com.sporthub.service.TournamentRegistrationService;
import com.sporthub.service.TournamentRegistrationService.EligibleTeam;
import com.sporthub.service.TournamentRegistrationService.Registration;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/tournaments/{id}")
@RequiredArgsConstructor
public class TournamentRegistrationController {
    private final TournamentRegistrationService registrations;

    @PostMapping("/registrations")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('REGISTER_TOURNAMENT')")
    Registration register(@PathVariable long id, @Valid @RequestBody Entry request, Authentication actor) {
        return registrations.register(id, request.teamId(), request.userIds(), actor.getName(), manager(actor));
    }

    @PutMapping("/registrations/{entryId}/roster")
    @PreAuthorize("hasAuthority('REGISTER_TOURNAMENT')")
    Registration amend(@PathVariable long id, @PathVariable long entryId, @Valid @RequestBody Roster request,
                       Authentication actor) {
        return registrations.amend(id, entryId, request.userIds(), actor.getName(), manager(actor));
    }

    @PostMapping("/registrations/{entryId}/review")
    @PreAuthorize("hasAuthority('MANAGE_TOURNAMENTS')")
    Registration review(@PathVariable long id, @PathVariable long entryId, @Valid @RequestBody Review request,
                        Authentication actor) {
        return registrations.review(id, entryId, request.approve(), actor.getName());
    }

    @GetMapping("/registrations/{entryId}")
    @PreAuthorize("hasAnyAuthority('REGISTER_TOURNAMENT', 'MANAGE_TOURNAMENTS')")
    Registration detail(@PathVariable long id, @PathVariable long entryId, Authentication actor) {
        return registrations.detail(id, entryId, actor.getName(), manager(actor));
    }

    @GetMapping("/registrations")
    @PreAuthorize("hasAuthority('MANAGE_TOURNAMENTS')")
    List<Registration> all(@PathVariable long id, Authentication actor) {
        return registrations.list(id, actor.getName(), false);
    }

    @GetMapping("/registrations/my")
    @PreAuthorize("hasAuthority('REGISTER_TOURNAMENT')")
    List<Registration> mine(@PathVariable long id, Authentication actor) {
        return registrations.list(id, actor.getName(), true);
    }

    @GetMapping("/eligible-teams")
    @PreAuthorize("hasAuthority('REGISTER_TOURNAMENT')")
    List<EligibleTeam> eligible(@PathVariable long id, Authentication actor) {
        return registrations.eligible(id, actor.getName());
    }

    private boolean manager(Authentication actor) {
        return actor.getAuthorities().stream().anyMatch(a -> "MANAGE_TOURNAMENTS".equals(a.getAuthority()));
    }

    public record Entry(@NotNull @Positive Long teamId, @NotEmpty @Size(max = 100) List<@NotNull @Positive Long> userIds) {}
    public record Roster(@NotEmpty @Size(max = 100) List<@NotNull @Positive Long> userIds) {}
    public record Review(@NotNull Boolean approve) {}
}
