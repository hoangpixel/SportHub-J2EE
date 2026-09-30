package com.sporthub.event;

import com.sporthub.dto.response.SupportMessageResponse;

public record SupportMessageCreatedEvent(Long conversationId, SupportMessageResponse message) {
}