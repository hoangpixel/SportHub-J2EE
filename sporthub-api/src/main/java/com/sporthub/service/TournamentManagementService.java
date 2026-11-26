package com.sporthub.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.dto.request.TournamentWriteRequest;
import com.sporthub.entity.Tournament;
import com.sporthub.enums.SportStatus;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.SportRepository;
import com.sporthub.repository.TournamentRepository;
import com.sporthub.repository.UserRepository;
import com.sporthub.repository.VenueRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Transactional(isolation = Isolation.READ_COMMITTED)
public class TournamentManagementService {
    private static final Set<String> BEFORE_PLAY = Set.of(
        "DRAFT", "UPCOMING", "REGISTRATION_OPEN", "REGISTRATION_CLOSED");
    private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");
    private final TournamentRepository tournaments;
    private final VenueRepository venues;
    private final SportRepository sports;
    private final UserRepository users;
    private final ObjectMapper json;
    private final JdbcTemplate jdbc;

    public long create(TournamentWriteRequest request, String username) {
        validate(request);
        var sport = sports.findById(request.sportId()).filter(item -> item.getStatus() == SportStatus.ACTIVE)
            .orElseThrow(() -> new ConflictException("Sport must be ACTIVE."));
        var tournament = new Tournament();
        tournament.setSport(sport);
        tournament.setCreatedBy(users.findByUsername(username)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản.")));
        tournament.setStatus("DRAFT");
        tournament.setAutoGenerateBracket(false);
        apply(tournament, request);
        return tournaments.save(tournament).getId();
    }

    public Definition update(long id, TournamentWriteRequest request) {
        validate(request);
        Tournament tournament = lock(id);
        if (!"DRAFT".equals(tournament.getStatus()) || !request.sportId().equals(tournament.getSport().getId())) {
            throw new ConflictException("Only DRAFT fields may change; Sport is fixed.");
        }
        apply(tournament, request);
        return definition(tournament);
    }

    public void delete(long id) {
        Tournament tournament = lock(id);
        if (!BEFORE_PLAY.contains(tournament.getStatus()) && !"CANCELLED".equals(tournament.getStatus())) {
            throw new ConflictException("Không thể xóa giải đã bắt đầu thi đấu.");
        }
        if (count("SELECT COUNT(*) FROM tournament_teams WHERE tournament_id = ?", id) > 0
            || count("SELECT COUNT(*) FROM tournament_rounds WHERE tournament_id = ?", id) > 0
            || count("SELECT COUNT(*) FROM matches WHERE tournament_id = ?", id) > 0) {
            throw new ConflictException("Không thể xóa giải đã có hồ sơ đăng ký hoặc lịch thi đấu.");
        }
        tournaments.delete(tournament);
    }

    public Definition changeStatus(long id, String next, String reason) {
        Tournament tournament = lock(id);
        String current = tournament.getStatus();
        boolean allowed = switch (next) {
            case "REGISTRATION_OPEN" -> "DRAFT".equals(current);
            case "REGISTRATION_CLOSED" -> "REGISTRATION_OPEN".equals(current);
            case "ONGOING" -> "REGISTRATION_CLOSED".equals(current) || "PAUSED".equals(current);
            case "PAUSED", "COMPLETED" -> "ONGOING".equals(current);
            case "CANCELLED" -> BEFORE_PLAY.contains(current);
            default -> false;
        };
        if (!allowed) {
            throw new ConflictException("Invalid Tournament transition.");
        }
        LocalDate today = LocalDate.now(VIETNAM);
        if ("REGISTRATION_OPEN".equals(next)
            && (tournament.getRegistrationStart() == null || tournament.getRegistrationEnd() == null
                || today.isBefore(tournament.getRegistrationStart()) || today.isAfter(tournament.getRegistrationEnd()))) {
            throw new ConflictException("Registration dates are not open.");
        }
        if ("ONGOING".equals(next) || "COMPLETED".equals(next)) {
            long approved = count("SELECT COUNT(*) FROM tournament_teams WHERE tournament_id = ? AND registration_status = 'APPROVED'", id);
            if (!supports(approved) || count("SELECT COUNT(*) FROM matches WHERE tournament_id = ?", id) == 0) {
                throw new ConflictException("Cần đủ đội đã duyệt và lịch thi đấu đã được tạo.");
            }
        }
        if ("ONGOING".equals(next) && !"PAUSED".equals(current)
            && (today.isBefore(tournament.getStartDate()) || today.isAfter(tournament.getEndDate()))) {
            throw new ConflictException("Ngày hiện tại nằm ngoài thời gian thi đấu của giải.");
        }
        if ("COMPLETED".equals(next) && count("""
            SELECT COUNT(*) FROM matches WHERE tournament_id = ?
              AND (status IS NULL OR status <> 'COMPLETED' OR result_recorded_at IS NULL)
            """, id) > 0) {
            throw new ConflictException("Tất cả trận đấu phải hoàn tất và có kết quả được ghi nhận.");
        }
        if ("CANCELLED".equals(next)) {
            cancel(tournament, reason);
        }
        tournament.setStatus(next);
        return definition(tournament);
    }

    private void cancel(Tournament tournament, String reason) {
        if (reason == null || reason.isBlank() || reason.strip().length() > 500) {
            throw new IllegalArgumentException("Nhập lý do hủy giải từ 1 đến 500 ký tự.");
        }
        long id = tournament.getId();
        jdbc.queryForList("SELECT id FROM matches WHERE tournament_id = ? ORDER BY id FOR UPDATE", Long.class, id);
        if (count("""
            SELECT COUNT(*) FROM matches m WHERE m.tournament_id = ?
              AND (m.status IS NULL OR m.status NOT IN ('CREATED', 'SCHEDULED') OR m.actual_start_at IS NOT NULL
                OR EXISTS (SELECT 1 FROM match_participants p WHERE p.match_id = m.id))
            """, id) > 0) {
            throw new ConflictException("Giải đã có hoạt động thi đấu và không thể hủy.");
        }
        jdbc.update("UPDATE matches SET status = 'CANCELLED', updated_at = CURRENT_TIMESTAMP WHERE tournament_id = ?", id);
        tournament.setCancellationReason(reason.strip());
    }

    private void apply(Tournament tournament, TournamentWriteRequest request) {
        tournament.setName(request.name().strip());
        tournament.setDescription(request.description());
        tournament.setVenue(request.venueId() == null ? null : venues.findById(request.venueId())
            .orElseThrow(() -> new IllegalArgumentException("Địa điểm thi đấu không tồn tại.")));
        tournament.setEntryFee(request.entryFee());
        tournament.setMatchDurationMinutes(request.matchDurationMinutes());
        tournament.setStartDate(request.startDate());
        tournament.setEndDate(request.endDate());
        tournament.setRegistrationStart(request.registrationStart());
        tournament.setRegistrationEnd(request.registrationEnd());
        tournament.setMaxTeams(request.maxTeams());
        tournament.setRanked(request.isRanked());
        try {
            tournament.setFormatOptions(json.writeValueAsString(request.options()));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize tournament options.", exception);
        }
    }

    private void validate(TournamentWriteRequest request) {
        if (!"SINGLE_ELIMINATION".equals(request.bracketType()) || !supports(request.maxTeams())
            || request.startDate().isBefore(LocalDate.now(VIETNAM)) || request.endDate().isBefore(request.startDate())
            || request.registrationStart().isAfter(request.registrationEnd())
            || request.registrationEnd().isAfter(request.startDate())) {
            throw new IllegalArgumentException("Use a supported team capacity, format options, and valid registration dates.");
        }
    }

    static boolean supports(long count) {
        return (count >= 3 && count <= 12) || count == 16 || count == 24 || count == 32;
    }

    private Tournament lock(long id) {
        return tournaments.findForUpdate(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy giải đấu."));
    }

    private long count(String statement, long id) {
        return jdbc.queryForObject(statement, Long.class, id);
    }

    private Definition definition(Tournament t) {
        return new Definition(t.getId(), t.getSport().getId(), t.getStatus(), t.getStartDate().atStartOfDay(),
            t.getEndDate().atStartOfDay(), midnight(t.getRegistrationStart()), midnight(t.getRegistrationEnd()),
            Boolean.TRUE.equals(t.getRanked()), t.getMaxTeams() == null ? 0 : t.getMaxTeams(),
            t.getBracketType(), t.getCancellationReason());
    }

    private LocalDateTime midnight(LocalDate date) {
        return date == null ? null : date.atStartOfDay();
    }

    public record Definition(long id, long sportId, String status, LocalDateTime start, LocalDateTime end,
        LocalDateTime registrationStart, LocalDateTime registrationEnd, boolean ranked,
        int maxTeams, String bracketType, String cancellationReason) {}
}
