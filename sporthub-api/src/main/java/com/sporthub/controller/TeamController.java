package com.sporthub.controller;

import com.sporthub.dto.request.TeamRequests.*;
import com.sporthub.dto.response.TeamResponse;
import com.sporthub.security.CustomUserDetails;
import com.sporthub.service.TeamService;
import java.net.URI;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/teams")
public class TeamController {
    private final TeamService teams;

    public TeamController(TeamService teams) {
        this.teams = teams;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.sporthub.service.AzureBlobStorageService storage;

    public record Logo(String url) {}

    @PostMapping(value = "/logo", consumes = "multipart/form-data")
    public Logo logo(
            Authentication auth,
            @RequestParam(required = false) Long teamId,
            @RequestPart("file") org.springframework.web.multipart.MultipartFile file) {
        return new Logo(teams.uploadLogo(actor(auth), teamId, file, storage));
    }

    @GetMapping("/me")
    public Page<TeamResponse> mine(
            Authentication auth,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return teams.mine(actor(auth), page, size);
    }

    @GetMapping("/{id}")
    public TeamResponse detail(Authentication auth, @PathVariable long id) {
        return teams.detail(actor(auth), id);
    }

    @PostMapping
    public ResponseEntity<TeamResponse> create(Authentication auth, @RequestBody Create request) {
        var result = teams.create(actor(auth), request);
        return ResponseEntity.created(URI.create("/api/teams/" + result.id())).body(result);
    }

    @PutMapping("/{id}")
    public TeamResponse update(
            Authentication auth, @PathVariable long id, @RequestBody Update request) {
        return teams.update(actor(auth), id, request);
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
}
