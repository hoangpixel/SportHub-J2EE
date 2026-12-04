package com.sporthub.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class UpdateVoucherRequest extends CreateVoucherRequest {
    @NotBlank
    @Pattern(regexp = "[a-f0-9]{64}")
    private String expectedRevision;
}
