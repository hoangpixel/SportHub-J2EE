package com.sporthub.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class SendSupportMessageRequest {

    @NotBlank(message = "Nội dung tin nhắn không được để trống")
    @jakarta.validation.constraints.Size(max = 10000)
    private String content;
}
