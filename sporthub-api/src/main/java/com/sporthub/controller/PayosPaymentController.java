package com.sporthub.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.sporthub.service.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/payments/payos")
public class PayosPaymentController {
    private final PayosPaymentService payments;
    private final PayosGateway gateway;

    @GetMapping("/status")
    public Map<String, Boolean> status() {
        return Map.of("enabled", gateway.enabled());
    }

    @PostMapping("/bookings/{id}")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).CREATE_BOOKING)")
    public PayosPaymentService.Receipt start(@PathVariable Long id) {
        return payments.start(id);
    }

    @GetMapping("/bookings/{id}")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).VIEW_OWN_BOOKINGS)")
    public PayosPaymentService.Receipt get(@PathVariable Long id) {
        return payments.get(id);
    }

    @PostMapping("/booking-groups/{id}")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).CREATE_BOOKING)")
    public PayosPaymentService.Receipt startGroup(@PathVariable Long id) {
        return payments.startGroup(id);
    }

    @GetMapping("/booking-groups/{id}")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).VIEW_OWN_BOOKINGS)")
    public PayosPaymentService.Receipt getGroup(@PathVariable Long id) {
        return payments.getGroup(id);
    }

    @PostMapping("/webhook")
    public Map<String, String> webhook(@RequestBody JsonNode body) {
        payments.webhook(body);
        return Map.of("code", "00", "desc", "success");
    }
}
