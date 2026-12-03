package com.sporthub.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Getter;
import lombok.Setter;

/** Full editable voucher terms. Code remains immutable for saved booking/request identity. */
@Getter @Setter
public class UpdateVoucherRequest extends CreateVoucherRequest {
    @NotBlank @Pattern(regexp = "[a-f0-9]{64}")
    private String expectedRevision;
}
