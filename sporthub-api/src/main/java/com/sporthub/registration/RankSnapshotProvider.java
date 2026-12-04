package com.sporthub.registration;

import java.time.Instant;
import java.util.List;

public interface RankSnapshotProvider {
    List<MemberRank> snapshot(Long sportId, List<Long> userIds);

    record MemberRank(
            Long userId,
            Integer ratingPoints,
            String rankCode,
            String version,
            Instant calculatedAt) {}
}
