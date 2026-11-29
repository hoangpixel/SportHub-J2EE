package com.sporthub.service;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import com.sporthub.exception.ConflictException;

/** Fail-closed placeholder for the existing production boundary, NOT a FROZEN verifier.
 * Approved V1-V9 have no roster capture evidence. V10/V11 and their registration writer
 * require separate approval before any query may certify eligibility. A table or flag alone
 * must never enable this adapter, nor may current membership/ownership substitute a snapshot.
 */
@Component @RequiredArgsConstructor
public class JdbcTournamentRosterGateway implements TournamentRosterGateway {
    // Keep the existing Spring constructor contract; deliberately never resolve a connection.
    private final JdbcTemplate jdbc;
    @Override public List<Long> rosterUserIds(Long tournamentTeamId) {
        if (tournamentTeamId == null || tournamentTeamId <= 0)
            throw new IllegalArgumentException("Positive tournament registration entry ID required");
        throw new ConflictException("Tournament frozen roster evidence unavailable; eligibility was not verified");
    }
}
