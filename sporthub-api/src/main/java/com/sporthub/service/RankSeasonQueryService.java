package com.sporthub.service;

import com.sporthub.entity.*;
import com.sporthub.enums.RankSeasonStatus;
import com.sporthub.exception.*;
import com.sporthub.repository.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only, detached views; no entity setters or public web API are exposed. */
@Service @RequiredArgsConstructor @Transactional(readOnly = true)
public class RankSeasonQueryService {
    private final RankSeasonRepository seasons;
    private final UserSeasonRankResultRepository results;
    private final SportRepository sports;

    public record SeasonView(Long id, Long sportId, int seasonNumber, String name,
            LocalDateTime startAt, LocalDateTime endAt, RankSeasonStatus status,
            BigDecimal resetRatio, LocalDateTime closedAt) {
        static SeasonView of(RankSeason s) { return new SeasonView(s.getId(),s.getSport().getId(),s.getSeasonNumber(),
            s.getName(),s.getStartAt(),s.getEndAt(),s.getStatus(),s.getResetRatio(),s.getClosedAt()); }
    }
    public record FinalRankView(Long userId, int rating, String tier, int position, int rankedMatches,
            int wins, int losses, int draws, int nextRating, LocalDateTime archivedAt) {
        static FinalRankView of(UserSeasonRankResult r) { return new FinalRankView(r.getUser().getId(),r.getFinalRating(),
            r.getFinalTier(),r.getFinalPosition(),r.getRankedMatches(),r.getWins(),r.getLosses(),r.getDraws(),
            r.getNextSeasonInitialRating(),r.getArchivedAt()); }
    }
    public Optional<SeasonView> activeSeason(Long sportId) { return live(sportId,List.of(RankSeasonStatus.ACTIVE)); }
    public Optional<SeasonView> currentSeason(Long sportId) { return live(sportId,List.of(RankSeasonStatus.ACTIVE,RankSeasonStatus.CLOSING)); }
    private Optional<SeasonView> live(Long sportId,List<RankSeasonStatus> statuses) {
        requireSport(sportId); var found=seasons.findBySport_IdAndStatusIn(sportId,statuses);
        if(found.size()>1)throw new ConflictException("Multiple live seasons: schema invariant violated");
        return found.stream().findFirst().map(SeasonView::of); // Expiry does not silently change lifecycle state.
    }
    public List<SeasonView> seasonHistory(Long sportId) {
        requireSport(sportId);return seasons.findBySport_IdOrderBySeasonNumberDesc(sportId).stream().map(SeasonView::of).toList();
    }
    public Page<FinalRankView> finalLeaderboard(Long seasonId,int page,int size) {
        var s=seasons.findById(seasonId).orElseThrow(()->new ResourceNotFoundException("Season not found"));
        if(s.getStatus()!=RankSeasonStatus.CLOSED)throw new ConflictException("Final leaderboard requires CLOSED season");
        return results.findBySeason_IdOrderByFinalPositionAscUser_IdAsc(seasonId,
            PageRequest.of(Math.max(0,page),Math.min(100,Math.max(1,size)))).map(FinalRankView::of);
    }
    private void requireSport(Long id) { if(id==null||!sports.existsById(id))throw new ResourceNotFoundException("Sport not found"); }
}
