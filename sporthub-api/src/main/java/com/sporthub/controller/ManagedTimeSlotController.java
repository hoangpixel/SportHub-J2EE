package com.sporthub.controller;

import com.sporthub.dto.request.TimeSlotRequest;
import com.sporthub.dto.response.TimeSlotResponse;
import com.sporthub.service.TimeSlotService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping({"/api/owner/time-slots", "/api/admin/time-slots", "/api/owner/timeslots", "/api/admin/timeslots"})
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('OWNER', 'ADMIN') and hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_OWN_COURTS)")
public class ManagedTimeSlotController {
    private final TimeSlotService service;

    @GetMapping
    public List<TimeSlotResponse> list() { return service.list(); }

    @PostMapping
    public ResponseEntity<TimeSlotResponse> create(@Valid @RequestBody TimeSlotRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request));
    }

    @PutMapping("/{id}")
    public TimeSlotResponse update(@PathVariable Long id, @Valid @RequestBody TimeSlotRequest request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deactivate(@PathVariable Long id) {
        service.deactivate(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/generate-standards")
    public Map<String, Integer> generate() { return Map.of("added", service.generateStandards()); }
}
