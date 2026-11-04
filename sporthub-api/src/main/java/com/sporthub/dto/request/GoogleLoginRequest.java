package com.sporthub.dto.request;

import jakarta.validation.constraints.*;

public record GoogleLoginRequest(@NotBlank @Size(max = 10000) String idToken) {}
