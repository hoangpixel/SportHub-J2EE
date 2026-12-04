package com.sporthub.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Getter
@Setter
public class ReserveCourtRequest {
    @NotNull private LocalDate date;

    @NotEmpty
    @Size(max = 24)
    private List<@NotNull @Min(1) Long> timeSlotIds;

    @Size(max = 500)
    private String note;

    @NotNull private UUID requestId;

    @NotNull
    @DecimalMin("0")
    @DecimalMax("9999999999")
    private BigDecimal expectedTotal;

    @jakarta.validation.constraints.Pattern(regexp = "[a-f0-9]{64}")
    private String revision;

    @Size(max = 50)
    private String voucherCode;
}
