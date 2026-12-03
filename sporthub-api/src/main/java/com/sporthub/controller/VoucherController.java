package com.sporthub.controller;

import com.sporthub.dto.request.CreateVoucherRequest;
import com.sporthub.dto.request.UpdateVoucherRequest;
import com.sporthub.dto.response.VoucherQuoteResponse;
import com.sporthub.dto.response.VoucherResponse;
import com.sporthub.dto.response.VoucherUsageReportResponse;
import com.sporthub.service.VoucherService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class VoucherController {
    private final VoucherService voucherService;

    @GetMapping("/vouchers/validate")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).VIEW_VOUCHERS)")
    public VoucherQuoteResponse preview(@RequestParam String code, @RequestParam BigDecimal amount) {
        return voucherService.preview(code, amount);
    }

    @PostMapping("/admin/vouchers")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_VOUCHERS)")
    public VoucherResponse create(@Valid @RequestBody CreateVoucherRequest request) {
        return voucherService.create(request);
    }

    @GetMapping("/admin/vouchers")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_VOUCHERS)")
    public Page<VoucherResponse> list(@RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "10") int size,
                                       @RequestParam(required = false) String keyword,
                                       @RequestParam(required = false) String status) {
        return voucherService.search(page, size, keyword, status);
    }

    @GetMapping("/admin/vouchers/{id}")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_VOUCHERS)")
    public VoucherResponse detail(@PathVariable Long id) { return voucherService.detail(id); }

    @PutMapping("/admin/vouchers/{id}")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_VOUCHERS)")
    public VoucherResponse update(@PathVariable Long id, @Valid @RequestBody UpdateVoucherRequest request) {
        return voucherService.update(id, request);
    }

    @PutMapping("/admin/vouchers/{id}/status")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_VOUCHERS)")
    public VoucherResponse updateStatus(@PathVariable Long id, @RequestParam String status) {
        return voucherService.updateStatus(id, status);
    }

    @GetMapping("/admin/vouchers/{id}/usages")
    @PreAuthorize("hasAuthority(T(com.sporthub.constant.Permissions).MANAGE_VOUCHERS)")
    public VoucherUsageReportResponse usages(@PathVariable Long id,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size) {
        return voucherService.usages(id, page, size);
    }
}
