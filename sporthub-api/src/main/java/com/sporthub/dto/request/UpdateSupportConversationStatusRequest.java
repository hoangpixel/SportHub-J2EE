package com.sporthub.dto.request;

import com.sporthub.enums.SupportStatus;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class UpdateSupportConversationStatusRequest {

    @NotNull(message = "Trạng thái không được để trống")
    private SupportStatus status;

    @jakarta.validation.constraints.Size(max = 500)
    private String reason;
}
