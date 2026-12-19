package com.sporthub.service;

import java.util.List;

public interface TournamentRosterGateway {
    List<Long> rosterUserIds(Long tournamentTeamId);

    default boolean requiresSeasonCoordinator() {
        return false;
    }
}
