package com.sporthub.registration;

import java.util.List;

public interface ApprovedTournamentRosterReader {
    List<RegistrationResponse> approvedForTournament(Long tournamentId);
}
