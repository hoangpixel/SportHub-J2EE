package com.sporthub.service;

import com.sporthub.dto.request.MatchScheduleRequest;
import com.sporthub.entity.*;
import com.sporthub.exception.ConflictException;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.datasource.*;
import org.springframework.orm.jpa.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JpaMatchCourtBookingPolicyTest {
    EntityManager em;
    EntityManagerFactory emf;
    JpaTransactionManager manager;
    DataSource ds;
    JpaMatchCourtBookingPolicy policy;
    Match match;
    Object[] scope;
    List<Object[]> days, bookings, others;
    Object[] season;
    final LocalDateTime start = LocalDateTime.parse("2026-11-30T10:00:00");

    @BeforeEach
    void setup() {
        em = mock(EntityManager.class);
        emf = mock(EntityManagerFactory.class);
        ds = mock(DataSource.class);
        when(em.getEntityManagerFactory()).thenReturn(emf);
        when(emf.getProperties()).thenReturn(Map.of("hibernate.jdbc.time_zone", "UTC"));
        when(em.isOpen()).thenReturn(true);
        when(em.isJoinedToTransaction()).thenReturn(true);
        when(em.contains(any(Match.class))).thenReturn(true);
        var tx = mock(EntityTransaction.class);
        when(tx.isActive()).thenReturn(true);
        when(em.getTransaction()).thenReturn(tx);
        manager = new JpaTransactionManager();
        manager.setEntityManagerFactory(emf);
        manager.setDataSource(ds);
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.setCurrentTransactionIsolationLevel(2);
        var holder = new EntityManagerHolder(em);
        holder.setSynchronizedWithTransaction(true);
        TransactionSynchronizationManager.bindResource(emf, holder);
        TransactionSynchronizationManager.bindResource(
                ds,
                new ConnectionHolder(
                        new ConnectionHandle() {
                            public java.sql.Connection getConnection() {
                                throw new AssertionError("NO JDBC");
                            }

                            public void releaseConnection(java.sql.Connection c) {
                                throw new AssertionError("NO JDBC");
                            }
                        }));
        policy = new JpaMatchCourtBookingPolicy(em, manager);
        match = new Match();
        match.setId(10L);
        var t = new Tournament();
        t.setId(1L);
        match.setTournament(t);
        scope =
                new Object[] {
                    1L,
                    2L,
                    3L,
                    60,
                    5,
                    LocalDate.parse("2026-11-30"),
                    LocalDate.parse("2026-12-01"),
                    "ONGOING",
                    true,
                    2L,
                    3L,
                    "AVAILABLE",
                    "ACTIVE",
                    "08:00:00.000000",
                    "22:00:00.000000",
                    "ACTIVE"
                };
        days = new ArrayList<>();
        days.add(new Object[] {1, "08:00:00.000000", "22:00:00.000000", true, true});
        bookings = new ArrayList<>();
        others = new ArrayList<>();
        season =
                new Object[] {
                    2L, "ACTIVE", "2026-11-01 00:00:00.000000", "2026-12-02 00:00:00.000000"
                };
        when(em.createNativeQuery(anyString()))
                .thenAnswer(
                        i -> {
                            String sql = i.getArgument(0);
                            Query q = mock(Query.class, RETURNS_SELF);
                            when(q.getResultList())
                                    .thenAnswer(
                                            j -> {
                                                if (sql.startsWith("SELECT m.tournament_id"))
                                                    return Collections.singletonList(scope);
                                                if (sql.startsWith("SELECT day_of_week"))
                                                    return days;
                                                if (sql.startsWith("SELECT b.sport_id"))
                                                    return Collections.singletonList(season);
                                                if (sql.startsWith("SELECT d.booking_date"))
                                                    return bookings;
                                                if (sql.startsWith("SELECT m.id,")) return others;
                                                throw new AssertionError("Unexpected SQL");
                                            });
                            return q;
                        });
    }

    @AfterEach
    void cleanup() {
        TransactionSynchronizationManager.unbindResourceIfPossible(emf);
        TransactionSynchronizationManager.unbindResourceIfPossible(ds);
        TransactionSynchronizationManager.clear();
    }

    MatchScheduleRequest request() {
        return new MatchScheduleRequest(4L, start, start.plusHours(1));
    }

    void inspect() {
        policy.inspectPersisted(match, request());
    }

    void rejected(String reason) {
        assertEquals(reason, assertThrows(ConflictException.class, this::inspect).getMessage());
    }

    @Test
    void validPersistedFactsPassInspectionButNeverAuthorizeBooking() {
        assertDoesNotThrow(this::inspect);
        assertEquals(
                "COURT_BOOKING_ARBITRATION_NOT_VERIFIED",
                assertThrows(
                                ConflictException.class,
                                () -> policy.validateAndLock(match, request()))
                        .getMessage());
        verify(em.getTransaction()).setRollbackOnly();
        verify(em, never()).persist(any());
    }

    @Test
    void courtSportAndVenueMustMatchPersistedTournament() {
        scope[9] = 99L;
        rejected("COURT_SPORT_VENUE_MISMATCH");
        scope[9] = 2L;
        scope[10] = 99L;
        rejected("COURT_SPORT_VENUE_MISMATCH");
    }

    @Test
    void inactiveCourtVenueSportAndTournamentRejected() {
        for (int col : new int[] {11, 12, 15}) {
            Object old = scope[col];
            scope[col] = "INACTIVE";
            rejected("COURT_VENUE_SPORT_UNAVAILABLE");
            scope[col] = old;
        }
        scope[7] = "CANCELLED";
        rejected("TOURNAMENT_UNAVAILABLE");
    }

    @Test
    void venueAndCourtHoursIncludeRequiredRest() {
        scope[14] = "11:00:00";
        rejected("VENUE_HOURS_CONFLICT");
        scope[14] = "22:00:00";
        days.getFirst()[2] = "11:00:00";
        rejected("COURT_HOURS_CONFLICT");
    }

    @Test
    void missingDayAndBothAvailabilityFlagsFailClosed() {
        days.getFirst()[3] = false;
        rejected("COURT_DAY_UNAVAILABLE");
        days.getFirst()[3] = true;
        days.getFirst()[4] = false;
        rejected("COURT_DAY_UNAVAILABLE");
        days.clear();
        rejected("COURT_DAY_UNAVAILABLE");
    }

    @Test
    void durationUsesTournamentSnapshotNotCurrentSportDefault() {
        scope[3] = 61;
        rejected("MATCH_DURATION_MISMATCH");
        scope[3] = 60;
        scope[4] = -1;
        rejected("BREAK_CONFIGURATION_REQUIRED");
    }

    @Test
    void overlapsBookingIncludingCancelledOrUnknownStatus() {
        for (String status : List.of("CONFIRMED", "CANCELLED", "EXPIRED", "unknown")) {
            bookings.clear();
            bookings.add(
                    new Object[] {
                        start.toLocalDate(), "10:30:00", "11:30:00", status, start.toLocalDate()
                    });
            rejected("COURT_BOOKING_CONFLICT");
        }
    }

    @Test
    void endExclusiveBookingBoundaryRespectsPostMatchBreak() {
        bookings.add(
                new Object[] {
                    start.toLocalDate(), "11:05:00", "12:00:00", "CONFIRMED", start.toLocalDate()
                });
        assertDoesNotThrow(this::inspect);
        bookings.getFirst()[1] = "11:04:59.999999";
        rejected("COURT_BOOKING_CONFLICT");
    }

    @Test
    void otherMatchBreakAndCurrentMatchBreakAreBothChecked() {
        others.add(
                new Object[] {11L, "2026-11-30 09:00:00", "2026-11-30 10:00:00", 5, "COMPLETED"});
        rejected("COURT_MATCH_OR_BREAK_CONFLICT");
        others.getFirst()[2] = "2026-11-30 09:55:00";
        assertDoesNotThrow(this::inspect);
        others.getFirst()[1] = "2026-11-30 11:04:00";
        others.getFirst()[2] = "2026-11-30 12:00:00";
        rejected("COURT_MATCH_OR_BREAK_CONFLICT");
    }

    @Test
    void unknownOrCancelledMatchDoesNotSilentlyReleaseOccupiedTime() {
        others.add(
                new Object[] {11L, "2026-11-30 10:30:00", "2026-11-30 11:30:00", 5, "CANCELLED"});
        rejected("COURT_MATCH_OR_BREAK_CONFLICT");
        others.getFirst()[1] = null;
        rejected("OTHER_MATCH_SCHEDULE_UNKNOWN");
    }

    @Test
    void tournamentAndSeasonBoundariesRechecked() {
        scope[5] = LocalDate.parse("2026-12-01");
        rejected("OUTSIDE_TOURNAMENT_DATES");
        scope[5] = start.toLocalDate();
        season[3] = "2026-11-30 10:59:59.999999";
        rejected("SEASON_SCHEDULE_CONFLICT");
        season[3] = "2026-11-30 11:00:00";
        assertDoesNotThrow(this::inspect);
        season[1] = "CLOSED";
        rejected("SEASON_SCHEDULE_CONFLICT");
    }

    @Test
    void revokedBookingOrHoursEvidenceBeforeStartIsReadAgain() {
        inspect();
        bookings.add(
                new Object[] {
                    start.toLocalDate(), "10:00:00", "11:00:00", "CONFIRMED", start.toLocalDate()
                });
        rejected("COURT_BOOKING_CONFLICT");
        bookings.clear();
        days.getFirst()[4] = false;
        rejected("COURT_DAY_UNAVAILABLE");
    }

    @Test
    void courtDayRequiresExactlyOneRowWithBothAvailabilityFlags() {
        Object[] original = days.getFirst().clone();
        days.clear();
        rejected("COURT_DAY_UNAVAILABLE");
        days.add(original);
        original[3] = false;
        rejected("COURT_DAY_UNAVAILABLE");
        original[3] = true;
        original[4] = false;
        rejected("COURT_DAY_UNAVAILABLE");
        original[4] = true;
        assertDoesNotThrow(this::inspect);
        days.add(original.clone());
        rejected("COURT_DAY_UNAVAILABLE");
    }

    @Test
    void concurrentInsertionSimulationNeverMintsAvailability() {
        inspect();
        others.add(
                new Object[] {12L, "2026-11-30 10:00:00", "2026-11-30 11:00:00", 5, "SCHEDULED"});
        rejected("COURT_MATCH_OR_BREAK_CONFLICT");
        others.clear();
        assertThrows(ConflictException.class, () -> policy.validateAndLock(match, request()));
    }

    @Test
    void malformedRangePrecisionAndDetachedMatchRejected() {
        assertThrows(
                ConflictException.class,
                () -> policy.inspectPersisted(match, new MatchScheduleRequest(4L, start, start)));
        assertThrows(
                ConflictException.class,
                () ->
                        policy.inspectPersisted(
                                match,
                                new MatchScheduleRequest(
                                        4L, start.plusNanos(1), start.plusHours(1))));
        when(em.contains(match)).thenReturn(false);
        rejected("MANAGED_MATCH_REQUIRED");
    }

    @Test
    void transactionIdentityAndReadonlyAreNotOptional() {
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(true);
        assertThrows(IllegalStateException.class, this::inspect);
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);
        TransactionSynchronizationManager.unbindResource(emf);
        assertThrows(IllegalStateException.class, this::inspect);
        verify(em, never()).createNativeQuery(anyString());
    }

    @Test
    void noAutomaticBeanRegistrationOrLockInversion() {
        assertFalse(
                JpaMatchCourtBookingPolicy.class.isAnnotationPresent(
                        org.springframework.stereotype.Service.class));
        assertFalse(
                JpaMatchCourtBookingPolicy.class.isAnnotationPresent(
                        org.springframework.stereotype.Component.class));
        inspect();
        verify(em, never()).find(eq(Court.class), any(), any(LockModeType.class));
        verify(em, never()).flush();
    }

    @Test
    void demoUsesApprovedVietnamCalendarAndOwningGate() {
        var gate = mock(RankDemoCourtGate.class);
        policy = new JpaMatchCourtBookingPolicy(em, manager, gate);
        scope[13] = "17:00:00";
        scope[14] = "19:00:00";
        days.getFirst()[1] = "17:00:00";
        days.getFirst()[2] = "19:00:00";
        assertDoesNotThrow(() -> policy.validateAndLock(match, request()));
        verify(gate).match(match, 4L);
        days.getFirst()[2] = "18:04:59";
        rejected("COURT_HOURS_CONFLICT");
    }

    @Test
    void bookingHeaderDateCannotContradictDetail() {
        bookings.add(
                new Object[] {
                    start.toLocalDate(),
                    "13:00:00",
                    "14:00:00",
                    "CANCELLED",
                    start.toLocalDate().plusDays(1)
                });
        rejected("BOOKING_DATE_AUTHORITY_MISMATCH");
    }

    @Test
    void demoGateFailureCannotAuthorizeSchedule() {
        var gate = mock(RankDemoCourtGate.class);
        policy = new JpaMatchCourtBookingPolicy(em, manager, gate);
        doThrow(new IllegalStateException("LOCK_NOT_OWNED")).when(gate).match(match, 4L);
        assertThrows(IllegalStateException.class, () -> policy.validateAndLock(match, request()));
        verify(em.getTransaction()).setRollbackOnly();
    }
}
