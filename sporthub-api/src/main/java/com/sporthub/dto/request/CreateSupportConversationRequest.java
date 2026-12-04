package com.sporthub.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class CreateSupportConversationRequest {

    @NotBlank(message = "Chủ đề hỗ trợ không được để trống")
    @Size(max = 200, message = "Chủ đề không được vượt quá 200 ký tự")
    private String subject;

    @NotBlank
    @Size(max = 10000)
    private String initialMessage;
}
