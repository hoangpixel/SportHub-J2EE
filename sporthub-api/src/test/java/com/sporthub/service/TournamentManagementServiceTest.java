package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.domain.tournament.TournamentPlanner.*;
import com.sporthub.service.TournamentManagementService.*;
import com.sporthub.entity.*;
import com.sporthub.enums.SportStatus;
import com.sporthub.exception.ConflictException;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

class TournamentManagementServiceTest {
    EntityManager em = mock(EntityManager.class);
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    Query query = mock(Query.class);
    ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    com.sporthub.config.TournamentSchemaVerifier schema =
            mock(com.sporthub.config.TournamentSchemaVerifier.class);
    TournamentLocationService locations = mock(TournamentLocationService.class);
    TournamentManagementService service =
            new TournamentManagementService(jdbc, json, schema, locations);
    Options options =
            new Options(
                    FourTeams.Knockout, TwelveTeams.ThreeGroups, false, false, TieBreaker.H2hFirst);
    Sport sport;
    Tournament persisted;
    Map<String, Object> state;
    boolean permitted = true, active = true;
    long activity = 0;
    int duration = 37;

    Input input() {
        return new Input(
                "Cup",
                null,
                1,
                LocalDate.of(2027, 1, 1),
                LocalDate.of(2027, 1, 2),
                LocalDate.of(2027, 1, 3),
                LocalDate.of(2027, 1, 5),
                8,
                "SINGLE_ELIMINATION",
                options,
                false,
                1,
                5,
                5);
    }

    String command() {
        return "a8d5650d-a343-426d-b0af-af19e1a6bd1b";
    }

    Input limits(Integer minimum, Integer maximum) {
        var i = input();
        return new Input(
                i.name(),
                i.description(),
                i.sportId(),
                i.registrationStart(),
                i.registrationEnd(),
                i.startDate(),
                i.endDate(),
                i.maxTeams(),
                i.bracketType(),
                i.options(),
                i.ranked(),
                minimum,
                maximum,
                i.breakDurationMinutes());
    }

    Input ratingLimits(Integer minimum, Integer maximum) {
        var i = input();
        return new Input(
                i.name(),
                i.description(),
                i.sportId(),
                i.registrationStart(),
                i.registrationEnd(),
                i.startDate(),
                i.endDate(),
                i.maxTeams(),
                i.bracketType(),
                i.options(),
                true,
                i.minPlayersPerTeam(),
                i.maxPlayersPerTeam(),
                i.breakDurationMinutes(),
                null,
                minimum,
                maximum);
    }

    @Test
    void ratingLimitsPersistAndReturnWithoutChangingLegacyCommandShape() throws Exception {
        var result = service.create(9, new Write(command(), null, ratingLimits(100, 1500)));
        assertEquals(100, persisted.getMinRatingPoints());
        assertEquals(1500, persisted.getMaxRatingPoints());
        assertEquals(100, result.minRatingPoints());
        assertEquals(1500, result.maxRatingPoints());
        assertFalse(json.writeValueAsString(input()).contains("minRatingPoints"));
        assertFalse(json.writeValueAsString(input()).contains("maxRatingPoints"));
    }

    @Test
    void ratingLimitsRejectInvertedNegativeAndFractionalValues() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> ratingLimits(-1, 100));
        assertThrows(IllegalArgumentException.class, () -> ratingLimits(1500, 100));
        String encoded = json.writeValueAsString(ratingLimits(100, 1500));
        assertThrows(
                com.fasterxml.jackson.core.JsonProcessingException.class,
                () ->
                        json.readValue(
                                encoded.replace(
                                        "\"minRatingPoints\":100", "\"minRatingPoints\":100.5"),
                                Input.class));
    }

    @Test
    void rosterLimitsCreateAndUpdateMapExactColumnsAndPreserveNullDefaults() {
        var created = service.create(9, new Write(command(), null, limits(2, 4)));
        assertEquals(2, persisted.getMinPlayersPerTeam());
        assertEquals(4, created.maxPlayersPerTeam());
        existing();
        var updated = service.update(9, 7, new Write(command(), 1L, limits(3, 6)));
        assertEquals(3, persisted.getMinPlayersPerTeam());
        assertEquals(6, updated.maxPlayersPerTeam());
        existing();
        state.put("version", 1L);
        var legacy = service.update(9, 7, new Write(command(), 1L, limits(null, null)));
        assertNull(persisted.getMinPlayersPerTeam());
        assertNull(legacy.maxPlayersPerTeam());
    }

    @Test
    void rosterLimitsRejectInvalidEffectiveRangesAndChangedRetryPayload() throws Exception {
        for (var pair :
                List.of(
                        new int[] {0, 2},
                        new int[] {1, 101},
                        new int[] {101, 101},
                        new int[] {3, 2}))
            assertThrows(IllegalArgumentException.class, () -> limits(pair[0], pair[1]));
        assertDoesNotThrow(() -> limits(null, 2));
        assertDoesNotThrow(() -> limits(2, null));
        assertDoesNotThrow(() -> limits(null, null));
        var original = service.create(9, new Write(command(), null, limits(2, 4)));
        var receipt =
                mockingDetails(jdbc).getInvocations().stream()
                        .filter(
                                i ->
                                        i.getMethod().getName().equals("update")
                                                && ((String) i.getArgument(0))
                                                        .startsWith(
                                                                "INSERT INTO tournament_management_commands"))
                        .findFirst()
                        .orElseThrow();
        when(jdbc.queryForList(startsWith("SELECT fingerprint,receipt_json"), any(Object[].class)))
                .thenReturn(
                        List.of(
                                Map.of(
                                        "fingerprint",
                                        receipt.getArgument(5),
                                        "receipt_json",
                                        json.writeValueAsString(original))));
        assertEquals(original, service.create(9, new Write(command(), null, limits(2, 4))));
        assertThrows(
                ConflictException.class,
                () -> service.create(9, new Write(command(), null, limits(2, 5))));
        verify(em, times(1)).persist(any());
    }

    @Test
    void rosterLimitUpdateRejectsActivityAndStaleVersionBeforeChangingFields() {
        existing();
        persisted.setMinPlayersPerTeam(1);
        persisted.setMaxPlayersPerTeam(5);
        activity = 1;
        assertThrows(
                ConflictException.class,
                () -> service.update(9, 7, new Write(command(), 1L, limits(2, 4))));
        assertEquals(1, persisted.getMinPlayersPerTeam());
        assertEquals(5, persisted.getMaxPlayersPerTeam());
        activity = 0;
        assertThrows(
                ConflictException.class,
                () -> service.update(9, 7, new Write(command(), 2L, limits(2, 4))));
        verify(jdbc, never())
                .update(
                        startsWith("INSERT INTO tournament_management_commands"),
                        any(Object[].class));
    }

    @Test
    void workflowPendingRegistrationMakesViewReadOnlyAndRejectsLimitEditBeforeApply() {
        existing();
        persisted.setMinPlayersPerTeam(1);
        persisted.setMaxPlayersPerTeam(5);
        var binding = mock(com.sporthubrank.persistence.TournamentSeasonBinding.class);
        var locked = mock(com.sporthubrank.persistence.TournamentSeasonBinding.Locked.class);
        ReflectionTestUtils.setField(service, "workflowBinding", binding);
        when(binding.lock(sport)).thenReturn(locked);
        Query requests = mock(Query.class, RETURNS_SELF);
        when(requests.getSingleResult()).thenReturn(1L);
        when(em.createNativeQuery(contains("FROM tournament_registration_requests")))
                .thenReturn(requests);
        when(em.createNativeQuery(contains("FROM information_schema.tables"))).thenReturn(requests);
        assertFalse(service.detail(9, 7).editable());
        doThrow(new ConflictException("EXISTING_NOMINATION_REQUIRES_LIFECYCLE_REVIEW"))
                .when(locked)
                .validate(input().startDate(), input().endDate(), 7L);
        assertThrows(
                ConflictException.class,
                () -> service.update(9, 7, new Write(command(), 1L, limits(2, 4))));
        assertEquals(1, persisted.getMinPlayersPerTeam());
        assertEquals(5, persisted.getMaxPlayersPerTeam());
        verify(jdbc, never())
                .update(
                        startsWith("INSERT INTO tournament_management_commands"),
                        any(Object[].class));
    }

    @Test
    void installedWorkflowRequestsRemainProtectedEvenWhenCompositionIsOff() {
        existing();
        persisted.setMinPlayersPerTeam(1);
        persisted.setMaxPlayersPerTeam(5);
        Query requests = mock(Query.class, RETURNS_SELF);
        when(requests.getSingleResult()).thenReturn(1L);
        when(em.createNativeQuery(contains("FROM tournament_registration_requests")))
                .thenReturn(requests);
        when(em.createNativeQuery(contains("FROM information_schema.tables"))).thenReturn(requests);
        assertFalse(service.detail(9, 7).editable());
        assertThrows(
                ConflictException.class,
                () -> service.update(9, 7, new Write(command(), 1L, limits(2, 4))));
        assertEquals(1, persisted.getMinPlayersPerTeam());
        verify(jdbc, never())
                .update(
                        startsWith("INSERT INTO tournament_management_commands"),
                        any(Object[].class));
    }

    @BeforeEach
    void setup() {
        ReflectionTestUtils.setField(service, "em", em);
        sport = new Sport();
        sport.setId(1L);
        sport.setName("Configured sport");
        sport.setDefaultMatchDurationMinutes(duration);
        sport.setStatus(SportStatus.ACTIVE);
        state = new HashMap<>();
        state.put("version", 1L);
        state.put("four_team_mode", "Knockout");
        state.put("twelve_team_mode", "ThreeGroups");
        state.put("has_final", false);
        state.put("has_third_place", false);
        state.put("tie_breaker", "H2hFirst");
        when(em.find(eq(Sport.class), eq(1L), any(LockModeType.class))).thenReturn(sport);
        when(em.find(Sport.class, 1L)).thenReturn(sport);
        when(em.getReference(User.class, 9L)).thenReturn(new User());
        when(em.createNativeQuery(anyString()))
                .thenAnswer(
                        call -> {
                            String sql = call.getArgument(0);
                            Query q = mock(Query.class);
                            when(q.setParameter(anyString(), any())).thenReturn(q);
                            when(q.getResultList())
                                    .thenAnswer(
                                            x ->
                                                    sql.contains("FROM users")
                                                            ? (active ? List.of(9L) : List.of())
                                                            : (permitted
                                                                    ? List.of(1L)
                                                                    : List.of()));
                            when(q.getSingleResult())
                                    .thenAnswer(
                                            x ->
                                                    sql.contains("registration_status")
                                                            ? 0L
                                                            : activity);
                            return q;
                        });
        when(jdbc.queryForObject(anyString(), eq(Integer.class))).thenReturn(1);
        when(jdbc.queryForList(anyString())).thenReturn(List.of());
        when(jdbc.queryForList(anyString(), any(Object[].class)))
                .thenAnswer(
                        call -> {
                            String sql = call.getArgument(0);
                            return sql.contains("FROM tournament_management_state")
                                    ? List.of(new HashMap<>(state))
                                    : List.of();
                        });
        when(jdbc.update(anyString(), any(Object[].class)))
                .thenAnswer(
                        call -> {
                            if (((String) call.getArgument(0))
                                    .startsWith("UPDATE tournament_management_state"))
                                state.put("version", 2L);
                            return 1;
                        });
        doAnswer(
                        call -> {
                            persisted = call.getArgument(0);
                            persisted.setId(7L);
                            return null;
                        })
                .when(em)
                .persist(any(Tournament.class));
    }

    @Test
    void createsWithPersistedPermissionConfiguredDurationAndDurableCommand() {
        var result = service.create(9, new Write(command(), null, input()));
        assertEquals(37, result.matchDurationMinutes());
        assertEquals(1, result.version());
        assertEquals("UPCOMING", result.status());
        assertNotNull(persisted.getCreatedBy());
        assertFalse(persisted.getAutoGenerateBracket());
        assertNull(persisted.getVenue());
        verify(jdbc)
                .update(
                        startsWith("INSERT INTO tournament_management_commands"),
                        any(Object[].class));
        verify(em).flush();
    }

    @Test
    void differentSportDurationAndMissingInactiveDuration() {
        sport.setDefaultMatchDurationMinutes(22);
        assertEquals(
                22, service.create(9, new Write(command(), null, input())).matchDurationMinutes());
        sport.setDefaultMatchDurationMinutes(null);
        assertThrows(
                ConflictException.class,
                () -> service.create(9, new Write(command(), null, input())));
        sport.setDefaultMatchDurationMinutes(22);
        sport.setStatus(SportStatus.INACTIVE);
        assertThrows(
                ConflictException.class,
                () -> service.create(9, new Write(command(), null, input())));
    }

    @Test
    void currentPersistedUserAndPermissionAreRequired() {
        permitted = false;
        assertThrows(
                SecurityException.class,
                () -> service.create(9, new Write(command(), null, input())));
        permitted = true;
        active = false;
        assertThrows(
                SecurityException.class,
                () -> service.create(9, new Write(command(), null, input())));
        verify(em, never()).persist(any());
    }

    void existing() {
        persisted = new Tournament();
        persisted.setId(7L);
        persisted.setSport(sport);
        persisted.setName("Old");
        persisted.setMatchDurationMinutes(19);
        when(em.find(eq(Tournament.class), eq(7L), any(LockModeType.class))).thenReturn(persisted);
    }

    @Test
    void metadataEditPreservesOriginalDurationSnapshotAndRejectsStaleOrActivity() {
        existing();
        var result = service.update(9, 7, new Write(command(), 1L, input()));
        assertEquals(19, result.matchDurationMinutes());
        assertEquals(2, result.version());
        state.put("version", 1L);
        assertThrows(
                ConflictException.class,
                () -> service.update(9, 7, new Write(command(), 2L, input())));
        activity = 1;
        assertThrows(
                ConflictException.class,
                () -> service.update(9, 7, new Write(command(), 1L, input())));
    }

    @Test
    void cancellationPreservesHistoryWithRequiredReasonAndLifecycleCheck() {
        existing();
        state.put("cancellation_reason", "Owner request");
        assertEquals(
                "CANCELLED",
                service.cancel(9, 7, new Cancel(command(), 1, "Owner request")).status());
        verify(jdbc)
                .update(
                        startsWith("INSERT INTO tournament_management_commands"),
                        any(Object[].class));
        state.put("version", 1L);
        assertThrows(
                ConflictException.class,
                () -> service.cancel(9, 7, new Cancel(command(), 1, "Again")));
        assertThrows(IllegalArgumentException.class, () -> new Cancel(command(), 1, " "));
    }

    @Test
    void cancellationRejectsAnActorOutsideTheTournamentVenueBeforeWriting() {
        existing();
        doThrow(new com.sporthub.exception.ForbiddenException("TOURNAMENT_VENUE_FORBIDDEN"))
                .when(locations)
                .requireVenueScope(9, persisted);
        assertThrows(
                com.sporthub.exception.ForbiddenException.class,
                () -> service.cancel(9, 7, new Cancel(command(), 1, "Out of scope")));
        verify(em, never()).flush();
        verify(jdbc, never())
                .update(
                        startsWith("INSERT INTO tournament_management_commands"),
                        any(Object[].class));
    }

    @Test
    void exactReceiptReplayDoesNotPersistAgainButChangedPayloadConflicts() throws Exception {
        var original = service.create(9, new Write(command(), null, input()));
        var stored = json.writeValueAsString(original);
        when(jdbc.queryForList(startsWith("SELECT fingerprint,receipt_json"), any(Object[].class)))
                .thenAnswer(
                        call -> {
                            var inv =
                                    mockingDetails(jdbc).getInvocations().stream()
                                            .filter(
                                                    i ->
                                                            i.getMethod().getName().equals("update")
                                                                    && ((String) i.getArgument(0))
                                                                            .startsWith(
                                                                                    "INSERT INTO tournament_management_commands"))
                                            .findFirst()
                                            .orElseThrow();
                            return List.of(
                                    Map.of(
                                            "fingerprint",
                                            inv.getArgument(5),
                                            "receipt_json",
                                            stored));
                        });
        assertEquals(original, service.create(9, new Write(command(), null, input())));
        verify(em, times(1)).persist(any());
        assertThrows(
                ConflictException.class,
                () -> service.create(10, new Write(command(), null, input())));
    }

    @Test
    void missingV6FailsClosedAndAuditFailureDoesNotReturnReceipt() {
        doThrow(new IllegalStateException("V6 missing")).when(schema).verify();
        assertEquals(
                503,
                assertThrows(
                                ResponseStatusException.class,
                                () -> service.create(9, new Write(command(), null, input())))
                        .getStatusCode()
                        .value());
        verify(em, never()).persist(any());
        doNothing().when(schema).verify();
        doThrow(new org.springframework.dao.DataIntegrityViolationException("sensitive SQL"))
                .when(jdbc)
                .update(
                        startsWith("INSERT INTO tournament_management_commands"),
                        any(Object[].class));
        assertThrows(
                org.springframework.dao.DataIntegrityViolationException.class,
                () -> service.create(9, new Write(command(), null, input())));
    }

    @Test
    void previewUsesActualCountNotCapacityWithoutAnyWrites() {
        var result =
                service.preview(
                        9,
                        new PreviewRequest(
                                null,
                                1,
                                8,
                                LocalDate.of(2027, 1, 1),
                                LocalDate.of(2027, 1, 1),
                                5,
                                options,
                                List.of(
                                        new Entrant(1, 0, 0),
                                        new Entrant(2, 1, 1),
                                        new Entrant(3, 2, 2))));
        assertEquals(3, result.totalMatches());
        assertEquals(121, result.sequentialMinutes());
        assertEquals("HYPOTHETICAL", result.source());
        verify(jdbc, never()).update(anyString(), any(Object[].class));
        verify(em, never()).persist(any());
    }

    @Test
    void invalidDatesCapacityAndFormatsAreRejected() {
        var i = input();
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new Input(
                                "Cup",
                                null,
                                1,
                                i.startDate(),
                                i.registrationEnd(),
                                i.startDate(),
                                i.endDate(),
                                8,
                                i.bracketType(),
                                options,
                                false,
                                1,
                                5,
                                5));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new Input(
                                "Cup",
                                null,
                                1,
                                i.registrationStart(),
                                i.registrationEnd(),
                                i.startDate(),
                                i.endDate(),
                                13,
                                i.bracketType(),
                                options,
                                false,
                                1,
                                5,
                                5));
        assertThrows(IllegalArgumentException.class, () -> new Write("NOT-A-UUID", null, i));
    }

    @Test
    void springTransactionProxyDoesNotReturnBeforeCommitAndPropagatesCommitFailure() {
        var manager = mock(org.springframework.transaction.PlatformTransactionManager.class);
        var status = mock(org.springframework.transaction.TransactionStatus.class);
        when(manager.getTransaction(any())).thenReturn(status);
        var factory = new org.springframework.aop.framework.ProxyFactory(service);
        factory.addAdvice(
                new org.springframework.transaction.interceptor.TransactionInterceptor(
                        manager,
                        new org.springframework.transaction.annotation
                                .AnnotationTransactionAttributeSource()));
        var proxied = (TournamentManagementService) factory.getProxy();
        doThrow(new org.springframework.transaction.TransactionSystemException("commit failure"))
                .when(manager)
                .commit(status);
        assertThrows(
                org.springframework.transaction.TransactionSystemException.class,
                () -> proxied.create(9, new Write(command(), null, input())));
        verify(manager).commit(status);
    }

    @Test
    void previewUsesPersistedTournamentDurationSnapshotAndRejectsWrongSport() {
        existing();
        var entrants = List.of(new Entrant(1, 0, 0), new Entrant(2, 1, 1), new Entrant(3, 2, 2));
        var dates = LocalDate.of(2027, 1, 1);
        var request = new PreviewRequest(7L, 1, 8, dates, dates, 5, options, entrants);
        assertEquals(19, service.preview(9, request).matchDurationMinutes());
        sport.setId(2L);
        assertThrows(ConflictException.class, () -> service.preview(9, request));
    }

    @Test
    void persistedOptionsUseCapacityWithoutReinterpretingExactRetryHash() throws Exception {
        var base = input();
        var stale =
                new Options(
                        FourTeams.RoundRobin,
                        TwelveTeams.FourGroups,
                        true,
                        true,
                        TieBreaker.GdFirst);
        var request =
                new Input(
                        base.name(),
                        base.description(),
                        1,
                        base.registrationStart(),
                        base.registrationEnd(),
                        base.startDate(),
                        base.endDate(),
                        4,
                        base.bracketType(),
                        stale,
                        false,
                        1,
                        5,
                        5);
        when(jdbc.update(
                        startsWith("INSERT INTO tournament_management_state"), any(Object[].class)))
                .thenAnswer(
                        call -> {
                            state.put("four_team_mode", call.getArgument(2));
                            state.put("twelve_team_mode", call.getArgument(3));
                            state.put("has_final", call.getArgument(4));
                            state.put("has_third_place", call.getArgument(5));
                            state.put("tie_breaker", call.getArgument(6));
                            return 1;
                        });
        var result = service.create(9, new Write(command(), null, request));
        assertEquals(stale.forCapacity(4), result.options());
        var insert =
                mockingDetails(jdbc).getInvocations().stream()
                        .filter(
                                i ->
                                        i.getMethod().getName().equals("update")
                                                && ((String) i.getArgument(0))
                                                        .startsWith(
                                                                "INSERT INTO tournament_management_state"))
                        .findFirst()
                        .orElseThrow();
        assertEquals("RoundRobin", insert.getArgument(2));
        assertEquals("ThreeGroups", insert.getArgument(3));
        assertEquals(false, insert.getArgument(4));
        assertEquals(false, insert.getArgument(5));
        assertEquals("GdFirst", insert.getArgument(6));
        assertEquals(stale, request.options());
        var audit =
                mockingDetails(jdbc).getInvocations().stream()
                        .filter(
                                i ->
                                        i.getMethod().getName().equals("update")
                                                && ((String) i.getArgument(0))
                                                        .startsWith(
                                                                "INSERT INTO tournament_management_commands"))
                        .findFirst()
                        .orElseThrow();
        String originalFingerprint = audit.getArgument(5);
        String stored = json.writeValueAsString(result);
        when(jdbc.queryForList(startsWith("SELECT fingerprint,receipt_json"), any(Object[].class)))
                .thenReturn(
                        List.of(
                                Map.of(
                                        "fingerprint",
                                        originalFingerprint,
                                        "receipt_json",
                                        stored)));
        assertEquals(result, service.create(9, new Write(command(), null, request)));
        verify(em, times(1)).persist(any());
    }

    @Test
    void venueMetadataPersistsAndReturnsIdentityWhileLegacyPlayerFieldsAndDurationStayIntact()
            throws Exception {
        var base = input();
        var selection = new TournamentLocationService.Selection(41L, null);
        var venue = new Venue();
        venue.setId(41L);
        venue.setName("Actual venue");
        when(locations.validateAndLock(1, selection)).thenReturn(venue);
        when(locations.describe(any()))
                .thenAnswer(
                        call -> {
                            Tournament t = call.getArgument(0);
                            return new TournamentLocationService.Location(
                                    t.getVenue() == null ? null : t.getVenue().getId(),
                                    t.getVenue() == null ? null : t.getVenue().getName(),
                                    null,
                                    null,
                                    false);
                        });
        var request =
                new Input(
                        base.name(),
                        base.description(),
                        1,
                        base.registrationStart(),
                        base.registrationEnd(),
                        base.startDate(),
                        base.endDate(),
                        8,
                        base.bracketType(),
                        options,
                        false,
                        1,
                        5,
                        5,
                        selection);
        var result = service.create(9, new Write(command(), null, request));
        assertEquals(41, result.location().venueId());
        assertSame(venue, persisted.getVenue());
        assertEquals(37, result.matchDurationMinutes());
        assertEquals(1, result.minPlayersPerTeam());
        assertEquals(5, result.maxPlayersPerTeam());
        existing();
        persisted.setVenue(venue);
        state.put("version", 1L);
        var edited = service.update(9, 7, new Write(command(), 1L, base));
        assertSame(venue, persisted.getVenue());
        assertEquals(19, edited.matchDurationMinutes());
        assertEquals(1, edited.minPlayersPerTeam());
        assertEquals(5, edited.maxPlayersPerTeam());
        assertFalse(json.writeValueAsString(base).contains("location"));
        var legacy = json.valueToTree(result);
        ((com.fasterxml.jackson.databind.node.ObjectNode) legacy).remove("location");
        assertNull(json.treeToValue(legacy, View.class).location());
    }

    @Test
    void changedVenueValidatesThenDeletesBeforeParentFlushAndInsertsBeforeVersionAndAudit() {
        existing();
        var b = input();
        var selection = new TournamentLocationService.Selection(42L, 62L);
        var venue = new Venue();
        venue.setId(42L);
        when(locations.validateAndLock(1, selection)).thenReturn(venue);
        var i =
                new Input(
                        b.name(),
                        b.description(),
                        1,
                        b.registrationStart(),
                        b.registrationEnd(),
                        b.startDate(),
                        b.endDate(),
                        8,
                        b.bracketType(),
                        options,
                        false,
                        1,
                        5,
                        5,
                        selection);
        service.update(9, 7, new Write(command(), 1L, i));
        var ordered = inOrder(locations, em, jdbc);
        ordered.verify(locations).validateAndLock(1, selection);
        ordered.verify(locations).beforeVenueChange(persisted);
        ordered.verify(em).flush();
        ordered.verify(locations).afterFlush(persisted, selection);
        ordered.verify(jdbc)
                .update(startsWith("UPDATE tournament_management_state"), any(Object[].class));
        ordered.verify(jdbc)
                .update(
                        startsWith("INSERT INTO tournament_management_commands"),
                        any(Object[].class));
        assertSame(venue, persisted.getVenue());
    }

    @Test
    void competingMetadataVersionUpdateRejectsWithoutSuccessfulReceipt() {
        existing();
        when(jdbc.update(startsWith("UPDATE tournament_management_state"), any(Object[].class)))
                .thenReturn(0);
        assertThrows(
                ConflictException.class,
                () -> service.update(9, 7, new Write(command(), 1L, input())));
        verify(jdbc, never())
                .update(
                        startsWith("INSERT INTO tournament_management_commands"),
                        any(Object[].class));
    }

    @Test
    void mappingFailureNeverProducesReceiptAndExactRetryDoesNotReassignCourt() throws Exception {
        var b = input();
        var selection = new TournamentLocationService.Selection(41L, 61L);
        var venue = new Venue();
        venue.setId(41L);
        when(locations.validateAndLock(1, selection)).thenReturn(venue);
        var i =
                new Input(
                        b.name(),
                        b.description(),
                        1,
                        b.registrationStart(),
                        b.registrationEnd(),
                        b.startDate(),
                        b.endDate(),
                        8,
                        b.bracketType(),
                        options,
                        false,
                        1,
                        5,
                        5,
                        selection);
        doThrow(new org.springframework.dao.DataIntegrityViolationException("mapping failure"))
                .when(locations)
                .afterFlush(any(), eq(selection));
        assertThrows(
                org.springframework.dao.DataIntegrityViolationException.class,
                () -> service.create(9, new Write(command(), null, i)));
        verify(jdbc, never())
                .update(
                        startsWith("INSERT INTO tournament_management_commands"),
                        any(Object[].class));
        doNothing().when(locations).afterFlush(any(), eq(selection));
        clearInvocations(jdbc, locations, em);
        var result = service.create(9, new Write(command(), null, i));
        var audit =
                mockingDetails(jdbc).getInvocations().stream()
                        .filter(
                                x ->
                                        x.getMethod().getName().equals("update")
                                                && ((String) x.getArgument(0))
                                                        .startsWith(
                                                                "INSERT INTO tournament_management_commands"))
                        .findFirst()
                        .orElseThrow();
        String fingerprint = audit.getArgument(5);
        String stored = json.writeValueAsString(result);
        when(jdbc.queryForList(startsWith("SELECT fingerprint,receipt_json"), any(Object[].class)))
                .thenReturn(List.of(Map.of("fingerprint", fingerprint, "receipt_json", stored)));
        assertEquals(result, service.create(9, new Write(command(), null, i)));
        verify(locations, times(1)).afterFlush(any(), eq(selection));
    }

    @Test
    void twoConcurrentH2MetadataTransactionsHaveOneVersionWinnerAndOneConflict() throws Exception {
        var ds = new org.h2.jdbcx.JdbcDataSource();
        ds.setURL(
                "jdbc:h2:mem:tournament_race_"
                        + UUID.randomUUID()
                        + ";DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;LOCK_TIMEOUT=5000");
        var db = new JdbcTemplate(ds);
        db.execute(
                "CREATE TABLE tournament_management_state(tournament_id BIGINT PRIMARY KEY,version BIGINT,four_team_mode VARCHAR,twelve_team_mode VARCHAR,has_final BOOLEAN,has_third_place BOOLEAN,tie_breaker VARCHAR,cancellation_reason VARCHAR)");
        db.update(
                "INSERT INTO tournament_management_state VALUES (7,1,'Knockout','ThreeGroups',false,false,'H2hFirst',NULL)");
        db.execute(
                "CREATE TABLE tournament_management_commands(command_id VARCHAR PRIMARY KEY,tournament_id BIGINT,actor_user_id BIGINT,operation VARCHAR,fingerprint VARCHAR,expected_version BIGINT,resulting_version BIGINT,reason VARCHAR,occurred_at TIMESTAMP,receipt_json VARCHAR)");
        var tested = new TournamentManagementService(db, json, schema, locations);
        var session = mock(EntityManager.class);
        ReflectionTestUtils.setField(tested, "em", session);
        when(session.find(eq(Sport.class), eq(1L), any(LockModeType.class))).thenReturn(sport);
        when(session.find(eq(Tournament.class), eq(7L), any(LockModeType.class)))
                .thenAnswer(
                        x -> {
                            var t = new Tournament();
                            t.setId(7L);
                            t.setName("Cup");
                            t.setSport(sport);
                            t.setMatchDurationMinutes(37);
                            return t;
                        });
        when(session.createNativeQuery(anyString()))
                .thenAnswer(
                        x -> {
                            var q = mock(Query.class);
                            when(q.setParameter(anyString(), any())).thenReturn(q);
                            when(q.getResultList()).thenReturn(List.of(1L));
                            when(q.getSingleResult()).thenReturn(0L);
                            return q;
                        });
        var manager = new org.springframework.jdbc.datasource.DataSourceTransactionManager(ds);
        var ready = new java.util.concurrent.CountDownLatch(2);
        var go = new java.util.concurrent.CountDownLatch(1);
        var workers = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var tasks = new ArrayList<java.util.concurrent.Future<String>>();
            for (int i = 0; i < 2; i++)
                tasks.add(
                        workers.submit(
                                () -> {
                                    ready.countDown();
                                    if (!go.await(5, java.util.concurrent.TimeUnit.SECONDS))
                                        throw new IllegalStateException("barrier");
                                    try {
                                        new org.springframework.transaction.support
                                                        .TransactionTemplate(manager)
                                                .execute(
                                                        tx ->
                                                                tested.update(
                                                                        9,
                                                                        7,
                                                                        new Write(
                                                                                UUID.randomUUID()
                                                                                        .toString(),
                                                                                1L,
                                                                                input())));
                                        return "committed";
                                    } catch (ConflictException stale) {
                                        return "conflict";
                                    }
                                }));
            assertTrue(ready.await(5, java.util.concurrent.TimeUnit.SECONDS));
            go.countDown();
            var results = new ArrayList<String>();
            for (var task : tasks) results.add(task.get(10, java.util.concurrent.TimeUnit.SECONDS));
            Collections.sort(results);
            assertEquals(List.of("committed", "conflict"), results);
            assertEquals(
                    2L,
                    db.queryForObject(
                            "SELECT version FROM tournament_management_state WHERE tournament_id=7",
                            Long.class));
            assertEquals(
                    1,
                    db.queryForObject(
                            "SELECT COUNT(*) FROM tournament_management_commands", Integer.class));
        } finally {
            go.countDown();
            workers.shutdownNow();
            assertTrue(workers.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS));
            try (var connection = ds.getConnection();
                    var statement = connection.createStatement()) {
                statement.execute("SHUTDOWN");
            }
        }
    }
}
