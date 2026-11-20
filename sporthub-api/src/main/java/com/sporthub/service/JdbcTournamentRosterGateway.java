package com.sporthub.service;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.dao.DataAccessException;
import com.sporthub.exception.ConflictException;

@Component @RequiredArgsConstructor
public class JdbcTournamentRosterGateway implements TournamentRosterGateway {
    private final JdbcTemplate jdbc;
    public List<Long> rosterUserIds(Long tournamentTeamId) {
        try {
            return jdbc.queryForList("select user_id from tournament_team_members where tournament_team_id = ? order by user_id", Long.class, tournamentTeamId);
        } catch (DataAccessException ex) {
            throw new ConflictException("Tournament roster dependency unavailable; result was not recorded");
        }
    }
}
