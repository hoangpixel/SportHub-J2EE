package com.sporthub.controller;

import com.sporthub.service.OperationsDashboardService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.prepost.PreAuthorize;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/operations/dashboard")
@PreAuthorize("hasAnyRole('ADMIN','OWNER','STAFF')")
public class OperationsDashboardController {
    private final OperationsDashboardService service;

    @GetMapping
    public OperationsDashboardService.Snapshot get(
            Authentication actor, @RequestParam(defaultValue = "7d") String range) {
        return service.get(actor, range);
    }
}
