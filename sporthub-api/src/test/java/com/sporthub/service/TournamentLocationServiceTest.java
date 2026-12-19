package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.entity.*;
import com.sporthub.exception.*;
import jakarta.persistence.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

class TournamentLocationServiceTest {
    EntityManager em = mock(EntityManager.class);
    org.springframework.jdbc.core.JdbcTemplate jdbc =
            mock(org.springframework.jdbc.core.JdbcTemplate.class);
    com.sporthub.config.TournamentSchemaVerifier schema =
            mock(com.sporthub.config.TournamentSchemaVerifier.class);
    ContractScope contracts = mock(ContractScope.class);
    TournamentLocationService service = new TournamentLocationService(jdbc, schema, contracts);
    Venue venue;
    Court court;

    @BeforeEach
    void setup() {
        when(jdbc.queryForList(contains("SELECT r.name"), eq(String.class), eq(9L)))
                .thenReturn(java.util.List.of("ADMIN"));
        when(jdbc.update(startsWith("INSERT"), any(Object[].class))).thenReturn(1);
        when(schema.version()).thenReturn(6);
        ReflectionTestUtils.setField(service, "em", em);
        venue = new Venue();
        venue.setId(41L);
        venue.setName("Real venue");
        var sport = new Sport();
        sport.setId(1L);
        court = new Court();
        court.setId(61L);
        court.setVenue(venue);
        court.setSport(sport);
        when(em.find(Venue.class, 41L, LockModeType.PESSIMISTIC_READ)).thenReturn(venue);
        when(em.find(Court.class, 61L, LockModeType.PESSIMISTIC_READ)).thenReturn(court);
    }

    @Test
    void actualActiveVenueIsResolvedAndLockedWithoutAnyCourtOrBookingWrite() {
        assertSame(
                venue,
                service.validateAndLock(1, new TournamentLocationService.Selection(41L, null)));
        verify(em).refresh(venue, LockModeType.PESSIMISTIC_READ);
        verify(em, never()).persist(any());
        assertTrue(service.capabilities(9).venueSupported());
        assertFalse(service.capabilities(9).defaultCourtSupported());
    }

    @Test
    void wrongVenueSportStatusAndMissingIdentityFailClosed() {
        court.setVenue(new Venue());
        assertThrows(
                ConflictException.class,
                () ->
                        service.validateAndLock(
                                1, new TournamentLocationService.Selection(41L, 61L)));
        court.setVenue(venue);
        assertThrows(
                ConflictException.class,
                () ->
                        service.validateAndLock(
                                2, new TournamentLocationService.Selection(41L, 61L)));
        court.setStatus("MAINTENANCE");
        assertThrows(
                ConflictException.class,
                () ->
                        service.validateAndLock(
                                1, new TournamentLocationService.Selection(41L, 61L)));
        venue.setStatus("INACTIVE");
        assertThrows(
                ConflictException.class,
                () ->
                        service.validateAndLock(
                                1, new TournamentLocationService.Selection(41L, null)));
        assertThrows(
                ResourceNotFoundException.class,
                () ->
                        service.validateAndLock(
                                1, new TournamentLocationService.Selection(99L, null)));
    }

    @Test
    void validCourtStillCannotBeReportedAsPersistedWithoutApprovedV7() {
        var error =
                assertThrows(
                        ResponseStatusException.class,
                        () ->
                                service.validateAndLock(
                                        1, new TournamentLocationService.Selection(41L, 61L)));
        assertEquals(503, error.getStatusCode().value());
        verify(em, never()).persist(any());
    }

    @Test
    void optionalClearAndInvalidLocationScopes() {
        assertNull(service.validateAndLock(1, new TournamentLocationService.Selection(null, null)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new TournamentLocationService.Selection(null, 61L));
        assertThrows(
                IllegalArgumentException.class,
                () -> new TournamentLocationService.Selection(-1L, null));
    }

    @Test
    void ownerAndStaffRequireVenueInTheirCurrentOwnershipScope() {
        var owner = new User();
        owner.setId(9L);
        venue.setOwner(owner);
        when(jdbc.queryForList(contains("SELECT r.name"), eq(String.class), eq(9L)))
                .thenReturn(java.util.List.of("OWNER"));
        assertTrue(service.capabilities(9).venueRequired());
        assertThrows(
                IllegalArgumentException.class, () -> service.requireVenueScope(9, null, null));
        assertDoesNotThrow(() -> service.requireVenueScope(9, null, venue));
        var otherOwner = new User();
        otherOwner.setId(42L);
        var otherVenue = new Venue();
        otherVenue.setId(42L);
        otherVenue.setOwner(otherOwner);
        assertThrows(
                ForbiddenException.class, () -> service.requireVenueScope(9, null, otherVenue));
        var existing = new Tournament();
        existing.setVenue(otherVenue);
        assertThrows(ForbiddenException.class, () -> service.requireVenueScope(9, existing, venue));

        when(jdbc.queryForList(contains("SELECT r.name"), eq(String.class), eq(10L)))
                .thenReturn(java.util.List.of("STAFF"));
        when(contracts.activeEmployers(10, true)).thenReturn(java.util.List.of(9L));
        assertDoesNotThrow(() -> service.requireVenueScope(10, null, venue));
        assertThrows(
                ForbiddenException.class, () -> service.requireVenueScope(10, null, otherVenue));
        when(contracts.activeEmployers(10, true)).thenReturn(java.util.List.of());
        assertThrows(ForbiddenException.class, () -> service.requireVenueScope(10, null, venue));
    }

    @Test
    void v7ValidatedCourtIsStoredAndReadFromDurableMappingInsideOwningTransaction() {
        when(schema.version()).thenReturn(7);
        when(em.isJoinedToTransaction()).thenReturn(true);
        var t = new Tournament();
        t.setId(7L);
        t.setVenue(venue);
        t.setSport(court.getSport());
        var selection = new TournamentLocationService.Selection(41L, 61L);
        assertSame(venue, service.validateAndLock(1, selection));
        assertTrue(service.capabilities(9).defaultCourtSupported());
        org.springframework.transaction.support.TransactionSynchronizationManager
                .setActualTransactionActive(true);
        try {
            service.beforeVenueChange(t);
            service.afterFlush(t, selection);
        } finally {
            org.springframework.transaction.support.TransactionSynchronizationManager.clear();
        }
        var order = inOrder(jdbc);
        order.verify(jdbc)
                .update("DELETE FROM tournament_default_courts WHERE tournament_id=?", 7L);
        order.verify(jdbc)
                .update(
                        "INSERT INTO tournament_default_courts(tournament_id,venue_id,sport_id,court_id) VALUES (?,?,?,?)",
                        7L,
                        41L,
                        1L,
                        61L);
        when(jdbc.queryForList(anyString(), eq(7L)))
                .thenReturn(
                        java.util.List.of(
                                java.util.Map.of(
                                        "court_id",
                                        61L,
                                        "name",
                                        "Saved court",
                                        "venue_id",
                                        41L,
                                        "sport_id",
                                        1L)));
        var read = service.describe(t);
        assertEquals(61L, read.defaultCourtId());
        assertEquals("Saved court", read.defaultCourtName());
        verify(em, never()).persist(any());
    }

    @Test
    void missingCourtAndNoOwningTransactionRejectBeforeMappingWrite() {
        when(schema.version()).thenReturn(7);
        assertThrows(
                ResourceNotFoundException.class,
                () ->
                        service.validateAndLock(
                                1, new TournamentLocationService.Selection(41L, 999L)));
        assertThrows(
                IllegalStateException.class, () -> service.beforeVenueChange(new Tournament()));
        verifyNoInteractions(jdbc);
    }

    @Test
    void clearingVenueDeletesMappingAndLegacyRowsNeedNoMapping() {
        when(schema.version()).thenReturn(7);
        when(em.isJoinedToTransaction()).thenReturn(true);
        var t = new Tournament();
        t.setId(7L);
        t.setSport(court.getSport());
        org.springframework.transaction.support.TransactionSynchronizationManager
                .setActualTransactionActive(true);
        try {
            service.beforeVenueChange(t);
            service.afterFlush(t, new TournamentLocationService.Selection(null, null));
        } finally {
            org.springframework.transaction.support.TransactionSynchronizationManager.clear();
        }
        verify(jdbc).update("DELETE FROM tournament_default_courts WHERE tournament_id=?", 7L);
        assertNull(service.describe(t).defaultCourtId());
        verify(jdbc, never()).update(startsWith("INSERT"), any(Object[].class));
    }

    @Test
    void h2MappingReplacementRollsBackOnFailureAndDoesNotPretendToProveMysqlJpaRollback()
            throws java.sql.SQLException {
        var ds = new org.h2.jdbcx.JdbcDataSource();
        ds.setURL("jdbc:h2:mem:location_" + java.util.UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        var actual = new org.springframework.jdbc.core.JdbcTemplate(ds);
        actual.execute(
                "CREATE TABLE tournament_default_courts(tournament_id BIGINT PRIMARY KEY,venue_id BIGINT,sport_id BIGINT,court_id BIGINT)");
        actual.update("INSERT INTO tournament_default_courts VALUES (7,41,1,61)");
        var tested = new TournamentLocationService(actual, schema, contracts);
        ReflectionTestUtils.setField(tested, "em", em);
        when(schema.version()).thenReturn(7);
        when(em.isJoinedToTransaction()).thenReturn(true);
        var t = new Tournament();
        t.setId(7L);
        t.setVenue(venue);
        t.setSport(court.getSport());
        var tx =
                new org.springframework.transaction.support.TransactionTemplate(
                        new org.springframework.jdbc.datasource.DataSourceTransactionManager(ds));
        assertThrows(
                IllegalStateException.class,
                () ->
                        tx.execute(
                                status -> {
                                    tested.beforeVenueChange(t);
                                    tested.afterFlush(
                                            t, new TournamentLocationService.Selection(41L, 62L));
                                    throw new IllegalStateException("audit failure fixture");
                                }));
        assertEquals(
                61L,
                actual.queryForObject(
                        "SELECT court_id FROM tournament_default_courts WHERE tournament_id=7",
                        Long.class));
        try (var connection = ds.getConnection();
                var statement = connection.createStatement()) {
            statement.execute("SHUTDOWN");
        }
    }

    @Test
    void zeroInsertAndOrphanMappingFailInsteadOfClaimingSuccess() {
        when(schema.version()).thenReturn(7);
        when(em.isJoinedToTransaction()).thenReturn(true);
        when(jdbc.update(startsWith("INSERT"), any(Object[].class))).thenReturn(0);
        var t = new Tournament();
        t.setId(7L);
        t.setVenue(venue);
        t.setSport(court.getSport());
        org.springframework.transaction.support.TransactionSynchronizationManager
                .setActualTransactionActive(true);
        try {
            assertThrows(
                    IllegalStateException.class,
                    () -> service.afterFlush(t, new TournamentLocationService.Selection(41L, 61L)));
        } finally {
            org.springframework.transaction.support.TransactionSynchronizationManager.clear();
        }
        var r = new java.util.HashMap<String, Object>();
        r.put("court_id", 61L);
        r.put("venue_id", 41L);
        r.put("sport_id", 1L);
        r.put("name", null);
        when(jdbc.queryForList(anyString(), eq(7L))).thenReturn(java.util.List.of(r));
        assertThrows(ConflictException.class, () -> service.describe(t));
    }
}
