package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.sporthub.entity.*;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.*;
import jakarta.persistence.EntityManager;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.*;

class RankServiceTest {
    private final UserSportRankRepository ranks = mock(UserSportRankRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final SportRepository sports = mock(SportRepository.class);
    private final EntityManager em = mock(EntityManager.class);
    private final RankService service = new RankService(ranks, users, sports, em);
    private User user;
    private Sport sport;

    @BeforeEach
    void identities() {
        user = new User();
        user.setId(7L);
        user.setUsername("player");
        sport = new Sport();
        sport.setId(2L);
        sport.setName("Badminton");
        when(users.findByUsername("player")).thenReturn(Optional.of(user));
        when(users.findById(7L)).thenReturn(Optional.of(user));
        when(sports.findById(2L)).thenReturn(Optional.of(sport));
    }

    private UserSportRank rank(int rating) {
        var rank = new UserSportRank();
        rank.setId(12L);
        rank.setUser(user);
        rank.setSport(sport);
        rank.setRatingPoints(rating);
        rank.setRankTier(EloPolicy.tier(rating));
        rank.setUpdatedAt(LocalDateTime.of(2026, 11, 23, 8, 0));
        rank.setRankedMatches(10);
        rank.setWins(3);
        rank.setLosses(5);
        rank.setDraws(2);
        return rank;
    }

    private void noCreation() {
        verify(ranks, never()).save(any());
        verify(ranks, never()).saveAndFlush(any());
        verify(ranks, never()).findLockedByUserAndSport(anyLong(), anyLong());
        verify(users, never()).findLockedById(anyLong());
        verifyNoInteractions(em);
    }

    @Test
    void missingRankIsNotAnInventedZeroAndRepeatedGetsNeverCreate() {
        when(ranks.findByUser_IdAndSport_Id(7L, 2L)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> service.getMyRank("player", 2L));
        assertThrows(ResourceNotFoundException.class, () -> service.getRank(7L, 2L));
        noCreation();
    }

    @Test
    void persistedZeroRankHasIdentityTimestampAndLifetimeCounters() {
        when(ranks.findByUser_IdAndSport_Id(7L, 2L)).thenReturn(Optional.of(rank(0)));
        var result = service.getMyRank("player", 2L);
        assertEquals(12L, result.id());
        assertEquals(7L, result.userId());
        assertEquals(0, result.ratingPoints());
        assertEquals("IRON", result.rankTier());
        assertEquals(LocalDateTime.of(2026, 11, 23, 8, 0), result.updatedAt());
        assertEquals(10, result.rankedMatches());
        assertEquals(3, result.wins());
        assertEquals(5, result.losses());
        assertEquals(2, result.draws());
        noCreation();
    }

    @Test
    void negativeEloIsReturnedAsSignedIronWithoutMutatingRank() {
        var negative = rank(-351);
        when(ranks.findByUser_IdAndSport_Id(7L, 2L)).thenReturn(Optional.of(negative));
        var result = service.getRank(7L, 2L);
        assertEquals(-351, result.ratingPoints());
        assertEquals("IRON", result.rankTier());
        assertEquals(-351, negative.getRatingPoints());
        assertEquals(10, negative.getRankedMatches());
        noCreation();
    }

    @Test
    void userListsOnlyPersistedRanksAndAnEmptyListStaysEmpty() {
        when(ranks.findByUser_IdOrderBySport_IdAsc(7L))
                .thenReturn(List.of(), List.of(rank(0), rank(-1)));
        assertTrue(service.getMyRanks("player").isEmpty());
        var result = service.getUserRanks(7L);
        assertEquals(List.of(0, -1), result.stream().map(r -> r.ratingPoints()).toList());
        verify(ranks, times(2)).findByUser_IdOrderBySport_IdAsc(7L);
        noCreation();
    }

    @Test
    void leaderboardUsesRequestedPageAndStableSignedRatingThenUserSort() {
        var requestedPage = PageRequest.of(2, 25);
        when(ranks.findBySport_Id(eq(2L), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(rank(-16), rank(-351)), requestedPage, 52));
        var result = service.leaderboard(2L, 2, 25);
        var page = ArgumentCaptor.forClass(Pageable.class);
        verify(ranks).findBySport_Id(eq(2L), page.capture());
        assertEquals(2, page.getValue().getPageNumber());
        assertEquals(25, page.getValue().getPageSize());
        assertEquals(
                Sort.by(Sort.Order.desc("ratingPoints"), Sort.Order.asc("user.id")),
                page.getValue().getSort());
        assertEquals(52, result.getTotalElements());
        assertEquals(List.of(-16, -351), result.map(r -> r.ratingPoints()).getContent());
        noCreation();
    }

    @Test
    void leaderboardBoundsPageAndSizeWithoutWriting() {
        when(ranks.findBySport_Id(eq(2L), any(Pageable.class))).thenReturn(Page.empty());
        service.leaderboard(2L, -1, 1000);
        verify(ranks)
                .findBySport_Id(
                        2L,
                        PageRequest.of(
                                0,
                                100,
                                Sort.by(
                                        Sort.Order.desc("ratingPoints"),
                                        Sort.Order.asc("user.id"))));
        noCreation();
    }

    @Test
    void invalidIdsAndMissingIdentitiesDoNotCreateRanks() {
        assertThrows(IllegalArgumentException.class, () -> service.getRank(0L, 2L));
        assertThrows(IllegalArgumentException.class, () -> service.leaderboard(null, 0, 20));
        assertThrows(ResourceNotFoundException.class, () -> service.getMyRank("unknown", 2L));
        assertThrows(ResourceNotFoundException.class, () -> service.getRank(7L, 99L));
        assertThrows(ResourceNotFoundException.class, () -> service.getUserRanks(99L));
        noCreation();
    }
}
