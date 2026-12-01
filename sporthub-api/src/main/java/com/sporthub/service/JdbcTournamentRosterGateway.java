package com.sporthub.service;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import com.sporthub.exception.ConflictException;

/** Fail-closed production adapter; only an approved same-unit V2 reader can resolve frozen evidence.
 * Normal runtime has no approved workflow bridge. Explicit V2 composition and schema approval
 * require separate approval before any query may certify eligibility. A table or flag alone
 * must never enable this adapter, nor may current membership/ownership substitute a snapshot.
 */
@Component @RequiredArgsConstructor
public class JdbcTournamentRosterGateway implements TournamentRosterGateway {
    // Keep the existing Spring constructor contract; deliberately never resolve a connection.
    private final JdbcTemplate jdbc;
    // Deferred provider avoids the Match / gateway / V2 readiness initialization cycle.
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.beans.factory.ObjectProvider<com.sporthubrank.persistence.WorkflowRosterReader> verifiedReaders;
    @Override public boolean requiresSeasonCoordinator() {
        return verifiedReaders!=null&&verifiedReaders.getIfAvailable()!=null;
    }
    @Override public List<Long> rosterUserIds(Long tournamentTeamId) {
        if (tournamentTeamId == null || tournamentTeamId <= 0)
            throw new IllegalArgumentException("Positive tournament registration entry ID required");
        var reader=verifiedReaders==null?null:verifiedReaders.getIfAvailable();
        if(reader==null)throw new ConflictException("Tournament frozen roster evidence unavailable; eligibility was not verified");
        return reader.roster(tournamentTeamId);
    }
}
