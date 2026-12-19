package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.constant.Permissions;
import com.sporthub.dto.response.AdminRankResponse;
import com.sporthub.exception.ResourceNotFoundException;
import com.sporthub.repository.AdminRankRepository;
import jakarta.persistence.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.*;
import org.springframework.test.util.ReflectionTestUtils;

class AdminRankServiceTest {
    AdminRankRepository repo = mock(AdminRankRepository.class);
    EntityManager em = mock(EntityManager.class);
    Query grant = mock(Query.class, RETURNS_SELF);
    AdminRankService service = new AdminRankService(repo);
    AdminRankResponse row =
            new AdminRankResponse(
                    11L,
                    7L,
                    "player",
                    "player@test.invalid",
                    "Player",
                    null,
                    2L,
                    "Tennis",
                    -351,
                    "IRON",
                    3,
                    1,
                    1,
                    1,
                    null,
                    null);

    @BeforeEach
    void setup() {
        ReflectionTestUtils.setField(service, "em", em);
        when(em.createNativeQuery(anyString())).thenReturn(grant);
        when(grant.getResultList()).thenReturn(List.of(1L));
    }

    @Test
    void searchFiltersPaginationSortAndNegativePersistedValues() {
        when(repo.search(eq("player%"), eq(2L), eq("IRON"), any()))
                .thenReturn(new PageImpl<>(List.of(row), PageRequest.of(0, 5), 6));
        var result = service.list(7, " Player ", 2L, "IRON", 0, 5);
        assertEquals(6, result.getTotalElements());
        assertSame(row, result.getContent().getFirst());
        var page = ArgumentCaptor.forClass(Pageable.class);
        verify(repo).search(eq("player%"), eq(2L), eq("IRON"), page.capture());
        assertEquals(5, page.getValue().getPageSize());
        assertEquals(
                Sort.by(Sort.Order.desc("ratingPoints"), Sort.Order.asc("id")),
                page.getValue().getSort());
        verify(grant).setParameter("code", Permissions.VIEW_USER_SPORT_RANKS);
        verify(grant).setParameter("actor", 7L);
        verify(grant).setMaxResults(1);
        assertEquals(-351, row.ratingPoints());
        assertEquals("IRON", row.rankTier());
        verify(em, never()).persist(any());
        verify(em, never()).merge(any());
        verify(em, never()).flush();
    }

    @Test
    void emptyListingNeverSynthesizesRankAndUnfilteredValuesStayNull() {
        when(repo.search(isNull(), isNull(), isNull(), any()))
                .thenReturn(Page.empty(PageRequest.of(0, 20)));
        assertTrue(service.list(7, "", null, null, 0, 20).isEmpty());
        verify(repo).search(isNull(), isNull(), isNull(), any());
        verifyNoMoreInteractions(repo);
    }

    @Test
    void escapedLiteralPrefixCannotTurnIntoWildcardScan() {
        service.list(7, "A%_!", null, null, 0, 20);
        verify(repo).search(eq("a!%!_!!%"), isNull(), isNull(), any());
    }

    @Test
    void detailReturnsOriginalPersistedDtoAndMissingIsNotZeroRank() {
        when(repo.detail(11)).thenReturn(Optional.of(row));
        assertSame(row, service.detail(7, 11));
        when(repo.detail(12)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> service.detail(7, 12));
    }

    @Test
    void removedGrantOrInactiveAccountDeniesBothReadsWithoutLoadingRanks() {
        when(grant.getResultList()).thenReturn(List.of());
        assertThrows(SecurityException.class, () -> service.list(7, "", null, null, 0, 20));
        assertThrows(SecurityException.class, () -> service.detail(7, 11));
        verifyNoInteractions(repo);
        var sql = ArgumentCaptor.forClass(String.class);
        verify(em, times(2)).createNativeQuery(sql.capture());
        assertTrue(sql.getValue().contains("BINARY u.status='ACTIVE'"));
        assertTrue(sql.getValue().contains("BINARY p.code=:code"));
        assertFalse(sql.getValue().contains("ADMIN"));
    }

    @Test
    void everyRequestRechecksGrantAndRevocationIsNotCached() {
        when(repo.detail(11)).thenReturn(Optional.of(row));
        when(grant.getResultList()).thenReturn(List.of(1L), List.of());
        assertSame(row, service.detail(7, 11));
        assertThrows(SecurityException.class, () -> service.detail(7, 11));
        verify(repo, times(1)).detail(11);
    }

    @Test
    void invalidActorNeverQueriesAndInvalidInputsNeverLoadRanks() {
        assertThrows(SecurityException.class, () -> service.detail(0, 11));
        verifyNoInteractions(em);
        assertThrows(IllegalArgumentException.class, () -> service.detail(7, -1));
        for (int[] p :
                List.of(
                        new int[] {-1, 20},
                        new int[] {10001, 20},
                        new int[] {0, 0},
                        new int[] {0, 51}))
            assertThrows(
                    IllegalArgumentException.class,
                    () -> service.list(7, "", null, null, p[0], p[1]));
        assertThrows(IllegalArgumentException.class, () -> service.list(7, "", 0L, null, 0, 20));
        assertThrows(
                IllegalArgumentException.class, () -> service.list(7, "", null, "gold", 0, 20));
        assertThrows(
                IllegalArgumentException.class,
                () -> service.list(7, "a".repeat(101), null, null, 0, 20));
        assertThrows(
                IllegalArgumentException.class, () -> service.list(7, "a\nb", null, null, 0, 20));
        verifyNoInteractions(repo);
    }

    @Test
    void serviceUsesReadOnlyTransactionWithoutMutationMethods() throws Exception {
        var tx =
                AdminRankService.class.getAnnotation(
                        org.springframework.transaction.annotation.Transactional.class);
        assertTrue(tx.readOnly());
        assertEquals(
                org.springframework.transaction.annotation.Isolation.READ_COMMITTED,
                tx.isolation());
        assertFalse(
                Arrays.stream(AdminRankRepository.class.getMethods())
                        .anyMatch(m -> Set.of("save", "delete", "flush").contains(m.getName())));
    }
}
