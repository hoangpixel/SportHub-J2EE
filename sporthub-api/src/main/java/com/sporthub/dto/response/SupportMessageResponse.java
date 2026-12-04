package com.sporthub.dto.response;

import com.sporthub.enums.SupportMessageType;
import lombok.AllArgsConstructor;
import lombok.Getter;
import java.time.LocalDateTime;

@Getter
@AllArgsConstructor
public class SupportMessageResponse {

    private Long id;
    private SupportUserSummaryResponse sender;
    private String content;
    private SupportMessageType messageType;
    private LocalDateTime sentAt;
    private LocalDateTime editedAt;
}
