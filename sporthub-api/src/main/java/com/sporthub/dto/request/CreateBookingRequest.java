package com.sporthub.dto.request;

import com.sporthub.enums.BookingType;
import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Getter
@Setter
public class CreateBookingRequest {
    @NotNull @Positive private Long courtId;

    @NotNull private LocalDate bookingDate;

    @NotEmpty
    @Size(max = 48)
    private List<@NotNull @Positive Long> timeSlotIds;

    @NotNull private BookingType bookingType = BookingType.PRIVATE;

    @Min(1)
    private Integer minPlayers;

    @Min(2)
    private Integer maxPlayers;

    private LocalDateTime joinDeadline;

    @Size(max = 500)
    private String note;

    @Size(max = 50)
    private String voucherCode;

    @DecimalMin("0")
    @DecimalMax("9999999999.99")
    @Digits(integer = 10, fraction = 2)
    private java.math.BigDecimal expectedTotal;

    @Pattern(regexp = "[a-f0-9]{64}")
    private String revision;

    private java.util.UUID requestId;
}
