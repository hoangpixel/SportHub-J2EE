package com.sporthub.controller;

import com.sporthub.service.TournamentManagementService;
import com.sporthub.service.TournamentManagementService.*;
import com.sporthub.security.CustomUserDetails;
import org.springframework.security.core.Authentication;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;

@RestController
@RequestMapping("/api/admin/tournaments")
public class TournamentManagementController {
    private final TournamentManagementService service;

    @org.springframework.beans.factory.annotation.Autowired
    private com.sporthub.service.TournamentImageService images;

    @org.springframework.beans.factory.annotation.Autowired
    private com.sporthub.service.TournamentOperationsService operations;

    public TournamentManagementController(TournamentManagementService service) {
        this.service = service;
    }

    @org.springframework.security.access.prepost.PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAnyAuthority('VIEW_TOURNAMENTS','MANAGE_TOURNAMENTS')")
    @GetMapping("/location-capabilities")
    public com.sporthub.service.TournamentLocationService.Capabilities locationCapabilities(
            Authentication auth) {
        return service.locationCapabilities(actor(auth));
    }

    @org.springframework.security.access.prepost.PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAnyAuthority('VIEW_TOURNAMENTS','MANAGE_TOURNAMENTS')")
    @GetMapping("/location-venues")
    public com.sporthub.service.TournamentLocationService.VenueOptions locationVenues(
            Authentication auth,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "50") int size) {
        return service.locationVenues(actor(auth), page, size);
    }

    @org.springframework.security.access.prepost.PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAnyAuthority('VIEW_TOURNAMENTS','MANAGE_TOURNAMENTS')")
    @GetMapping
    public Listing list(
            Authentication auth,
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(required = false) Long sportId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.list(actor(auth), keyword, sportId, status, page, size);
    }

    @org.springframework.security.access.prepost.PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAnyAuthority('VIEW_TOURNAMENTS','MANAGE_TOURNAMENTS')")
    @GetMapping("/{id}")
    public View detail(Authentication auth, @PathVariable long id) {
        return service.detail(actor(auth), id);
    }

    @org.springframework.security.access.prepost.PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAuthority('MANAGE_TOURNAMENTS')")
    @PostMapping
    public ResponseEntity<View> create(Authentication auth, @RequestBody Write request) {
        var row = service.create(actor(auth), request);
        return ResponseEntity.created(java.net.URI.create("/api/admin/tournaments/" + row.id()))
                .body(row);
    }

    @org.springframework.security.access.prepost.PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAuthority('MANAGE_TOURNAMENTS')")
    @PutMapping("/{id}")
    public View update(Authentication auth, @PathVariable long id, @RequestBody Write request) {
        return service.update(actor(auth), id, request);
    }

    @org.springframework.security.access.prepost.PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAuthority('MANAGE_TOURNAMENTS')")
    @PostMapping("/{id}/cancel")
    public View cancel(Authentication auth, @PathVariable long id, @RequestBody Cancel request) {
        return service.cancel(actor(auth), id, request);
    }

    @org.springframework.security.access.prepost.PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAuthority('MANAGE_TOURNAMENTS')")
    @PostMapping("/preview")
    public ResponseEntity<Preview> preview(
            Authentication auth, @RequestBody PreviewRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(service.preview(actor(auth), request));
    }

    @org.springframework.security.access.prepost.PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAnyAuthority('VIEW_TOURNAMENTS','MANAGE_TOURNAMENTS')")
    @GetMapping("/{id}/operations")
    public com.sporthub.service.TournamentOperationsService.Overview operations(
            Authentication auth, @PathVariable long id) {
        return operations.overview(actor(auth), id);
    }

    @org.springframework.security.access.prepost.PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAuthority('MANAGE_TOURNAMENTS')")
    @PostMapping("/{id}/operations/{operation}")
    public com.sporthub.service.TournamentOperationsService.Overview operate(
            Authentication auth,
            @PathVariable long id,
            @PathVariable String operation,
            @RequestBody com.sporthub.service.TournamentOperationsService.Command request) {
        return operations.execute(
                actor(auth), id, operation.toUpperCase(java.util.Locale.ROOT), request);
    }

    @org.springframework.security.access.prepost.PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAnyAuthority('VIEW_TOURNAMENTS','MANAGE_TOURNAMENTS')")
    @GetMapping("/{id}/image")
    public com.sporthub.service.TournamentImageService.Image image(
            Authentication auth, @PathVariable long id) {
        return images.read(actor(auth), id);
    }

    @org.springframework.security.access.prepost.PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAuthority('MANAGE_TOURNAMENTS')")
    @PutMapping("/{id}/image")
    public com.sporthub.service.TournamentImageService.Image image(
            Authentication auth,
            @PathVariable long id,
            @RequestBody com.sporthub.service.TournamentImageService.Update request) {
        return images.save(actor(auth), id, request);
    }

    @org.springframework.security.access.prepost.PreAuthorize(
            "hasAnyRole('ADMIN','OWNER','STAFF') and hasAuthority('MANAGE_TOURNAMENTS')")
    @PostMapping(value = "/images/upload", consumes = "multipart/form-data")
    public java.util.Map<String, String> uploadImage(
            Authentication auth,
            @RequestPart("file") org.springframework.web.multipart.MultipartFile file) {
        return java.util.Map.of("imageUrl", images.upload(actor(auth), file));
    }

    private static long actor(Authentication auth) {
        if (auth == null
                || !auth.isAuthenticated()
                || !(auth.getPrincipal() instanceof CustomUserDetails u)
                || !u.isEnabled()
                || u.getId() == null
                || u.getId() <= 0)
            throw new BadCredentialsException("TOURNAMENT_AUTHENTICATION_REQUIRED");
        return u.getId();
    }
}
