package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import com.sporthub.exception.ConflictException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@JdbcTest @Import(JdbcTournamentRosterGateway.class)
class JdbcTournamentRosterGatewayTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired JdbcTournamentRosterGateway gateway;
    @Test void readsOnlyTournamentSnapshotNotCurrentTeamMembership() {
        jdbc.execute("create table if not exists tournament_team_members(tournament_team_id bigint, user_id bigint)");
        jdbc.update("insert into tournament_team_members values(1,11),(1,12),(2,21)");
        assertEquals(List.of(11L,12L), gateway.rosterUserIds(1L));
        assertEquals(List.of(), gateway.rosterUserIds(99L));
        jdbc.execute("drop table tournament_team_members");
    }
    @Test void missingDependencyFailsClosed() {
        jdbc.execute("drop table if exists tournament_team_members");
        assertThrows(ConflictException.class, () -> gateway.rosterUserIds(1L));
    }
}
