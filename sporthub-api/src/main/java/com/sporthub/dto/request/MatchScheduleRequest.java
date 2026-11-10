package com.sporthub.dto.request;

import java.time.LocalDateTime;

public record MatchScheduleRequest(Long courtId, LocalDateTime startAt, LocalDateTime endAt) {}
