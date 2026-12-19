package com.sporthub.controller;

import com.sporthub.service.VenueBookingManagementService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.data.domain.Page;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/operations/venues")
@PreAuthorize("hasAnyAuthority('VIEW_OWNER_BOOKINGS','MANAGE_BOOKINGS')")
public class VenueBookingManagementController {
    private final VenueBookingManagementService service;

    @GetMapping("/bookings")
    public Page<VenueBookingManagementService.Row> listAll(
            Authentication actor,
            @RequestParam(required = false) Long bookingId,
            @RequestParam(required = false) LocalDate day,
            @RequestParam(defaultValue = "") String status,
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "12") int size) {
        return service.listAll(actor, bookingId, day, status, keyword, page, size);
    }

    @GetMapping("/{id}/bookings")
    public Page<VenueBookingManagementService.Row> list(
            @PathVariable long id,
            Authentication actor,
            @RequestParam(required = false) Long bookingId,
            @RequestParam(required = false) Long courtId,
            @RequestParam(required = false) LocalDate day,
            @RequestParam(defaultValue = "") String status,
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "12") int size) {
        return service.list(id, actor, bookingId, courtId, day, status, keyword, page, size);
    }

    @GetMapping("/{id}/booking-courts")
    public List<VenueBookingManagementService.CourtOption> courts(
            @PathVariable long id, Authentication actor) {
        return service.courts(id, actor);
    }
}
