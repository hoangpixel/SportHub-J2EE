package com.sporthub.service;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import com.sporthub.exception.ConflictException;

@Component
@RequiredArgsConstructor
public class JdbcTournamentRosterGateway implements TournamentRosterGateway {

    private final JdbcTemplate jdbc;

    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.beans.factory.ObjectProvider<
                    com.sporthubrank.persistence.WorkflowRosterReader>
            verifiedReaders;

    @Override
    public boolean requiresSeasonCoordinator() {
        return verifiedReaders != null && verifiedReaders.getIfAvailable() != null;
    }

    @Override
    public List<Long> rosterUserIds(Long tournamentTeamId) {
        if (tournamentTeamId == null || tournamentTeamId <= 0)
            throw new IllegalArgumentException(
                    "Positive tournament registration entry ID required");
        var reader = verifiedReaders == null ? null : verifiedReaders.getIfAvailable();
        if (reader == null)
            throw new ConflictException(
                    "Tournament frozen roster evidence unavailable; eligibility was not verified");
        return reader.roster(tournamentTeamId);
    }
}
