package com.sporthub.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class CatalogStatusRequest {
    @NotBlank
    private String status;
}
