package com.sporthub.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class CourtRequest {

    @NotNull(message = "venueId không được để trống")
    private Long venueId;

    @NotNull(message = "sportId không được để trống")
    private Long sportId;

    @NotBlank(message = "Tên sân không được để trống")
    @Size(max = 150)
    private String name;

    private String description;

    @Size(max = 500)
    private String imageUrl;

    @Size(max = 100)
    private String courtType;

    private Integer capacity;
}
