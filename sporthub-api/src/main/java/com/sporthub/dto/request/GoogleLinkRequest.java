package com.sporthub.dto.request;

import jakarta.validation.constraints.*;

public record GoogleLinkRequest(
        @NotBlank @Size(max = 10000) String idToken,
        @NotBlank @Size(max = 200) String currentPassword) {}
