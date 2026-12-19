package com.sporthub.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RefundBankDetails(
        @NotBlank @Size(max = 100) String bankName,
        @NotBlank @Pattern(regexp = "[A-Za-z0-9]{4,34}") String accountNumber,
        @NotBlank @Size(max = 120) String accountHolder) {}
