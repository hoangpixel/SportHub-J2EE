package com.sporthub.event;

import java.util.List;

public record SupportChangedEvent(Long conversationId, List<String> recipients) {}
