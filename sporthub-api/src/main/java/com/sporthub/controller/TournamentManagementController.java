package com.sporthub.controller;
import com.sporthub.service.TournamentManagementService;
import com.sporthub.service.TournamentManagementService.*;
import com.sporthub.security.CustomUserDetails;
import org.springframework.security.core.Authentication;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
@RestController @RequestMapping("/api/admin/tournaments")
public class TournamentManagementController {
    private final TournamentManagementService service;
    @org.springframework.beans.factory.annotation.Autowired private com.sporthub.service.TournamentOperationsService operations;
    public TournamentManagementController(TournamentManagementService service){this.service=service;}
    @GetMapping("/location-capabilities") public com.sporthub.service.TournamentLocationService.Capabilities locationCapabilities(Authentication auth){return service.locationCapabilities(actor(auth));}
    @GetMapping public Listing list(Authentication auth,@RequestParam(defaultValue="") String keyword,@RequestParam(required=false) Long sportId,@RequestParam(required=false) String status,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return service.list(actor(auth),keyword,sportId,status,page,size);}
    @GetMapping("/{id}") public View detail(Authentication auth,@PathVariable long id){return service.detail(actor(auth),id);}
    @PostMapping public ResponseEntity<View> create(Authentication auth,@RequestBody Write request){var row=service.create(actor(auth),request);return ResponseEntity.created(java.net.URI.create("/api/admin/tournaments/"+row.id())).body(row);}
    @PutMapping("/{id}") public View update(Authentication auth,@PathVariable long id,@RequestBody Write request){return service.update(actor(auth),id,request);}
    @PostMapping("/{id}/cancel") public View cancel(Authentication auth,@PathVariable long id,@RequestBody Cancel request){return service.cancel(actor(auth),id,request);}
    @PostMapping("/preview") public ResponseEntity<Preview> preview(Authentication auth,@RequestBody PreviewRequest request){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.preview(actor(auth),request));}
    @GetMapping("/{id}/operations") public com.sporthub.service.TournamentOperationsService.Overview operations(Authentication auth,@PathVariable long id){return operations.overview(actor(auth),id);}
    @PostMapping("/{id}/operations/{operation}") public com.sporthub.service.TournamentOperationsService.Overview operate(Authentication auth,@PathVariable long id,@PathVariable String operation,@RequestBody com.sporthub.service.TournamentOperationsService.Command request){return operations.execute(actor(auth),id,operation.toUpperCase(java.util.Locale.ROOT),request);}
    private static long actor(Authentication auth){if(auth==null||!auth.isAuthenticated()||!(auth.getPrincipal() instanceof CustomUserDetails u)||!u.isEnabled()||u.getId()==null||u.getId()<=0)throw new BadCredentialsException("TOURNAMENT_AUTHENTICATION_REQUIRED");return u.getId();}
}
