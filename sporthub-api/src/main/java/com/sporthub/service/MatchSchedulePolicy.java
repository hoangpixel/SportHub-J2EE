package com.sporthub.service;

import com.sporthub.entity.Match;
import com.sporthub.dto.request.MatchScheduleRequest;

/** Huy supplies a bean checking court hours, sport, dates, duration, break and booking/match
 * overlap under the SAME court lock used by Dat's booking writer. Throw on any conflict. */
public interface MatchSchedulePolicy {
    void validateAndLock(Match match, MatchScheduleRequest schedule);
}
