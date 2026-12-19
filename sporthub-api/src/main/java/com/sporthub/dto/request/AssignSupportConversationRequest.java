package com.sporthub.dto.request;

import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class AssignSupportConversationRequest {

    @NotNull(message = "Staff ID không được để trống")
    private Long staffId;

    @jakarta.validation.constraints.Size(max = 500)
    private String reason;
}
