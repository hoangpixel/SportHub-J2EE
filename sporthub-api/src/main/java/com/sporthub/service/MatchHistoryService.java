package com.sporthub.service;

import com.sporthub.dto.projection.MatchHistoryProjection;
import com.sporthub.dto.request.RecordMatchParticipantRequest;
import com.sporthub.dto.response.MatchHistoryResponse;
import com.sporthub.entity.MatchParticipant;
import com.sporthub.entity.User;
import com.sporthub.enums.MatchResult;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.MatchParticipantRepository;
import com.sporthub.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class MatchHistoryService {

    private final MatchParticipantRepository matchParticipantRepository;
    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public Page<MatchHistoryResponse> getMyMatchHistory(String username, int page, int size) {
        return getMyMatchHistory(username, page, size, null, null);
    }

    @Transactional(readOnly = true)
    public Page<MatchHistoryResponse> getMyMatchHistory(String username, int page, int size, Long sportId, MatchResult result) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng"));

        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 50);

        Pageable pageable = PageRequest.of(safePage, safeSize);

        return matchParticipantRepository
                .findMatchHistoryByUserId(user.getId(), sportId, result == null ? null : result.name(), pageable)
                .map(this::toResponse);
    }

    @Transactional
    public void recordParticipant(RecordMatchParticipantRequest request) {
        if (matchParticipantRepository.existsByMatchIdAndUser_Id(request.matchId(), request.userId())) {
            throw new IllegalStateException("Người chơi đã có lịch sử cho trận đấu này");
        }

        User user = userRepository.findById(request.userId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người chơi"));

        MatchParticipant participant = new MatchParticipant();
        participant.setMatchId(request.matchId());
        participant.setUser(user);
        participant.setTournamentTeamId(request.tournamentTeamId());
        participant.setResult(request.result());
        participant.setRatingBefore(request.ratingBefore());
        participant.setRatingChange(request.ratingChange());
        participant.setRatingAfter(request.ratingAfter());
        participant.setRankTierBefore(request.rankTierBefore());
        participant.setRankTierAfter(request.rankTierAfter());

        matchParticipantRepository.save(participant);
    }

    private MatchHistoryResponse toResponse(MatchHistoryProjection item) {
        return new MatchHistoryResponse(
                item.getMatchId(),
                item.getSportName(),
                item.getTournamentName(),
                item.getRoundName(),
                item.getOpponentName(),
                item.getScore(),
                MatchResult.valueOf(item.getResult()),
                item.getRatingBefore(),
                item.getRatingChange(),
                item.getRatingAfter(),
                item.getRankTierBefore(),
                item.getRankTierAfter(),
                item.getPlayedAt()
        );
    }
}
