package com.sporthub.controller;

import com.sporthub.security.CustomUserDetails;
import com.sporthub.service.TeamService;
import com.sporthub.service.TeamService.AdminView;
import org.springframework.data.domain.Page;
import org.springframework.http.*;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/teams")
public class AdminTeamController {
    public record CreateRequest(
            long ownerUserId, Long sportId, String name, String description, String logoUrl) {
        public CreateRequest {
            if (ownerUserId <= 0) throw new IllegalArgumentException("OWNER_REQUIRED");
            new com.sporthub.dto.request.TeamRequests.Create(sportId, name, description, logoUrl);
        }

        @com.fasterxml.jackson.annotation.JsonAnySetter
        public void unknown(String name, Object value) {
            throw new IllegalArgumentException("UNKNOWN_ADMIN_TEAM_FIELD");
        }
    }

    private final TeamService teams;

    public AdminTeamController(TeamService teams) {
        this.teams = teams;
    }

    @GetMapping("/owner-options")
    public Object owners(Authentication auth, @RequestParam String keyword) {
        return response(teams.ownerOptions(actor(auth), keyword));
    }

    @PostMapping
    public Object create(Authentication auth, @RequestBody CreateRequest request) {
        return response(
                teams.createForOwner(
                        actor(auth),
                        request.ownerUserId(),
                        new com.sporthub.dto.request.TeamRequests.Create(
                                request.sportId(),
                                request.name(),
                                request.description(),
                                request.logoUrl())));
    }

    @GetMapping
    public ResponseEntity<Page<AdminView>> list(
            Authentication auth,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long sportId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return response(teams.inventory(actor(auth), keyword, sportId, status, page, size));
    }

    @GetMapping("/{id}")
    public ResponseEntity<AdminView> detail(Authentication auth, @PathVariable long id) {
        return response(teams.adminDetail(actor(auth), id));
    }

    private static long actor(Authentication auth) {
        if (auth == null
                || !auth.isAuthenticated()
                || !(auth.getPrincipal() instanceof CustomUserDetails user)
                || !user.isEnabled()
                || user.getId() == null
                || user.getId() <= 0)
            throw new BadCredentialsException("TEAM_AUTHENTICATION_REQUIRED");
        return user.getId();
    }

    private static <T> ResponseEntity<T> response(T value) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);
    }
}
