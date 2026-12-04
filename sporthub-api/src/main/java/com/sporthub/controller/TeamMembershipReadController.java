package com.sporthub.controller;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.sporthub.security.CustomUserDetails;
import com.sporthub.service.TeamMembershipReadService;
import com.sporthub.service.TeamMembershipReadService.*;
import org.springframework.data.domain.Page;
import org.springframework.http.*;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class TeamMembershipReadController {
    private final TeamMembershipReadService reads;

    public TeamMembershipReadController(TeamMembershipReadService reads) {
        this.reads = reads;
    }

    public record Lookup(String email) {
        @JsonAnySetter
        public void reject(String name, Object value) {
            throw new IllegalArgumentException("Unexpected field");
        }
    }

    @GetMapping("/teams/{teamId}/members")
    public ResponseEntity<Directory> members(
            Authentication auth,
            @PathVariable long teamId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return response(reads.members(actor(auth), teamId, page, size));
    }

    @GetMapping("/team-memberships/invitations/me")
    public ResponseEntity<Page<Member>> invitations(
            Authentication auth,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return response(reads.invitations(actor(auth), page, size));
    }

    @GetMapping("/team-memberships/teams/me")
    public ResponseEntity<Page<JoinedTeam>> joined(
            Authentication auth,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return response(reads.joinedTeams(actor(auth), page, size));
    }

    @PostMapping("/teams/{teamId}/membership-invitee")
    public ResponseEntity<Invitee> lookup(
            Authentication auth, @PathVariable long teamId, @RequestBody Lookup request) {
        return response(reads.lookup(actor(auth), teamId, request.email()));
    }

    private static long actor(Authentication auth) {
        if (auth == null
                || !auth.isAuthenticated()
                || !(auth.getPrincipal() instanceof CustomUserDetails u)
                || !u.isEnabled()
                || u.getId() == null
                || u.getId() <= 0)
            throw new BadCredentialsException("MEMBERSHIP_AUTHENTICATION_REQUIRED");
        return u.getId();
    }

    private static <T> ResponseEntity<T> response(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
