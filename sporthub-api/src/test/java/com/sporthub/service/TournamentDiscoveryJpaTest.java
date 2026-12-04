package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import com.sporthub.entity.*;
import com.sporthub.enums.UserStatus;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;

@DataJpaTest(
        properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.show-sql=false"},
        showSql = false)
@Import(TournamentDiscoveryService.class)
class TournamentDiscoveryJpaTest {
    @org.springframework.boot.test.mock.mockito.MockBean TournamentImageService images;
    @Autowired EntityManager em;
    @Autowired TournamentDiscoveryService reads;

    @Test
    void actualJpaReadUsesExistingTournamentRowsAndCountsRegistrationsWithoutRosterSchema() {

        em.createNativeQuery(
                        "CREATE TABLE tournament_management_state (tournament_id BIGINT PRIMARY KEY,four_team_mode VARCHAR(30),twelve_team_mode VARCHAR(30),has_final BOOLEAN,has_third_place BOOLEAN,tie_breaker VARCHAR(30))")
                .executeUpdate();
        var user = new User();
        user.setUsername("discovery-fixture");
        user.setEmail("discovery@example.invalid");
        user.setStatus(UserStatus.ACTIVE);
        em.persist(user);
        var sport = new Sport();
        sport.setName("Fixture sport");
        sport.setDefaultMatchDurationMinutes(37);
        em.persist(sport);
        var team = new Team();
        team.setName("Fixture team");
        team.setSport(sport);
        team.setOwnerUser(user);
        em.persist(team);
        var tournament = new Tournament();
        tournament.setName("Real % tournament");
        tournament.setSport(sport);
        tournament.setCreatedBy(user);
        tournament.setStartDate(LocalDate.of(2027, 1, 3));
        tournament.setEndDate(LocalDate.of(2027, 1, 4));
        tournament.setMaxTeams(3);
        em.persist(tournament);
        var entry = new TournamentTeam();
        entry.setTeam(team);
        entry.setTournament(tournament);
        entry.setRegistrationStatus("APPROVED");
        em.persist(entry);
        var pendingTeam = new Team();
        pendingTeam.setName("Pending team");
        pendingTeam.setSport(sport);
        pendingTeam.setOwnerUser(user);
        em.persist(pendingTeam);
        var pending = new TournamentTeam();
        pending.setTeam(pendingTeam);
        pending.setTournament(tournament);
        pending.setRegistrationStatus("PENDING");
        em.persist(pending);
        em.flush();
        em.clear();
        var list = reads.list(user.getId(), "%", 0, 20);
        assertEquals(1, list.totalElements());
        assertEquals(1, list.content().getFirst().registeredTeams());
        assertFalse(list.content().getFirst().registrationAvailable());
        assertEquals(tournament.getId().toString(), list.content().getFirst().id());
        assertEquals(list.content().getFirst(), reads.detail(user.getId(), tournament.getId()));
        assertEquals(0, reads.list(user.getId(), "nonexistent", 0, 20).totalElements());
        assertEquals(0, reads.list(user.getId(), "%", 1, 20).content().size());
    }
}
