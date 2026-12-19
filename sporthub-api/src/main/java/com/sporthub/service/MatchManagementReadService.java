package com.sporthub.service;

import com.sporthub.dto.response.MatchDto;
import com.sporthub.repository.MatchRepository;
import java.time.*;
import java.util.*;
import org.springframework.data.domain.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class MatchManagementReadService {
    private final MatchRepository matches;
    private final MatchLifecycleService lifecycle;
    private final ContractScope scope;
    private final JdbcTemplate jdbc;

    public MatchManagementReadService(
            MatchRepository matches,
            MatchLifecycleService lifecycle,
            ContractScope scope,
            JdbcTemplate jdbc) {
        this.matches = matches;
        this.lifecycle = lifecycle;
        this.scope = scope;
        this.jdbc = jdbc;
    }

    private void requireRead(Authentication auth) {
        if (auth == null
                || !auth.isAuthenticated()
                || auth.getAuthorities().stream()
                        .noneMatch(
                                a ->
                                        Set.of("VIEW_MATCHES", "MANAGE_MATCHES")
                                                .contains(a.getAuthority()))
                || auth.getAuthorities().stream()
                        .noneMatch(
                                a ->
                                        Set.of("ROLE_ADMIN", "ROLE_OWNER", "ROLE_STAFF")
                                                .contains(a.getAuthority()))
                || jdbc.queryForObject(
                                "SELECT COUNT(DISTINCT u.id) FROM users u JOIN user_roles ur ON ur.user_id=u.id JOIN roles r ON r.id=ur.role_id LEFT JOIN role_permissions rp ON rp.role_id=r.id LEFT JOIN permissions p ON p.id=rp.permission_id WHERE u.username=? AND u.status='ACTIVE' AND r.name IN ('ADMIN','OWNER','STAFF') AND (r.name='ADMIN' OR p.code IN ('VIEW_MATCHES','MANAGE_MATCHES'))",
                                Integer.class,
                                auth.getName())
                        != 1)
            throw new org.springframework.security.access.AccessDeniedException(
                    "MATCH_READ_FORBIDDEN");
    }

    private boolean admin(Authentication auth) {
        return auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
    }

    private List<Long> venues(Authentication auth) {
        return jdbc.queryForList("SELECT id FROM venues", Long.class).stream()
                .filter(id -> scope.venueReadable(auth, id))
                .toList();
    }

    public Page<MatchDto> list(
            Authentication auth,
            Long tournament,
            String status,
            LocalDate day,
            String keyword,
            int page,
            int size) {
        requireRead(auth);
        if (admin(auth))
            return lifecycle.filteredList(tournament, status, day, keyword, page, size);
        var ids = venues(auth);
        var paging = PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)));
        if (ids.isEmpty()) return Page.empty(paging);
        String state =
                status == null || status.isBlank() ? null : status.strip().toUpperCase(Locale.ROOT);
        if (state != null
                && !Set.of("CREATED", "SCHEDULED", "IN_PROGRESS", "COMPLETED", "CANCELLED")
                        .contains(state))
            throw new IllegalArgumentException("INVALID_MATCH_STATUS");
        if (keyword != null && keyword.length() > 150)
            throw new IllegalArgumentException("INVALID_MATCH_SEARCH");
        String term =
                keyword == null || keyword.isBlank()
                        ? null
                        : "%"
                                + keyword.strip()
                                        .toLowerCase(Locale.ROOT)
                                        .replace("!", "!!")
                                        .replace("%", "!%")
                                        .replace("_", "!_")
                                + "%";
        var zone = ZoneId.of("Asia/Ho_Chi_Minh");
        var today = LocalDate.now(zone);
        var start = LocalDateTime.ofInstant(today.atStartOfDay(zone).toInstant(), ZoneOffset.UTC);
        var end =
                LocalDateTime.ofInstant(
                        today.plusDays(1).atStartOfDay(zone).toInstant(), ZoneOffset.UTC);
        return matches.searchManagementScoped(
                        ids,
                        tournament,
                        state,
                        day == null ? null : day.atStartOfDay(),
                        day == null ? null : day.plusDays(1).atStartOfDay(),
                        term,
                        start,
                        end,
                        paging)
                .map(lifecycle::dto);
    }

    public List<MatchLifecycleService.MatchTournamentOption> tournaments(Authentication auth) {
        requireRead(auth);
        if (admin(auth)) return lifecycle.tournamentOptions();
        var ids = venues(auth);
        if (ids.isEmpty()) return List.of();
        return matches.tournamentOptionsScoped(ids).stream()
                .map(
                        r ->
                                new MatchLifecycleService.MatchTournamentOption(
                                        ((Number) r[0]).longValue(), (String) r[1]))
                .toList();
    }
}
