package com.sporthub.controller;

import com.sporthub.service.*;
import com.sporthub.security.CustomUserDetails;
import java.time.Instant;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@RestController
@RequestMapping("/api/admin/tournaments/{tournament}/matches/{match}")
public class TournamentMatchLifecycleV2Controller {
    private final ObjectProvider<JpaTournamentMatchLifecycle> writers;
    public TournamentMatchLifecycleV2Controller(ObjectProvider<JpaTournamentMatchLifecycle> writers){this.writers=writers;}
    public record Schedule(String commandId,long expectedVersion,long courtId,Instant start,Instant end){}
    public record Start(String commandId,long expectedVersion){}
    @PostMapping("/schedule-v2") public Object schedule(Authentication auth,@PathVariable long tournament,@PathVariable long match,@RequestBody Schedule c){return writer().execute(actor(auth),tournament,match,new JpaTournamentMatchLifecycle.Command(c.commandId(),c.expectedVersion(),c.courtId(),c.start(),c.end()));}
    @PostMapping("/start-v2") public Object start(Authentication auth,@PathVariable long tournament,@PathVariable long match,@RequestBody Start c){return writer().execute(actor(auth),tournament,match,JpaTournamentMatchLifecycle.Command.start(c.commandId(),c.expectedVersion()));}
    private JpaTournamentMatchLifecycle writer(){var w=writers.getIfAvailable();if(w==null)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"MATCH_LIFECYCLE_NOT_READY");return w;}
    private long actor(Authentication a){if(a==null||!a.isAuthenticated()||!(a.getPrincipal() instanceof CustomUserDetails u)||!u.isEnabled())throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);return ((CustomUserDetails)a.getPrincipal()).getId();}
}
