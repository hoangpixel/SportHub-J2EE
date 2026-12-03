package com.sporthub.dto.request;

import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class CreateReviewRequest {
    @NotNull @Positive
    private Long bookingId;

    @NotNull @Positive
    private Long courtId;

    @NotNull @Min(1) @Max(5)
    private Integer rating;

    @Size(max = 2000)
    private String comment;
}
