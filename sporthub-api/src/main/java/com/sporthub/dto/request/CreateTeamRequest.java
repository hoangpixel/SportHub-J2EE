package com.sporthub.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class CreateTeamRequest {

    @NotBlank
    @Size(max = 150)
    private String name;

    @NotNull
    private Long sportId;

    @Size(max = 5000)
    private String description;

    @Size(max = 500)
    private String logoUrl;
}
