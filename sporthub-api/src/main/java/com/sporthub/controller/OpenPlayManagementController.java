package com.sporthub.controller;

import com.sporthub.service.OpenPlayManagementService;
import com.sporthub.service.OpenPlayService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/operations/open-play")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('ADMIN','OWNER','STAFF') and hasAuthority('VIEW_VENUES')")
public class OpenPlayManagementController {
    private final OpenPlayManagementService service;

    @GetMapping
    public Page<ManagedSession> list(
            Authentication auth,
            @RequestParam(required = false) Long courtId,
            @RequestParam(required = false) Long sportId,
            @RequestParam(required = false) LocalDate day,
            @RequestParam(defaultValue = "") String status,
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.list(auth, courtId, sportId, day, status, keyword, page, size)
                .map(ManagedSession::new);
    }

    @GetMapping("/courts")
    public List<OpenPlayManagementService.CourtOption> courts(Authentication auth) {
        return service.courts(auth);
    }

    @GetMapping("/{id}")
    public ManagedDetail detail(@PathVariable long id, Authentication auth) {
        return new ManagedDetail(service.detail(id, auth));
    }

    @GetMapping("/{id}/participants")
    public List<OpenPlayManagementService.Participant> participants(
            @PathVariable long id, Authentication auth) {
        return service.participants(id, auth);
    }

    @GetMapping("/{id}/guests")
    public List<OpenPlayManagementService.DirectGuest> guests(
            @PathVariable long id, Authentication auth) {
        return service.guests(id, auth);
    }

    @PostMapping("/{id}/guests")
    public OpenPlayManagementService.DirectGuest addGuest(
            @PathVariable long id, @Valid @RequestBody Guest request, Authentication auth) {
        return service.addGuest(
                id,
                new OpenPlayManagementService.GuestInput(
                        request.commandId(), request.name(), request.phone(), request.notes()),
                auth);
    }

    @PostMapping("/{id}/guests/{guestId}/remove")
    public OpenPlayManagementService.DirectGuest removeGuest(
            @PathVariable long id,
            @PathVariable long guestId,
            @Valid @RequestBody Close request,
            Authentication auth) {
        return service.removeGuest(id, guestId, request.reason(), auth);
    }

    @PostMapping("/{id}/close")
    @PreAuthorize("hasAnyRole('ADMIN','OWNER') and hasAuthority('VIEW_VENUES')")
    public ManagedDetail close(
            @PathVariable long id, @Valid @RequestBody Close request, Authentication auth) {
        return new ManagedDetail(service.close(id, request.reason(), auth));
    }

    public record ManagedSession(
            @com.fasterxml.jackson.annotation.JsonUnwrapped OpenPlayService.Session session,
            long bookingId,
            String bookingCode,
            String bookingStatus,
            long courtId,
            long hostId) {
        ManagedSession(OpenPlayService.Session s) {
            this(s, s.bookingId(), s.bookingCode(), s.bookingStatus(), s.courtId(), s.hostId());
        }
    }

    public record ManagedDetail(ManagedSession session, boolean canClose, boolean canManageGuests) {
        ManagedDetail(OpenPlayManagementService.Detail d) {
            this(new ManagedSession(d.session()), d.canClose(), d.canManageGuests());
        }
    }

    public record Guest(
            @NotBlank String commandId,
            @NotBlank @Size(max = 100) String name,
            @NotBlank @Size(max = 30) String phone,
            @Size(max = 500) String notes) {}

    public record Close(@NotBlank @Size(max = 500) String reason) {}
}
