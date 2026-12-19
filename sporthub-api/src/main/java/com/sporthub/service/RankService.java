package com.sporthub.service;

import com.sporthub.dto.response.RankSummaryDto;
import com.sporthub.entity.*;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.*;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class RankService {
    private final UserSportRankRepository ranks;
    private final UserRepository users;
    private final SportRepository sports;
    private final jakarta.persistence.EntityManager em;

    @Transactional(readOnly = true)
    public RankSummaryDto getMyRank(String username, Long sportId) {
        User user =
                users.findByUsername(username)
                        .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return getRank(user.getId(), sportId);
    }

    @Transactional(readOnly = true)
    public RankSummaryDto getRank(Long userId, Long sportId) {
        positiveId(userId);
        sport(sportId);
        users.findById(userId).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return summary(
                ranks.findByUser_IdAndSport_Id(userId, sportId)
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Rank for this user and sport was not found")));
    }

    @Transactional(readOnly = true)
    public List<RankSummaryDto> getMyRanks(String username) {
        User user =
                users.findByUsername(username)
                        .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return getUserRanks(user.getId());
    }

    @Transactional(readOnly = true)
    public List<RankSummaryDto> getUserRanks(Long userId) {
        positiveId(userId);
        users.findById(userId).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return ranks.findByUser_IdOrderBySport_IdAsc(userId).stream().map(this::summary).toList();
    }

    @Transactional
    public RankSummaryDto getOrCreateRank(Long userId, Long sportId) {
        return summary(lockOrCreate(userId, sportId));
    }

    @Transactional
    public UserSportRank lockOrCreate(Long userId, Long sportId) {
        User user =
                users.findLockedById(userId)
                        .orElseThrow(() -> new ResourceNotFoundException("Player not found"));
        Sport sport = sport(sportId);
        var existing = ranks.findLockedByUserAndSport(userId, sportId);
        if (existing.isPresent()) {

            var rank = existing.get();
            em.refresh(rank, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
            return rank;
        }
        return ranks.save(empty(user, sport));
    }

    @Transactional(readOnly = true)
    public Page<RankSummaryDto> leaderboard(Long sportId, int page, int size) {
        sport(sportId);
        return ranks.findBySport_Id(
                        sportId,
                        PageRequest.of(
                                Math.max(0, page),
                                Math.min(100, Math.max(1, size)),
                                Sort.by(
                                        Sort.Order.desc("ratingPoints"),
                                        Sort.Order.asc("user.id"))))
                .map(this::summary);
    }

    private Sport sport(Long id) {
        positiveId(id);
        return sports.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Sport not found"));
    }

    private static void positiveId(Long id) {
        if (id == null || id <= 0) throw new IllegalArgumentException("A positive ID is required");
    }

    private UserSportRank empty(User user, Sport sport) {
        var rank = new UserSportRank();
        rank.setUser(user);
        rank.setSport(sport);
        return rank;
    }

    private RankSummaryDto summary(UserSportRank rank) {
        User u = rank.getUser();
        UserProfile p = u.getProfile();
        return new RankSummaryDto(
                u.getId(),
                u.getUsername(),
                p == null ? null : p.getFullName(),
                p == null ? null : p.getAvatarUrl(),
                rank.getSport().getId(),
                rank.getSport().getName(),
                rank.getRatingPoints(),
                EloPolicy.tier(rank.getRatingPoints()),
                rank.getRankedMatches(),
                rank.getWins(),
                rank.getLosses(),
                rank.getDraws(),
                rank.getId(),
                rank.getUpdatedAt());
    }
}
