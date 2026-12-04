package com.sporthub.controller;

import com.sporthub.config.TeamMembershipHttpRuntime;
import com.sporthub.domain.team.TeamMembershipPolicy.Operation;
import com.sporthub.dto.request.TeamMembershipCommandRequest;
import com.sporthub.security.CustomUserDetails;
import com.sporthubrank.persistence.JpaTeamMembershipWriter.Receipt;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/teams/{teamId}/memberships/{userId}")
public class TeamMembershipController {
    private final TeamMembershipHttpRuntime runtime;

    public TeamMembershipController(TeamMembershipHttpRuntime runtime) {
        this.runtime = runtime;
    }

    @PostMapping({"/invite", "/invite/"})
    public Receipt invite(
            Authentication auth,
            @PathVariable long teamId,
            @PathVariable long userId,
            @RequestBody TeamMembershipCommandRequest request) {
        return execute(auth, teamId, userId, request, Operation.INVITE);
    }

    @PostMapping({"/accept", "/accept/"})
    public Receipt accept(
            Authentication auth,
            @PathVariable long teamId,
            @PathVariable long userId,
            @RequestBody TeamMembershipCommandRequest request) {
        return execute(auth, teamId, userId, request, Operation.ACCEPT);
    }

    @PostMapping({"/decline", "/decline/"})
    public Receipt decline(
            Authentication auth,
            @PathVariable long teamId,
            @PathVariable long userId,
            @RequestBody TeamMembershipCommandRequest request) {
        return execute(auth, teamId, userId, request, Operation.DECLINE);
    }

    @PostMapping({"/cancel", "/cancel/"})
    public Receipt cancel(
            Authentication auth,
            @PathVariable long teamId,
            @PathVariable long userId,
            @RequestBody TeamMembershipCommandRequest request) {
        return execute(auth, teamId, userId, request, Operation.CANCEL);
    }

    @PostMapping({"/leave", "/leave/"})
    public Receipt leave(
            Authentication auth,
            @PathVariable long teamId,
            @PathVariable long userId,
            @RequestBody TeamMembershipCommandRequest request) {
        return execute(auth, teamId, userId, request, Operation.LEAVE);
    }

    @PostMapping({"/remove", "/remove/"})
    public Receipt remove(
            Authentication auth,
            @PathVariable long teamId,
            @PathVariable long userId,
            @RequestBody TeamMembershipCommandRequest request) {
        return execute(auth, teamId, userId, request, Operation.REMOVE);
    }

    private Receipt execute(
            Authentication auth,
            long teamId,
            long userId,
            TeamMembershipCommandRequest request,
            Operation operation) {
        if (auth == null
                || !auth.isAuthenticated()
                || !(auth.getPrincipal() instanceof CustomUserDetails user)
                || !user.isEnabled()
                || user.getId() == null
                || user.getId() <= 0)
            throw new BadCredentialsException("MEMBERSHIP_AUTHENTICATION_REQUIRED");

        var receipt = runtime.execute(request.toCommand(operation, teamId, userId));
        if (receipt == null) throw new IllegalStateException("Missing membership receipt");
        return receipt;
    }
}
