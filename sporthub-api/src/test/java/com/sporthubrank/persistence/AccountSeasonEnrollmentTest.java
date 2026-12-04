package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.config.*;
import com.sporthub.domain.ranking.RankCreationPolicy.*;
import jakarta.persistence.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class AccountSeasonEnrollmentTest {
    EntityManager em;
    TypedQuery<UserSeasonEnrollmentEntity> query;
    AccountSeasonEnrollment participant;
    final Instant start = Instant.parse("2026-01-01T00:00:00Z"),
            now = Instant.parse("2026-11-29T00:00:00Z"),
            end = Instant.parse("2027-01-01T00:00:00Z");

    Season season() {
        return new Season(1, 2, SeasonStatus.ACTIVE, 2, start, end, start);
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() throws Exception {
        em = mock(EntityManager.class);
        when(em.isJoinedToTransaction()).thenReturn(true);
        when(em.isOpen()).thenReturn(true);
        when(em.getEntityManagerFactory()).thenReturn(mock(EntityManagerFactory.class));
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.bindResource(
                em.getEntityManagerFactory(),
                new org.springframework.orm.jpa.EntityManagerHolder(em));
        query = mock(TypedQuery.class, RETURNS_SELF);
        when(em.createQuery(startsWith("select e"), eq(UserSeasonEnrollmentEntity.class)))
                .thenReturn(query);
        when(query.getResultList()).thenReturn(List.of());
        var sources = new TreeMap<String, byte[]>();
        SeasonCompatibilityCandidate.baseline()
                .forEach((k, v) -> sources.put(k, v.getBytes(StandardCharsets.UTF_8)));
        for (String name : List.of(SeasonRegistrationCandidate.V8, SeasonRegistrationCandidate.V9))
            sources.put(
                    name,
                    Files.readAllBytes(
                            Path.of(
                                    "../docs/database/drafts/season-registration-v2/"
                                            + name.replace(".sql", ".READY-FOR-REVIEW.sql"))));
        participant = new AccountSeasonEnrollment(em, sources, Clock.fixed(now, ZoneOffset.UTC));
    }

    @AfterEach
    void cleanup() {
        TransactionSynchronizationManager.unbindResourceIfPossible(em.getEntityManagerFactory());
        TransactionSynchronizationManager.clearSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    void newRankGetsNewRankEnrollmentInSameUnit() {
        participant.complete(
                new Rank(11, 7, 2, 0, "IRON", 0, 0, 0, 0), true, Optional.of(season()));
        var value = org.mockito.ArgumentCaptor.forClass(UserSeasonEnrollmentEntity.class);
        verify(em).persist(value.capture());
        assertEquals(EnrollmentSource.NEW_RANK, value.getValue().getEnrollmentSource());
        assertEquals(11, value.getValue().getUserSportRankId());
        assertEquals(0, value.getValue().getInitialRating());
        assertEquals(now, value.getValue().getEnrolledAt());
        verify(em).flush();
        verify(em, never()).clear();
    }

    @Test
    void accountPlanDefersHistoryThatCannotReceiveNewRanksWithoutTreatingItAsNoHistory() {
        for (var status :
                List.of(
                        SeasonStatus.UPCOMING,
                        SeasonStatus.CLOSING,
                        SeasonStatus.CLOSED,
                        SeasonStatus.VOIDED)) {
            var s = new Season(1, 2, status, 3, start, end, start);
            var p = participant.accountPlan(Map.of(2L, List.of(s), 3L, List.of()));
            assertEquals(List.of(2L), p.deferred());
            assertFalse(p.admitted().containsKey(2L));
            assertEquals(Optional.empty(), p.admitted().get(3L));
        }
        var expired = new Season(1, 2, SeasonStatus.ACTIVE, 2, start, now, start);
        assertEquals(List.of(2L), participant.accountPlan(Map.of(2L, List.of(expired))).deferred());
        assertEquals(
                Optional.of(season()),
                participant.accountPlan(Map.of(2L, List.of(season()))).admitted().get(2L));
        var broken = new Season(1, 2, SeasonStatus.ACTIVE, 2, start, end, null);
        assertThrows(
                RuntimeException.class, () -> participant.accountPlan(Map.of(2L, List.of(broken))));
        assertThrows(
                RuntimeException.class,
                () -> participant.accountPlan(Map.of(2L, List.of(season(), season()))));
        verify(em, never()).persist(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void expiryIsReevaluatedAtAccountInitializationRatherThanUsingPreparedSeasonStatus() {
        var time = new java.util.concurrent.atomic.AtomicReference<>(now.minusSeconds(1));
        Clock moving =
                new Clock() {
                    public ZoneId getZone() {
                        return ZoneOffset.UTC;
                    }

                    public Clock withZone(ZoneId z) {
                        return this;
                    }

                    public Instant instant() {
                        return time.get();
                    }
                };
        var sources =
                (Map<String, byte[]>)
                        org.springframework.test.util.ReflectionTestUtils.getField(
                                participant, "sources");
        var p = new AccountSeasonEnrollment(em, sources, moving);
        var active = new Season(1, 2, SeasonStatus.ACTIVE, 2, start, now, start);
        var inventory = Map.of(2L, List.of(active));
        assertTrue(p.accountPlan(inventory).admitted().containsKey(2L));
        time.set(now);
        assertEquals(List.of(2L), p.accountPlan(inventory).deferred());
        verify(em, never()).persist(any());
    }

    @Test
    void activeButExpiredSeasonReturnsExactSafeContextWithoutEnrollmentWrite() {
        var expired = new Season(1, 2, SeasonStatus.ACTIVE, 2, start, now, start);
        var error =
                assertThrows(
                        com.sporthub.exception.ConflictException.class,
                        () ->
                                participant.complete(
                                        new Rank(11, 7, 2, 0, "IRON", 0, 0, 0, 0),
                                        true,
                                        Optional.of(expired)));
        assertTrue(error.getMessage().contains("reason=SEASON_ENDED"));
        assertTrue(error.getMessage().contains("sport=2, season=1"));
        assertTrue(error.getMessage().contains("now=" + now));
        assertTrue(error.getMessage().contains("end=" + now));
        verify(em, never()).persist(any());
        verify(em, never()).flush();
    }

    @Test
    void futureActivationReturnsSpecificReasonAndPreservesGuard() {
        var future = new Season(1, 2, SeasonStatus.ACTIVE, 2, start, end, now.plusSeconds(1));
        var error =
                assertThrows(
                        com.sporthub.exception.ConflictException.class,
                        () ->
                                participant.complete(
                                        new Rank(11, 7, 2, 0, "IRON", 0, 0, 0, 0),
                                        true,
                                        Optional.of(future)));
        assertTrue(error.getMessage().contains("reason=BEFORE_ACTIVATION"));
        verify(em, never()).persist(any());
    }

    @Test
    void existingNegativeRankAndBaselinePreserved() {
        var rank = new Rank(11, 7, 2, -351, "IRON", 10, 2, 7, 1);
        var baseline =
                new Enrollment(
                        1,
                        2,
                        7,
                        11,
                        2,
                        -351,
                        "IRON",
                        10,
                        2,
                        7,
                        1,
                        EnrollmentSource.LEGACY_CARRY_FORWARD,
                        start,
                        start);
        var row = UserSeasonEnrollmentEntity.from(baseline);
        when(query.getResultList()).thenReturn(List.of(row));
        participant.complete(rank, false, Optional.of(season()));
        assertEquals(baseline, row.snapshot());
        verify(em, never()).persist(any());
        verify(em, never()).merge(any());
    }

    @Test
    void missingExistingEnrollmentCannotBeRepaired() {
        assertThrows(
                com.sporthub.exception.ConflictException.class,
                () ->
                        participant.complete(
                                new Rank(11, 7, 2, 0, "IRON", 0, 0, 0, 0),
                                false,
                                Optional.of(season())));
        verify(em, never()).persist(any());
    }

    @Test
    void authoritativeNoSeasonDoesNotInventEnrollment() {
        participant.complete(new Rank(11, 7, 2, 0, "IRON", 0, 0, 0, 0), true, Optional.empty());
        verify(em, never()).createQuery(anyString(), eq(UserSeasonEnrollmentEntity.class));
        verify(em, never()).persist(any());
    }

    @Test
    void closedOrClosingSeasonCannotReceiveNewRankEnrollment() {
        for (var status : List.of(SeasonStatus.CLOSING, SeasonStatus.CLOSED, SeasonStatus.VOIDED)) {
            var inactive = new Season(1, 2, status, 3, start, end, start);
            assertThrows(
                    com.sporthub.exception.ConflictException.class,
                    () ->
                            participant.complete(
                                    new Rank(11, 7, 2, 0, "IRON", 0, 0, 0, 0),
                                    true,
                                    Optional.of(inactive)));
        }
        verify(em, never()).persist(any());
    }

    @Test
    void failedFlushPropagatesWithoutReceipt() {
        doThrow(new IllegalStateException("failure")).when(em).flush();
        assertThrows(
                IllegalStateException.class,
                () ->
                        participant.complete(
                                new Rank(11, 7, 2, 0, "IRON", 0, 0, 0, 0),
                                true,
                                Optional.of(season())));
        verify(em, never()).clear();
    }

    @Test
    @SuppressWarnings("unchecked")
    void approvedExtensionDelegatesExactTenVersionHistoryWithoutChangingRankWork()
            throws Exception {
        var sources =
                (Map<String, byte[]>)
                        org.springframework.test.util.ReflectionTestUtils.getField(
                                participant, "sources");
        var ready = mock(TournamentStartSchemaVerifier.Ready.class);
        Query history = mock(Query.class);
        when(em.createNativeQuery(startsWith("SELECT installed_rank"))).thenReturn(history);
        var rows = new ArrayList<Object[]>();
        int index = 0;
        for (var e : new TreeMap<>(sources).entrySet()) {
            index++;
            rows.add(
                    new Object[] {
                        index,
                        Integer.toString(index),
                        e.getKey(),
                        MembershipMigrationManifest.checksum(
                                e.getKey(), new String(e.getValue(), StandardCharsets.UTF_8)),
                        true,
                        "SQL"
                    });
        }
        rows.add(new Object[] {10, "10", TournamentStartSchemaVerifier.SCRIPT, 123, true, "SQL"});
        when(history.getResultList()).thenReturn(rows);
        when(em.getMetamodel()).thenReturn(mock(jakarta.persistence.metamodel.Metamodel.class));
        var extension =
                new AccountSeasonEnrollment(em, sources, Clock.fixed(now, ZoneOffset.UTC), ready);
        extension.verifyLineage(em);
        verify(ready)
                .verifyHistory(
                        eq(em),
                        argThat(
                                facts ->
                                        facts.size() == 10
                                                && facts.getLast()
                                                        .script()
                                                        .equals(
                                                                TournamentStartSchemaVerifier
                                                                        .SCRIPT)));
        verify(em, never()).persist(any());
    }
}
