package com.sporthub.service;

import com.sporthub.entity.Match;
import com.sporthub.dto.request.MatchScheduleRequest;

public interface MatchSchedulePolicy {
    void validateAndLock(Match match, MatchScheduleRequest schedule);
}
