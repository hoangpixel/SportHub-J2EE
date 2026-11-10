package com.sporthub.service;

import java.util.List;

/** Read-only roster contract owned by Dat. Never substitute current team_members. */
public interface TournamentRosterGateway {
    List<Long> rosterUserIds(Long tournamentTeamId);
}
