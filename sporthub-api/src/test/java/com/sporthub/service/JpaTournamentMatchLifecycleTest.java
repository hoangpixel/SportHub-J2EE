package com.sporthub.service;
import java.time.*;
import java.util.*;
import com.sporthub.entity.*;
import com.sporthubrank.persistence.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
/** Commands/window/source identity are pure fixtures. No datasource/transaction opened. */
class JpaTournamentMatchLifecycleTest {
    final JpaTournamentResultStoreTest f=new JpaTournamentResultStoreTest();JpaTournamentMatchLifecycle writer;Match match;Instant at=Instant.parse("2026-11-30T10:00:00Z");
    static final String ID="00000000-0000-4000-8000-000000000005";
    @BeforeEach void setup(){f.setup();writer=new JpaTournamentMatchLifecycle(f.em,f.lifecycle,f.rosters,null);match=new Match();var t=new Tournament();t.setStartDate(LocalDate.of(2026,11,30));t.setEndDate(LocalDate.of(2026,12,1));match.setTournament(t);var season=mock(RankSeasonEntity.class);when(season.getStartAt()).thenReturn(at.minusSeconds(86400));when(season.getEndAt()).thenReturn(at.plusSeconds(86400));when(f.em.find(RankSeasonEntity.class,5L)).thenReturn(season);}
    JpaTournamentMatchLifecycle.Command schedule(){return new JpaTournamentMatchLifecycle.Command(ID,1,22L,at,at.plusSeconds(3600));}
    @Test void disabledSchemaStopsBeforeUsernameOrLifecycle(){clearInvocations(f.em);assertThrows(RuntimeException.class,()->writer.execute(99,4,9,schedule()));verifyNoInteractions(f.em);verify(f.lifecycle,never()).lifecycleCommand(any(),anyString(),anyBoolean(),any(),any());}
    @Test void canonicalUuidVersionMicrosecondAndRangeRejectInvalidInput(){assertThrows(IllegalArgumentException.class,()->JpaTournamentMatchLifecycle.Command.start("bad",1));assertThrows(IllegalArgumentException.class,()->JpaTournamentMatchLifecycle.Command.start(ID,Long.MAX_VALUE));assertThrows(IllegalArgumentException.class,()->new JpaTournamentMatchLifecycle.Command(ID,1,22L,at,at));assertThrows(IllegalArgumentException.class,()->new JpaTournamentMatchLifecycle.Command(ID,1,22L,at.plusNanos(1),at.plusSeconds(1)));assertThrows(IllegalArgumentException.class,()->new JpaTournamentMatchLifecycle.Command(ID,1,null,at,null));}
    @Test void scheduleIsExactUtcAndStartHasNoClientTimestamp(){assertEquals("2026-11-30T10:00:00.000000Z",JpaTournamentMatchLifecycle.utc(schedule().start()));assertNull(JpaTournamentMatchLifecycle.Command.start(ID,2).start());assertFalse(JpaTournamentMatchLifecycle.Command.start(ID,2).schedule());}
    @Test void validDatesAndSeasonWindowPass(){ReflectionTestUtils.invokeMethod(writer,"window",match,schedule(),at,5L);ReflectionTestUtils.invokeMethod(writer,"window",match,JpaTournamentMatchLifecycle.Command.start(ID,2),at,5L);}
    @Test void tournamentDateConflictRejects(){match.getTournament().setEndDate(LocalDate.of(2026,11,29));assertThrows(RuntimeException.class,()->ReflectionTestUtils.invokeMethod(writer,"window",match,schedule(),at,5L));}
    @Test void seasonWindowConflictAndMissingSeasonReject(){var c=new JpaTournamentMatchLifecycle.Command(ID,1,22L,at,at.plusSeconds(90000));assertThrows(RuntimeException.class,()->ReflectionTestUtils.invokeMethod(writer,"window",match,c,at,5L));when(f.em.find(RankSeasonEntity.class,5L)).thenReturn(null);assertThrows(RuntimeException.class,()->ReflectionTestUtils.invokeMethod(writer,"window",match,schedule(),at,5L));}
    @Test void noRuntimeBeanOrSyntheticReceiptFactoryIsRegistered(){assertFalse(JpaTournamentMatchLifecycle.class.isAnnotationPresent(org.springframework.stereotype.Component.class));assertFalse(JpaTournamentMatchLifecycle.class.isAnnotationPresent(org.springframework.context.annotation.Configuration.class));assertTrue(JpaTournamentMatchLifecycle.Command.start(ID,2).commandId().equals(ID));}

    @Test void canonicalScheduleMatchesFixedVectorAndLedgerReader()throws Exception{
        var receipt=new TournamentStartWriter.Result(TournamentStartWriter.PROTOCOL,JpaTournamentResultStoreTest.START,"4","2","B".repeat(64),JpaTournamentResultStoreTest.GEN,at.minusSeconds(30),null,List.of(),List.of(),List.of(),List.of(),List.of(),List.of());
        var proof=new JpaTournamentResultStore.StartProof(receipt,null,new JpaTournamentResultStore.Row(Map.of()));var state=new JpaTournamentResultStore.Row(Map.of("fixture_number",1L,"sport_id",2L,"season_id",5L));var a=new TournamentTeam();a.setId(901L);var b=new TournamentTeam();b.setId(902L);match.setTeam1TournamentTeam(a);match.setTeam2TournamentTeam(b);
        String canonical=ReflectionTestUtils.invokeMethod(writer,"canonical",schedule(),99L,4L,9L,proof,state,match);assertEquals("2A58A2863E11448AFB30A0442B7434ECE7C7F1A54B710D06F0397A9DA1E019C2",com.sporthub.domain.tournament.TournamentMatchResultCommand.digest(canonical));
        var values=new HashMap<String,Object>();values.put("operation","SCHEDULE");values.put("command_id",ID);values.put("actor_user_id",99L);values.put("tournament_id",4L);values.put("match_id",9L);values.put("fixture_number",1L);values.put("sport_id",2L);values.put("season_id",5L);values.put("start_command_id",JpaTournamentResultStoreTest.START);values.put("generation_fingerprint",JpaTournamentResultStoreTest.GEN);values.put("expected_version",1L);values.put("team1_entry_id",901L);values.put("team2_entry_id",902L);values.put("court_id",22L);values.put("scheduled_start_at",LocalDateTime.ofInstant(at,ZoneOffset.UTC));values.put("scheduled_end_at",LocalDateTime.ofInstant(at.plusSeconds(3600),ZoneOffset.UTC));
        assertEquals(com.sporthub.domain.tournament.TournamentMatchResultCommand.digest(canonical),f.store.commandFingerprint(new JpaTournamentResultStore.Row(values)));
        values.put("operation","START");values.put("court_id",null);values.put("scheduled_start_at",null);values.put("scheduled_end_at",null);var start=JpaTournamentMatchLifecycle.Command.start(ID,1);String intent=ReflectionTestUtils.invokeMethod(writer,"canonical",start,99L,4L,9L,proof,state,match);assertEquals(com.sporthub.domain.tournament.TournamentMatchResultCommand.digest(intent),f.store.commandFingerprint(new JpaTournamentResultStore.Row(values)));
    }
}
