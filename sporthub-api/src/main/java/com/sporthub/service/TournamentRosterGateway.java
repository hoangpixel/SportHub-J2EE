package com.sporthub.service;

import java.util.List;

/** Read-only roster contract owned by Dat. Never substitute current team_members. */
public interface TournamentRosterGateway {
    List<Long> rosterUserIds(Long tournamentTeamId);
    /** V2 roster provenance requires the actual coordinated Match transaction, never legacy writes. */
    default boolean requiresSeasonCoordinator() { return false; }
}
