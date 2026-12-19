package com.sporthub.controller;

import com.sporthub.service.BookingRevenueService;
import com.sporthub.dto.response.DashboardResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import java.time.LocalDate;

@RestController
@RequiredArgsConstructor
public class BookingRevenueController {
    private final BookingRevenueService revenue;

    @GetMapping("/api/{scope:admin|owner|staff}/dashboard/live/courts")
    @PreAuthorize(
            "hasAnyAuthority(T(com.sporthub.constant.Permissions).VIEW_ADMIN_DASHBOARD,T(com.sporthub.constant.Permissions).VIEW_OWNER_DASHBOARD)")
    public java.util.List<com.sporthub.dto.response.CourtRevenueResponse> courts(
            @PathVariable String scope,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate to,
            @RequestParam(required = false) Long venueId,
            @RequestParam(defaultValue = "100") int limit) {
        return revenue.courts(scope, from, to, venueId, limit);
    }

    @GetMapping("/api/{scope:admin|owner|staff}/dashboard/live")
    @PreAuthorize(
            "hasAnyAuthority(T(com.sporthub.constant.Permissions).VIEW_ADMIN_DASHBOARD,T(com.sporthub.constant.Permissions).VIEW_OWNER_DASHBOARD)")
    public DashboardResponse summary(
            @PathVariable String scope,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate to,
            @RequestParam(required = false) Long venueId) {
        return revenue.summary(scope, from, to, venueId);
    }

    @GetMapping("/api/{scope:admin|owner|staff}/dashboard/live/top-courts")
    @PreAuthorize(
            "hasAnyAuthority(T(com.sporthub.constant.Permissions).VIEW_ADMIN_DASHBOARD,T(com.sporthub.constant.Permissions).VIEW_OWNER_DASHBOARD)")
    public java.util.List<com.sporthub.dto.response.TopCourtResponse> top(
            @PathVariable String scope,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate to,
            @RequestParam(required = false) Long venueId,
            @RequestParam(defaultValue = "5") int limit) {
        return revenue.top(scope, from, to, venueId, limit);
    }
}
