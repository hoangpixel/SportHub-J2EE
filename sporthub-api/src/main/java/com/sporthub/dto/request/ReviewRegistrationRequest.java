package com.sporthub.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ReviewRegistrationRequest(
        @NotNull Decision decision, @Size(max = 500) String reason) {
    public enum Decision {
        APPROVED,
        REJECTED
    }
}
