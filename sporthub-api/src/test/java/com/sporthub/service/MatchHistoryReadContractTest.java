package com.sporthub.service;
import com.sporthub.dto.projection.MatchHistoryProjection;
import com.sporthub.repository.*;
import com.sporthub.entity.User;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.*;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MatchHistoryReadContractTest {
    @Test void defaultRepositoryQueryRequiresOnlyOriginalSchemaColumns()throws Exception{
        var method=MatchParticipantRepository.class.getMethod("findMatchHistoryByUserId",Long.class,Long.class,String.class,Pageable.class);
        var query=method.getAnnotation(org.springframework.data.jpa.repository.Query.class);
        assertFalse(query.value().contains("rank_season_id"));assertFalse(query.value().contains("tournament_match_"));
        assertFalse(query.value().contains("DATE_FORMAT"));assertTrue(query.value().contains("mp.user_id = :userId"));
        assertTrue(query.countQuery().contains("mp.user_id = :userId"));
    }
    @Test void defaultHistoryNeverQueriesForwardTables(){
        var repo=mock(MatchParticipantRepository.class);var users=mock(UserRepository.class);var u=new User();u.setId(25L);
        when(users.findByUsername("player")).thenReturn(Optional.of(u));when(repo.findMatchHistoryByUserId(eq(25L),isNull(),isNull(),any())).thenReturn(Page.empty());
        var service=new MatchHistoryService(repo,users);assertTrue(service.getMyMatchHistory("player",0,10).isEmpty());
        verify(repo,never()).findV12MatchHistoryByUserId(any(),any(),any(),any());
    }
    @Test void forwardReadKeepsLiteralDatabaseTimeAndExplicitUnrankedNullRating(){
        var repo=mock(MatchParticipantRepository.class);var users=mock(UserRepository.class);var u=new User();u.setId(2L);
        when(users.findByUsername("player")).thenReturn(Optional.of(u));var row=mock(MatchHistoryProjection.class);
        when(row.getResult()).thenReturn("WIN");when(row.getMatchId()).thenReturn(1L);when(row.getRanked()).thenReturn(false);
        when(row.getRatingBefore()).thenReturn(null);when(row.getRatingChange()).thenReturn(null);when(row.getRatingAfter()).thenReturn(null);
        when(row.getPlayedAtText()).thenReturn("2026-12-01T08:11:18.442438");when(row.getSeasonId()).thenReturn(2L);
        when(repo.findV12MatchHistoryByUserId(eq(2L),isNull(),isNull(),any())).thenReturn(new PageImpl<>(List.of(row)));
        var service=new MatchHistoryService(repo,users);ReflectionTestUtils.setField(service,"forwardHistory",true);
        var actual=service.getMyMatchHistory("player",0,10).getContent().getFirst();assertEquals("2026-12-01T08:11:18.442438",actual.getPlayedAt().toString());
        assertFalse(actual.getRanked());assertNull(actual.getRatingChange());assertEquals(2L,actual.getSeasonId());
        verify(repo,never()).findMatchHistoryByUserId(any(),any(),any(),any());
    }
}
