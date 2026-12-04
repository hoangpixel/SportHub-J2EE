package com.sporthub.dto.request;

import jakarta.validation.constraints.*;
import lombok.*;

@Getter
@Setter
public class CreateStaffSupportConversationRequest extends CreateSupportConversationRequest {
    @NotNull private Long customerUserId;
    @Positive private Long venueId;
}
