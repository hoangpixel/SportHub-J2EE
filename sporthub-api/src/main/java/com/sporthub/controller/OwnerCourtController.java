package com.sporthub.controller;

import com.sporthub.dto.request.CourtPriceRequest;
import com.sporthub.dto.request.CourtRequest;
import com.sporthub.dto.request.CourtScheduleRequest;
import com.sporthub.dto.request.VenueRequest;
import com.sporthub.dto.request.CatalogStatusRequest;
import com.sporthub.dto.request.GenerateCourtPricesRequest;
import com.sporthub.dto.response.CourtPriceResponse;
import com.sporthub.dto.response.CourtResponse;
import com.sporthub.dto.response.CourtScheduleResponse;
import com.sporthub.dto.response.VenueResponse;
import com.sporthub.security.AuthHelper;
import com.sporthub.service.CourtPriceService;
import com.sporthub.service.CourtScheduleService;
import com.sporthub.service.CourtService;
import com.sporthub.service.VenueService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/owner")
@RequiredArgsConstructor
public class OwnerCourtController {

    private final VenueService venueService;
    private final CourtService courtService;
    private final CourtScheduleService scheduleService;
    private final CourtPriceService priceService;
    private final AuthHelper authHelper;
    private final com.sporthub.service.ContractScope contracts;

    private Long operatingOwner() {
        Long actor = authHelper.getCurrentUserId();
        var authentication = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (authentication.getAuthorities().stream().noneMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()))) {
            contracts.requireOwner(actor);
        }
        return actor;
    }

    @PutMapping("/venues/{id}/status")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).UPDATE_OWN_VENUE)")
    public ResponseEntity<VenueResponse> updateVenueStatus(@PathVariable Long id,
            @Valid @RequestBody CatalogStatusRequest request) {
        return ResponseEntity.ok(venueService.updateStatus(operatingOwner(), id, request.getStatus()));
    }

    @PutMapping("/courts/{id}/status")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_OWN_COURTS)")
    public ResponseEntity<CourtResponse> updateCourtStatus(@PathVariable Long id,
            @Valid @RequestBody CatalogStatusRequest request) {
        return ResponseEntity.ok(courtService.updateStatus(operatingOwner(), id, request.getStatus()));
    }

    @PostMapping("/courts/{id}/auto-generate-prices")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_OWN_COURTS)")
    public ResponseEntity<List<CourtPriceResponse>> generatePrices(@PathVariable Long id,
            @Valid @RequestBody GenerateCourtPricesRequest request) {
        return ResponseEntity.ok(priceService.generatePrices(operatingOwner(), id, request));
    }

    @GetMapping("/venues/{id}")
    @PreAuthorize("hasRole('OWNER') or hasRole('ADMIN')")
    public ResponseEntity<VenueResponse> getOwnedVenue(@PathVariable Long id) {
        return ResponseEntity.ok(venueService.getOwnedVenue(authHelper.getCurrentUserId(), id));
    }

    @GetMapping("/venues")
    @PreAuthorize(
        "hasAuthority(T(com.sporthub.constant.Permissions).CREATE_VENUE)"
    )
    public ResponseEntity<Page<VenueResponse>> getMyVenues(
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long sportId,
            @RequestParam(defaultValue = "id") String sortBy,
            @RequestParam(defaultValue = "desc") String direction,

            @RequestParam(defaultValue = "0")
            int page,

            @RequestParam(defaultValue = "10")
            int size) {

        Long ownerId = authHelper.getCurrentUserId();

        return ResponseEntity.ok(
                venueService.searchOwnedVenues(ownerId, keyword, status, sportId, page, size, sortBy, direction)
        );
    }

    @PostMapping("/venues")
    @PreAuthorize(
        "hasAuthority(T(com.sporthub.constant.Permissions).CREATE_VENUE)"
    )
    public ResponseEntity<VenueResponse> createVenue(
            @Valid @RequestBody VenueRequest request) {

        Long ownerId = operatingOwner();

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(venueService.createVenue(ownerId, request));
    }

    @PutMapping("/venues/{id}")
    @PreAuthorize(
        "hasAuthority(T(com.sporthub.constant.Permissions).UPDATE_OWN_VENUE)"
    )
    public ResponseEntity<VenueResponse> updateVenue(
            @PathVariable Long id,
            @Valid @RequestBody VenueRequest request) {

        Long ownerId = operatingOwner();

        return ResponseEntity.ok(
                venueService.updateVenue(ownerId, id, request)
        );
    }

    @DeleteMapping("/venues/{id}")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).DELETE_OWN_VENUE)")
    public ResponseEntity<Void> deleteVenue(@PathVariable Long id) {
        venueService.deleteVenue(operatingOwner(), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/courts")
    @PreAuthorize(
        "hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_OWN_COURTS)"
    )
    public ResponseEntity<Page<CourtResponse>> getMyCourts(

            @RequestParam(defaultValue = "")
            String keyword,

            @RequestParam(required = false)
            Long sportId,

            @RequestParam(required = false)
            Long venueId,

            @RequestParam(required = false)
            String status,

            @RequestParam(defaultValue = "0")
            int page,

            @RequestParam(defaultValue = "10")
            int size,

            @RequestParam(defaultValue = "id")
            String sortBy,

            @RequestParam(defaultValue = "desc")
            String direction) {

        Long ownerId = authHelper.getCurrentUserId();

        return ResponseEntity.ok(
                courtService.searchCourtsByOwner(
                        ownerId, keyword, sportId, venueId,
                        status, page, size, sortBy, direction
                )
        );
    }

    @PostMapping("/courts")
    @PreAuthorize(
        "hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_OWN_COURTS)"
    )
    public ResponseEntity<CourtResponse> createCourt(
            @Valid @RequestBody CourtRequest request) {

        Long ownerId = operatingOwner();

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(courtService.createCourt(ownerId, request));
    }

    @PutMapping("/courts/{id}")
    @PreAuthorize(
        "hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_OWN_COURTS)"
    )
    public ResponseEntity<CourtResponse> updateCourt(
            @PathVariable Long id,
            @Valid @RequestBody CourtRequest request) {

        Long ownerId = operatingOwner();

        return ResponseEntity.ok(
                courtService.updateCourt(ownerId, id, request)
        );
    }


    @DeleteMapping("/courts/{id}")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_OWN_COURTS)")
    public ResponseEntity<Void> deleteCourt(@PathVariable Long id) {
        courtService.deleteCourt(operatingOwner(), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/courts/{id}/schedule")
    @PreAuthorize(
        "hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_OWN_COURTS) and @contractScope.courtReadable(authentication, #id)"
    )
    public ResponseEntity<List<CourtScheduleResponse>> getSchedule(
            @PathVariable Long id) {

        return ResponseEntity.ok(
                scheduleService.getSchedules(id)
        );
    }

    @PutMapping("/courts/{id}/schedule")
    @PreAuthorize(
        "hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_OWN_COURTS)"
    )
    public ResponseEntity<List<CourtScheduleResponse>> updateSchedule(
            @PathVariable Long id,
            @RequestBody List<@Valid CourtScheduleRequest> requests) {

        Long ownerId = operatingOwner();

        return ResponseEntity.ok(
                scheduleService.updateSchedules(ownerId, id, requests)
        );
    }

    @GetMapping("/courts/{id}/prices")
    @PreAuthorize(
        "hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_OWN_COURTS) and @contractScope.courtReadable(authentication, #id)"
    )
    public ResponseEntity<List<CourtPriceResponse>> getPrices(
            @PathVariable Long id) {

        return ResponseEntity.ok(
                priceService.getPrices(id)
        );
    }

    @PutMapping("/courts/{id}/prices")
    @PreAuthorize(
        "hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_OWN_COURTS)"
    )
    public ResponseEntity<List<CourtPriceResponse>> updatePrices(
            @PathVariable Long id,
            @RequestBody List<@Valid CourtPriceRequest> requests) {

        Long ownerId = operatingOwner();

        return ResponseEntity.ok(
                priceService.updatePrices(ownerId, id, requests)
        );
    }
}
