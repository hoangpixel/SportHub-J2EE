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

    @org.springframework.beans.factory.annotation.Value(
            "${sporthub.development.rank-demo-matches:false}")
    private boolean forwardHistory;

    @Transactional(readOnly = true)
    public Page<MatchHistoryResponse> getMyMatchHistory(String username, int page, int size) {
        return getMyMatchHistory(username, page, size, null, null);
    }

    @Transactional(readOnly = true)
    public Page<MatchHistoryResponse> getMyMatchHistory(
            String username, int page, int size, Long sportId, MatchResult result) {
        return getMyMatchHistory(username, page, size, sportId, result, null);
    }

    @Transactional(readOnly = true)
    public Page<MatchHistoryResponse> getMyMatchHistory(
            String username, int page, int size, Long sportId, MatchResult result, Long seasonId) {
        if (sportId != null && sportId <= 0 || seasonId != null && seasonId <= 0)
            throw new IllegalArgumentException("Invalid history filter");
        if (seasonId != null && !forwardHistory)
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                    "SEASON_HISTORY_NOT_READY");
        User user =
                userRepository
                        .findByUsername(username)
                        .orElseThrow(
                                () -> new ResourceNotFoundException("Không tìm thấy người dùng"));

        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 50);

        Pageable pageable = PageRequest.of(safePage, safeSize);
        if (seasonId != null)
            return matchParticipantRepository
                    .findV12SeasonHistory(
                            user.getId(),
                            sportId,
                            result == null ? null : result.name(),
                            seasonId,
                            pageable)
                    .map(this::toResponse);

        return (forwardHistory
                        ? matchParticipantRepository.findV12MatchHistoryByUserId(
                                user.getId(),
                                sportId,
                                result == null ? null : result.name(),
                                pageable)
                        : matchParticipantRepository.findMatchHistoryByUserId(
                                user.getId(),
                                sportId,
                                result == null ? null : result.name(),
                                pageable))
                .map(this::toResponse);
    }

    @Transactional
    public void recordParticipant(RecordMatchParticipantRequest request) {
        if (matchParticipantRepository.existsByMatchIdAndUser_Id(
                request.matchId(), request.userId())) {
            throw new IllegalStateException("Người chơi đã có lịch sử cho trận đấu này");
        }

        User user =
                userRepository
                        .findById(request.userId())
                        .orElseThrow(
                                () -> new ResourceNotFoundException("Không tìm thấy người chơi"));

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
        var response =
                new MatchHistoryResponse(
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
                        item.getPlayedAtText() == null
                                ? item.getPlayedAt()
                                : java.time.LocalDateTime.parse(item.getPlayedAtText()),
                        item.getSeasonId(),
                        item.getRanked(),
                        item.getHomePlayers(),
                        item.getAwayPlayers());
        response.setSeasonName(item.getSeasonName());
        response.setMatchName(item.getMatchName());
        response.setOwnTeamName(item.getOwnTeamName());
        response.setEvidenceStatus(item.getEvidenceStatus());
        return response;
    }
}
