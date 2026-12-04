package com.sporthub.controller;

import com.sporthub.dto.response.DashboardResponse;
import com.sporthub.dto.response.TopCourtResponse;
import com.sporthub.service.DashboardService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;
import java.util.List;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class DashboardController {
    private final DashboardService dashboardService;

    @GetMapping("/owner/dashboard")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).VIEW_OWNER_DASHBOARD)")
    public DashboardResponse owner() {
        return dashboardService.ownerDashboard();
    }

    @GetMapping("/admin/dashboard")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).VIEW_ADMIN_DASHBOARD)")
    public DashboardResponse admin() {
        return dashboardService.adminDashboard();
    }

    @GetMapping("/owner/dashboard/top-courts")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).VIEW_OWNER_DASHBOARD)")
    public List<TopCourtResponse> ownerTopCourts(@RequestParam(defaultValue = "5") int limit) {
        return dashboardService.ownerTopCourts(limit);
    }

    @GetMapping("/admin/dashboard/top-courts")
    @PreAuthorize(
            "hasRole('ADMIN') and hasAuthority(T(com.sporthub.constant.Permissions).VIEW_ADMIN_DASHBOARD)")
    public List<TopCourtResponse> adminTopCourts(@RequestParam(defaultValue = "5") int limit) {
        return dashboardService.adminTopCourts(limit);
    }
}
