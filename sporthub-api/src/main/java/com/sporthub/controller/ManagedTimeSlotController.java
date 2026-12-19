package com.sporthub.controller;

import com.sporthub.dto.request.TimeSlotRequest;
import com.sporthub.dto.response.TimeSlotResponse;
import com.sporthub.service.TimeSlotService;
import com.sporthub.service.ContractScope;
import com.sporthub.security.AuthHelper;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping({
    "/api/owner/time-slots",
    "/api/admin/time-slots",
    "/api/owner/timeslots",
    "/api/admin/timeslots"
})
@RequiredArgsConstructor
@PreAuthorize(
        "hasAnyRole('OWNER', 'ADMIN') and hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_OWN_COURTS)")
public class ManagedTimeSlotController {
    private final TimeSlotService service;
    private final ContractScope contracts;
    private final AuthHelper auth;

    private void requireEntitlement(Authentication actor) {
        if (actor.getAuthorities().stream().noneMatch(a -> "ROLE_ADMIN".equals(a.getAuthority())))
            contracts.requireOwner(auth.getCurrentUserId());
    }

    @GetMapping
    public List<TimeSlotResponse> list() {
        return service.list();
    }

    @PostMapping
    public ResponseEntity<TimeSlotResponse> create(
            @Valid @RequestBody TimeSlotRequest request, Authentication actor) {
        requireEntitlement(actor);
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request));
    }

    @PutMapping("/{id}")
    public TimeSlotResponse update(
            @PathVariable Long id,
            @Valid @RequestBody TimeSlotRequest request,
            Authentication actor) {
        requireEntitlement(actor);
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deactivate(@PathVariable Long id, Authentication actor) {
        requireEntitlement(actor);
        service.deactivate(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/generate-standards")
    public Map<String, Integer> generate(Authentication actor) {
        requireEntitlement(actor);
        return Map.of("added", service.generateStandards());
    }
}
