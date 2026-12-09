package com.sporthub.controller;

import com.sporthub.dto.response.PaymentResponse;
import com.sporthub.service.PaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class PaymentManagementController {
    private static final String REFUND_ADMIN =
            "hasRole('ADMIN') and hasAuthority(T(com.sporthub.constant.Permissions).VIEW_PAYMENTS)"
                    + " and hasAuthority(T(com.sporthub.constant.Permissions).REFUND_PAYMENT)";

    private final PaymentService paymentService;

    @GetMapping("/owner/payments")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).VIEW_PAYMENTS)")
    public Page<PaymentResponse> ownerPayments(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return paymentService.getOwnerPayments(page, size);
    }

    @GetMapping("/admin/payments")
    @PreAuthorize(
            "hasRole('ADMIN') and hasAuthority(T(com.sporthub.constant.Permissions).VIEW_PAYMENTS)")
    public Page<PaymentResponse> adminPayments(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return paymentService.getAdminPayments(page, size);
    }

    @GetMapping("/admin/payments/refund-queue")
    @PreAuthorize(REFUND_ADMIN)
    public Page<PaymentResponse> refundQueue(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return paymentService.getRefundQueue(page, size);
    }

    @GetMapping("/admin/payments/reconciliation-queue")
    @PreAuthorize(REFUND_ADMIN)
    public Page<PaymentResponse> reconciliationQueue(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return paymentService.getReconciliationQueue(page, size);
    }
}
