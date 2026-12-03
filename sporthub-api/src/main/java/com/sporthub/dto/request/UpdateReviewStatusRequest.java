package com.sporthub.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record UpdateReviewStatusRequest(
        @NotNull @Pattern(regexp = "VISIBLE|HIDDEN") String status) {
}
