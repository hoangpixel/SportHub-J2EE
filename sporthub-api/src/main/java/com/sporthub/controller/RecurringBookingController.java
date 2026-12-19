package com.sporthub.controller;

import com.sporthub.service.RecurringBookingService;
import com.sporthub.service.RecurringBookingService.*;
import com.sporthub.service.RecurringBookingWorkflow;
import com.sporthub.service.RecurringBookingWorkflow.*;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class RecurringBookingController {
    private final RecurringBookingService groups;
    private final RecurringBookingWorkflow workflow;
    private static final String BOOK =
            "hasAuthority(T(com.sporthub.constant.Permissions).CREATE_BOOKING)";
    private static final String OWN =
            "hasAuthority(T(com.sporthub.constant.Permissions).VIEW_OWN_BOOKINGS)";
    private static final String COURTS =
            "hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_OWN_COURTS)";
    private static final String OWNER = "hasRole('OWNER') and " + COURTS;
    private static final String ADMIN =
            "hasRole('ADMIN') and hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_BOOKINGS)";

    @GetMapping("/courts/{id}/recurring-policy")
    @PreAuthorize(BOOK)
    public Policy policy(@PathVariable Long id) {
        return groups.policy(id);
    }

    @GetMapping("/owner/courts/{id}/recurring-policy")
    @PreAuthorize(COURTS)
    public Policy ownerPolicy(@PathVariable Long id) {
        return groups.ownedPolicy(id);
    }

    @PutMapping("/owner/courts/{id}/recurring-policy")
    @PreAuthorize(COURTS)
    public Policy configure(@PathVariable Long id, @Valid @RequestBody Policy policy) {
        return groups.configure(id, policy);
    }

    @PostMapping("/booking-groups/quote")
    @PreAuthorize(BOOK)
    public Quote quote(@Valid @RequestBody Selection selection) {
        return groups.quote(selection);
    }

    @PostMapping("/recurring-booking-requests")
    @PreAuthorize(BOOK)
    @ResponseStatus(HttpStatus.CREATED)
    public View submit(@Valid @RequestBody Submit request) {
        return workflow.submit(request);
    }

    @GetMapping("/recurring-booking-requests/my")
    @PreAuthorize(OWN)
    public Page<View> requests(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(defaultValue = "") String keyword) {
        return workflow.mine(page, size, keyword);
    }

    @GetMapping("/owner/recurring-booking-requests")
    @PreAuthorize(OWNER)
    public Page<View> ownerRequests(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return workflow.owned(page, size);
    }

    @PostMapping("/owner/recurring-booking-requests/{id}/quote")
    @PreAuthorize(OWNER)
    public Quote preview(@PathVariable Long id, @Valid @RequestBody Terms terms) {
        return workflow.preview(id, terms);
    }

    @PutMapping("/owner/recurring-booking-requests/{id}/offer")
    @PreAuthorize(OWNER)
    public View offer(@PathVariable Long id, @Valid @RequestBody Offer offer) {
        return workflow.offer(id, offer);
    }

    @PutMapping("/owner/recurring-booking-requests/{id}/reject")
    @PreAuthorize(OWNER)
    public View ownerReject(@PathVariable Long id, @Valid @RequestBody Decision decision) {
        return workflow.reject(id, decision, true);
    }

    @PutMapping("/recurring-booking-requests/{id}/accept")
    @PreAuthorize(OWN)
    public View accept(@PathVariable Long id, @Valid @RequestBody Decision decision) {
        return workflow.accept(id, decision.version());
    }

    @PutMapping("/recurring-booking-requests/{id}/reject")
    @PreAuthorize(OWN)
    public View reject(@PathVariable Long id, @Valid @RequestBody Decision decision) {
        return workflow.reject(id, decision, false);
    }

    @GetMapping("/booking-groups/my")
    @PreAuthorize(OWN)
    public Page<Summary> mine(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(defaultValue = "") String keyword) {
        return groups.mine(page, size, keyword);
    }

    @GetMapping("/booking-groups/{id}")
    @PreAuthorize(OWN)
    public Detail detail(@PathVariable Long id) {
        return groups.ownDetail(id);
    }

    @PutMapping("/booking-groups/{id}/cancel")
    @PreAuthorize(OWN)
    public Detail cancel(@PathVariable Long id) {
        return groups.cancel(id);
    }

    @GetMapping("/owner/courts/{id}/booking-groups")
    @PreAuthorize(COURTS)
    public Page<Summary> owned(
            @PathVariable Long id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return groups.owned(id, page, size);
    }

    @GetMapping("/owner/courts/{courtId}/booking-groups/{id}")
    @PreAuthorize(COURTS)
    public Detail ownerDetail(@PathVariable Long courtId, @PathVariable Long id) {
        return groups.ownerDetail(courtId, id);
    }

    @GetMapping("/admin/booking-groups")
    @PreAuthorize(ADMIN)
    public Page<Summary> all(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return groups.all(page, size);
    }

    @GetMapping("/admin/booking-groups/{id}")
    @PreAuthorize(ADMIN)
    public Detail adminDetail(@PathVariable Long id) {
        return groups.adminDetail(id);
    }
}
