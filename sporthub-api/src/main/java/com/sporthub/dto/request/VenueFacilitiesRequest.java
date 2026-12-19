package com.sporthub.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record VenueFacilitiesRequest(
        @NotNull @Size(max = 100) List<@NotBlank @Size(max = 100) String> facilities) {}
