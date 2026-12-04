package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.sporthub.entity.*;
import com.sporthub.domain.tournament.TournamentPlanner.*;
import com.sporthub.service.TournamentManagementService.*;
import jakarta.persistence.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;

class TournamentFormatReadbackTest {
    TournamentManagementServiceTest fixture;
    TournamentDiscoveryService reads;
    long approved = 3;
    boolean managed = true;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        fixture = new TournamentManagementServiceTest();
        fixture.setup();
        reads = new TournamentDiscoveryService();
        ReflectionTestUtils.setField(reads, "em", fixture.em);
        when(fixture.em.find(eq(Tournament.class), eq(7L), any(LockModeType.class)))
                .thenAnswer(i -> fixture.persisted);
        var actor = new User();
        actor.setId(9L);
        actor.setStatus(com.sporthub.enums.UserStatus.ACTIVE);
        when(fixture.em.find(User.class, 9L)).thenReturn(actor);
        TypedQuery<Tournament> query = mock(TypedQuery.class, RETURNS_SELF);
        when(query.getResultList()).thenAnswer(i -> List.of(fixture.persisted));
        when(fixture.em.createQuery(startsWith("SELECT t FROM"), eq(Tournament.class)))
                .thenReturn(query);
        TypedQuery<Long> count = mock(TypedQuery.class, RETURNS_SELF);
        when(count.getSingleResult()).thenAnswer(i -> approved);
        when(fixture.em.createQuery(startsWith("SELECT COUNT(e)"), eq(Long.class)))
                .thenReturn(count);
        Query state = mock(Query.class, RETURNS_SELF);
        when(state.getResultList())
                .thenAnswer(
                        i ->
                                managed
                                        ? Collections.singletonList(
                                                new Object[] {
                                                    fixture.state.get("four_team_mode"),
                                                    fixture.state.get("twelve_team_mode"),
                                                    fixture.state.get("has_final"),
                                                    fixture.state.get("has_third_place"),
                                                    fixture.state.get("tie_breaker")
                                                })
                                        : List.of());
        when(fixture.em.createNativeQuery(startsWith("SELECT four_team_mode"))).thenReturn(state);
        when(fixture.jdbc.update(
                        startsWith("INSERT INTO tournament_management_state"), any(Object[].class)))
                .thenAnswer(
                        i -> {
                            fixture.state.put("four_team_mode", i.getArgument(2));
                            fixture.state.put("twelve_team_mode", i.getArgument(3));
                            fixture.state.put("has_final", i.getArgument(4));
                            fixture.state.put("has_third_place", i.getArgument(5));
                            fixture.state.put("tie_breaker", i.getArgument(6));
                            return 1;
                        });
        when(fixture.jdbc.update(
                        startsWith("UPDATE tournament_management_state"), any(Object[].class)))
                .thenAnswer(
                        i -> {
                            fixture.state.put("four_team_mode", i.getArgument(1));
                            fixture.state.put("twelve_team_mode", i.getArgument(2));
                            fixture.state.put("has_final", i.getArgument(3));
                            fixture.state.put("has_third_place", i.getArgument(4));
                            fixture.state.put("tie_breaker", i.getArgument(5));
                            fixture.state.put("version", 2L);
                            return 1;
                        });
    }

    Input input(int count, Options options) {
        var i = fixture.input();
        return new Input(
                i.name(),
                i.description(),
                i.sportId(),
                i.registrationStart(),
                i.registrationEnd(),
                i.startDate(),
                i.endDate(),
                count,
                i.bracketType(),
                options,
                false,
                1,
                5,
                5);
    }

    @Test
    void threeTeamsCreateReadUpdateReadKeepsStoredContractButDisplaysRoundRobin() {
        var created =
                fixture.service.create(
                        9, new Write(fixture.command(), null, input(3, fixture.options)));
        assertEquals("SINGLE_ELIMINATION", created.bracketType());
        var first = reads.detail(9, 7);
        assertEquals("ROUND_ROBIN", first.competitionFormat().atCapacity().kind());
        assertEquals(3, first.competitionFormat().withApprovedTeams().initialMatches());
        var changed =
                new Options(
                        FourTeams.RoundRobin,
                        TwelveTeams.ThreeGroups,
                        false,
                        false,
                        TieBreaker.GdFirst);
        fixture.service.update(
                9, 7, new Write("00000000-0000-4000-8000-000000000010", 1L, input(3, changed)));
        var second = reads.detail(9, 7);
        assertEquals("ROUND_ROBIN", second.competitionFormat().atCapacity().kind());
        assertEquals(TieBreaker.GdFirst, second.competitionFormat().options().tieBreaker());
        assertEquals("SINGLE_ELIMINATION", fixture.persisted.getBracketType());
        assertEquals(3, fixture.persisted.getMaxTeams());
    }

    @Test
    void actualApprovedCountIsDistinctFromConfiguredCapacityAndLegacyIsNotAdopted() {
        fixture.service.create(9, new Write(fixture.command(), null, input(8, fixture.options)));
        var value = reads.detail(9, 7).competitionFormat();
        assertEquals("GROUPS_THEN_KNOCKOUT", value.atCapacity().kind());
        assertEquals("ROUND_ROBIN", value.withApprovedTeams().kind());
        approved = 2;
        assertNull(reads.detail(9, 7).competitionFormat().withApprovedTeams());
        managed = false;
        assertNull(reads.detail(9, 7).competitionFormat());
        assertEquals("SINGLE_ELIMINATION", fixture.persisted.getBracketType());
    }
}
