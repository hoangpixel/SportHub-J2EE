package com.sporthub.service;

import com.sporthub.dto.response.RankSummaryDto;
import com.sporthub.entity.*;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.exception.ConflictException;
import com.sporthub.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

@Service @RequiredArgsConstructor
public class RankService {
    private final UserSportRankRepository ranks;
    private final UserRepository users;
    private final SportRepository sports;
    private final jakarta.persistence.EntityManager em;
    private final RankSeasonRepository seasons;
    private final UserSeasonRankResultRepository archives;
    private final MatchParticipantRepository participants;
    private final RankSeasonMatchResultRepository receipts;

    @Transactional(readOnly = true)
    public RankSummaryDto getMyRank(String username, Long sportId) {
        User user = users.findByUsername(username).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return getRank(user.getId(), sportId);
    }

    @Transactional(readOnly = true)
    public RankSummaryDto getRank(Long userId, Long sportId) {
        Sport sport = sport(sportId);
        User user = users.findById(userId).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return summary(ranks.findByUser_IdAndSport_Id(userId, sportId).orElseGet(() -> empty(user, sport)));
    }

    // Registration calls this inside its transaction before storing a rank snapshot.
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public RankSummaryDto getOrCreateRank(Long userId, Long sportId) {
        return summary(lockOrCreate(userId, sportId));
    }

    // Sport precedes all user/rank locks, including first-rank inserts and Season rollover.
    // A transaction spanning sports must acquire ALL sport locks in ascending ID order first.
    @Transactional
    public Sport lockSport(Long sportId) {
        return sports.findLockedById(sportId).orElseThrow(() -> new ResourceNotFoundException("Sport not found"));
    }

    // Hold Sport first, then parent users in ascending ID order, then their rank rows.
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public UserSportRank lockOrCreate(Long userId, Long sportId) {
        Sport sport = lockSport(sportId);
        var managed=seasons.findManagedForUpdate(sportId);
        RankSeason current=null;
        for(var s:managed){em.refresh(s,jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);if(s.getStatus()!=com.sporthub.enums.RankSeasonStatus.CLOSED){if(current!=null)throw new ConflictException("Multiple live seasons");current=s;}}
        if(!managed.isEmpty())SeasonMatchIntegration.requireIsolation();
        User user = users.findLockedById(userId).orElseThrow(() -> new ResourceNotFoundException("Player not found"));
        var existing = ranks.findLockedByUserAndSport(userId, sportId);
        if (existing.isPresent()) {
            // A locking read uses the latest committed row under MySQL REPEATABLE READ.
            // Refresh also replaces an older entity already loaded by the outer transaction.
            var rank = existing.get();
            em.refresh(rank, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
            if(current!=null&&(rank.getRankSeason()==null||!current.getId().equals(rank.getRankSeason().getId())))throw new ConflictException("Rank has no proven current-season ownership");
            return rank;
        }
        if(archives.existsByUser_IdAndSeason_Sport_Id(userId,sportId)||current!=null&&participants.existsByMatch_RankSeason_IdAndUser_Id(current.getId(),userId)||hasReceiptFootprint(userId,managed))
            throw new ConflictException("Missing prior rank; refusing automatic reconstruction from incomplete history");
        var rank=empty(user,sport);rank.setRankSeason(current);return ranks.save(rank);
    }
    private boolean hasReceiptFootprint(Long userId,java.util.List<RankSeason> managed){
        for(var season:managed){
            if(receipts.countBySeason_Id(season.getId())>10000)throw new ConflictException("Rank birth provenance scan exceeds atomic capacity");
            for(var event:receipts.findBySeason_IdOrderByIdAsc(season.getId())){
                if(event.getTeam1PlayerIds()==null||event.getTeam2PlayerIds()==null)throw new ConflictException("Invalid receipt membership; refusing rank creation");
                if(event.getTeam1PlayerIds().contains(userId)||event.getTeam2PlayerIds().contains(userId))return true;
            }
        }return false;
    }

    @Transactional(readOnly = true)
    public Page<RankSummaryDto> leaderboard(Long sportId, int page, int size) {
        sport(sportId);
        return ranks.findBySport_Id(sportId, PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)),
            Sort.by(Sort.Order.desc("ratingPoints"), Sort.Order.asc("user.id")))).map(this::summary);
    }

    private Sport sport(Long id) {
        return sports.findById(id).orElseThrow(() -> new ResourceNotFoundException("Sport not found"));
    }
    private UserSportRank empty(User user, Sport sport) {
        var rank = new UserSportRank(); rank.setUser(user); rank.setSport(sport); return rank;
    }
    private RankSummaryDto summary(UserSportRank rank) {
        User u = rank.getUser(); UserProfile p = u.getProfile();
        return new RankSummaryDto(u.getId(), u.getUsername(), p == null ? null : p.getFullName(),
            p == null ? null : p.getAvatarUrl(), rank.getSport().getId(), rank.getSport().getName(),
            rank.getRatingPoints(), rank.getRankTier(), rank.getRankedMatches(), rank.getWins(), rank.getLosses(), rank.getDraws());
    }
}
