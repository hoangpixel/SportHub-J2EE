package com.sporthub.controller;

import com.sporthub.dto.request.MatchScheduleRequest;
import com.sporthub.dto.response.CompetitiveMatchScore.Cards;
import com.sporthub.service.MatchLifecycleService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAccessor;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.List;

@RestController
@RequestMapping("/api/matches")
@RequiredArgsConstructor
public class MatchSchedulingController {
    private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");
    private final MatchLifecycleService matches;

    @PutMapping("/{id}/schedule")
    @PreAuthorize("hasAuthority('MANAGE_MATCHES') and @contractScope.matchAllowed(authentication, #id) and @contractScope.courtAllowed(authentication, #request.courtId())")
    public Map<String, String> schedule(@PathVariable long id, @Valid @RequestBody ScheduleRequest request) {
        matches.schedule(id, new MatchScheduleRequest(request.courtId(),
            localTime(request.scheduledStartAt()), localTime(request.scheduledEndAt())));
        return Map.of("message", "Xếp lịch sân cho trận đấu thành công.");
    }

    @GetMapping("/{id}/start-roster")
    @PreAuthorize("hasAuthority('MANAGE_MATCHES') and @contractScope.matchAllowed(authentication, #id)")
    public MatchLifecycleService.StartRoster startRoster(@PathVariable long id) {
        return matches.startRoster(id);
    }

    @PostMapping("/{id}/start")
    @PreAuthorize("hasAuthority('MANAGE_MATCHES') and @contractScope.matchAllowed(authentication, #id)")
    public StartResult start(@PathVariable long id, @Valid @RequestBody StartRequest request) {
        var match = matches.startWithRoster(id, request.userIds());
        return new StartResult(true, "Started", match.rankSeasonId());
    }

    @PostMapping("/{id}/result")
    @PreAuthorize("hasAuthority('MANAGE_MATCHES') and @contractScope.matchAllowed(authentication, #id)")
    public Map<String, String> result(@PathVariable long id, @Valid @RequestBody ResultRequest request, Authentication actor) {
        String kind = request.kind() == null ? "NORMAL" : request.kind();
        if ("NORMAL".equals(kind)) {
            if (request.forfeitingTeamId() != null || request.reason() != null) {
                throw new IllegalArgumentException("Kết quả thường không nhận lý do hoặc đội bỏ cuộc.");
            }
            matches.completeWithStartRoster(id, request.team1Score(), request.team2Score(), request.penaltiesHome(),
                request.penaltiesAway(), request.homeCards(), request.awayCards(), request.winnerTeamId(), actor.getName());
        } else {
            if (request.forfeitingTeamId() == null || request.team1Score() != null || request.team2Score() != null
                || request.penaltiesHome() != null || request.penaltiesAway() != null
                || request.homeCards() != null || request.awayCards() != null) {
                throw new IllegalArgumentException("Kết quả bỏ cuộc cần đội bỏ cuộc và không nhận tỷ số hoặc thẻ.");
            }
            matches.recordAdministrativeResult(id, kind, request.forfeitingTeamId(), request.reason(),
                request.winnerTeamId(), actor.getName());
        }
        return Map.of("message", "Cập nhật kết quả trận đấu và đẩy nhánh đấu thành công.");
    }

    private LocalDateTime localTime(String value) {
        try {
            TemporalAccessor parsed = DateTimeFormatter.ISO_DATE_TIME.parseBest(value,
                OffsetDateTime::from, LocalDateTime::from);
            if (parsed instanceof OffsetDateTime offset) {
                return offset.atZoneSameInstant(VIETNAM).toLocalDateTime();
            }
            return LocalDateTime.from(parsed);
        } catch (DateTimeParseException exception) {
            throw new IllegalArgumentException("Thời gian thi đấu không hợp lệ.", exception);
        }
    }

    public record ScheduleRequest(@NotNull @Positive Long courtId,
                                  @NotNull String scheduledStartAt, @NotNull String scheduledEndAt) {}
    public record StartRequest(@NotNull @Size(min = 2, max = 200) List<@NotNull @Positive Long> userIds) {}
    public record StartResult(boolean success, String code, Long seasonId) {}
    public record ResultRequest(@PositiveOrZero Integer team1Score, @PositiveOrZero Integer team2Score,
                                @PositiveOrZero Integer penaltiesHome, @PositiveOrZero Integer penaltiesAway,
                                @Valid Cards homeCards, @Valid Cards awayCards,
                                String kind, @Positive Long forfeitingTeamId, @Size(max = 500) String reason,
                                @Positive Long winnerTeamId) {}
}
