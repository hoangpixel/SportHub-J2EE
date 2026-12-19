package com.sporthub.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.constant.Permissions;
import com.sporthub.dto.request.CatalogStatusRequest;
import com.sporthub.dto.request.ReserveCourtRequest;
import com.sporthub.dto.request.VenueFacilitiesRequest;
import com.sporthub.entity.*;
import com.sporthub.enums.UserStatus;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.repository.CourtRepository;
import com.sporthub.repository.VenueStaffAssignmentRepository;
import com.sporthub.security.AuthHelper;
import com.sporthub.service.CourtBookingService;
import com.sporthub.exception.GlobalExceptionHandler;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import org.springframework.http.MediaType;

@DataJpaTest(
        showSql = false,
        properties = {
            "spring.datasource.url=${STAFF_TEST_DB_URL:jdbc:h2:mem:staff_operations;DB_CLOSE_DELAY=-1}",
            "spring.datasource.username=${STAFF_TEST_DB_USERNAME:sa}",
            "spring.datasource.password=${STAFF_TEST_DB_PASSWORD:}",
            "spring.datasource.driver-class-name=${STAFF_TEST_DB_DRIVER:org.h2.Driver}",
            "spring.jpa.database-platform=${STAFF_TEST_DB_DIALECT:org.hibernate.dialect.H2Dialect}",
            "spring.jpa.hibernate.ddl-auto=${STAFF_TEST_DB_DDL:create-only}",
            "spring.jpa.properties.hibernate.hbm2ddl.halt_on_error=true"
        })
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
    VenueStaffController.class,
    CourtOperationsController.class,
    AuthHelper.class,
    com.sporthub.service.ContractScope.class,
    com.sporthub.service.VenueService.class,
    com.sporthub.service.TournamentLocationService.class,
    VenueStaffOperationsTest.MethodSecurity.class
})
class VenueStaffOperationsTest {
    @TestConfiguration
    @EnableMethodSecurity
    static class MethodSecurity {}

    @Autowired private EntityManager entityManager;
    @Autowired private VenueStaffController staffController;
    @Autowired private CourtOperationsController operationsController;
    @MockBean private CourtBookingService bookingService;
    @Autowired private VenueStaffAssignmentRepository assignments;
    @Autowired private CourtRepository courts;
    @Autowired private com.sporthub.service.ContractScope contractScope;
    @Autowired private com.sporthub.service.TournamentLocationService tournamentLocations;
    @MockBean private com.sporthub.config.TournamentSchemaVerifier tournamentSchema;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;

    private User owner;
    private User staff;
    private User otherOwner;
    private User admin;
    private Venue venue;
    private Venue otherVenue;
    private Court court;
    private Authentication authentication;

    @org.springframework.test.context.transaction.BeforeTransaction
    void createContractProjectionTables() throws java.sql.SQLException {
        try (var connection = jdbc.getDataSource().getConnection()) {
            if (!"H2".equals(connection.getMetaData().getDatabaseProductName())) return;
        }
        jdbc.execute(
                """
            CREATE TABLE IF NOT EXISTS owner_platform_contracts(id BIGINT PRIMARY KEY,owner_user_id BIGINT,
                status VARCHAR(24),term_start_at TIMESTAMP,term_end_at TIMESTAMP)
            """);
        jdbc.execute(
                """
            CREATE TABLE IF NOT EXISTS platform_invoices(id BIGINT PRIMARY KEY,contract_id BIGINT,
                status VARCHAR(20),period_start_at TIMESTAMP,period_end_at TIMESTAMP)
            """);
        jdbc.execute("CREATE TABLE IF NOT EXISTS platform_payments(invoice_id BIGINT PRIMARY KEY)");
        jdbc.execute(
                """
            CREATE TABLE IF NOT EXISTS owner_staff_contracts(id BIGINT PRIMARY KEY,owner_user_id BIGINT,
                staff_user_id BIGINT,status VARCHAR(20),start_at TIMESTAMP,end_at TIMESTAMP,staff_signed_at TIMESTAMP)
            """);
    }

    @BeforeEach
    void setUp() {
        owner = user("owner", "OWNER");
        staff = user("staff", "STAFF");
        otherOwner = user("other-owner", "OWNER");
        admin = user("admin", "ADMIN");
        venue = venue(owner, "Venue A");
        otherVenue = venue(otherOwner, "Venue B");
        Sport sport = new Sport();
        sport.setName("Badminton");
        sport.setDefaultMatchDurationMinutes(60);
        entityManager.persist(sport);
        court = court(venue, sport, "Court A");
        court(otherVenue, sport, "Court B");
        entityManager.flush();
        var start = java.time.LocalDateTime.now(java.time.ZoneOffset.UTC).minusDays(1);
        var end = start.plusDays(2);
        jdbc.update(
                "INSERT INTO owner_platform_contracts(id,owner_user_id,status,term_start_at,term_end_at) VALUES (1,?,'ACTIVE',?,?)",
                owner.getId(),
                start,
                end);
        jdbc.update(
                "INSERT INTO platform_invoices(id,contract_id,status,period_start_at,period_end_at) VALUES (1,1,'PAID',?,?)",
                start,
                end);
        jdbc.update("INSERT INTO platform_payments(invoice_id) VALUES (1)");
        jdbc.update(
                "INSERT INTO owner_staff_contracts(id,owner_user_id,staff_user_id,status,start_at,end_at,staff_signed_at) VALUES (1,?,?,'ACTIVE',?,?,?)",
                owner.getId(),
                staff.getId(),
                start,
                end,
                start);
        authenticate(
                owner,
                Permissions.UPDATE_OWN_VENUE,
                Permissions.VIEW_COURTS,
                Permissions.OPERATE_COURTS);
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void assignmentPersistsAndRepeatPutIsIdempotent() {
        assertEquals(
                204,
                staffController
                        .assign(venue.getId(), staff.getId(), authentication)
                        .getStatusCode()
                        .value());
        entityManager.flush();
        entityManager.clear();
        VenueStaffAssignment assigned = assignment();
        LocalDateTime assignedAt = assigned.getAssignedAt();
        assertTrue(assigned.isActive());
        staffController.assign(venue.getId(), staff.getId(), authentication);
        entityManager.flush();
        assertEquals(1, assignments.count());
        assertEquals(assignedAt, assignment().getAssignedAt());
        assertTrue(
                staffController.listAssignments(venue.getId(), authentication).get(0).canOperate());
    }

    @Test
    void revokeRetainsHistoryAndReassignReactivates() {
        staffController.assign(venue.getId(), staff.getId(), authentication);
        staffController.revoke(venue.getId(), staff.getId(), authentication);
        assertFalse(assignment().isActive());
        assertNotNull(assignment().getRevokedAt());
        assertFalse(
                staffController.listAssignments(venue.getId(), authentication).get(0).canOperate());
        staffController.assign(venue.getId(), staff.getId(), authentication);
        assertTrue(assignment().isActive());
        assertNull(assignment().getRevokedAt());
        assertEquals(1, assignments.count());

        staffController.revoke(venue.getId(), staff.getId(), authentication);
        jdbc.update(
                "UPDATE owner_staff_contracts SET end_at=? WHERE id=1",
                LocalDateTime.now(java.time.ZoneOffset.UTC).minusHours(1));
        assertTrue(staffController.listAssignments(venue.getId(), authentication).isEmpty());
        assertEquals(1, assignments.count());
    }

    @Test
    void ownerCannotReadAssignOrRevokeAnotherVenue() {
        assertThrows(
                ForbiddenException.class,
                () -> staffController.listAssignments(otherVenue.getId(), authentication));
        assertThrows(
                ForbiddenException.class,
                () -> staffController.assign(otherVenue.getId(), staff.getId(), authentication));
        assertThrows(
                ForbiddenException.class,
                () -> staffController.revoke(otherVenue.getId(), staff.getId(), authentication));
        assertEquals(0, assignments.count());
    }

    @Test
    void assignmentRejectsInactiveVenueAndNonStaffOrInactiveUser() {
        assertThrows(
                IllegalArgumentException.class,
                () -> staffController.assign(venue.getId(), owner.getId(), authentication));
        staff.setStatus(UserStatus.INACTIVE);
        assertThrows(
                IllegalArgumentException.class,
                () -> staffController.assign(venue.getId(), staff.getId(), authentication));
        venue.setStatus("INACTIVE");
        assertThrows(
                ConflictException.class,
                () -> staffController.assign(venue.getId(), staff.getId(), authentication));
        assertEquals(0, assignments.count());
    }

    @Test
    void staffPickerRequiresCurrentSignedContractWithVenueOwnerEvenForAdmin() {
        assertEquals(
                1, staffController.findPeople("STAFF", "", venue.getId(), authentication).size());
        assertThrows(
                ForbiddenException.class,
                () -> staffController.findPeople("STAFF", "", otherVenue.getId(), authentication));
        jdbc.update(
                "UPDATE owner_staff_contracts SET owner_user_id=? WHERE id=1", otherOwner.getId());
        assertTrue(
                staffController.findPeople("STAFF", "", venue.getId(), authentication).isEmpty());
        authenticate(admin, Permissions.UPDATE_OWN_VENUE);
        assertTrue(
                staffController.findPeople("STAFF", "", venue.getId(), authentication).isEmpty());
        assertEquals(
                1,
                staffController.findPeople("STAFF", "", otherVenue.getId(), authentication).size());
        assertThrows(
                IllegalArgumentException.class,
                () -> staffController.findPeople("STAFF", "", null, authentication));
        jdbc.update("UPDATE owner_staff_contracts SET status='OFFERED' WHERE id=1");
        assertTrue(
                staffController
                        .findPeople("STAFF", "", otherVenue.getId(), authentication)
                        .isEmpty());
        jdbc.update(
                "UPDATE owner_staff_contracts SET status='ACTIVE',staff_signed_at=NULL WHERE id=1");
        assertTrue(
                staffController
                        .findPeople("STAFF", "", otherVenue.getId(), authentication)
                        .isEmpty());
        jdbc.update(
                "UPDATE owner_staff_contracts SET staff_signed_at=?,end_at=? WHERE id=1",
                LocalDateTime.now().minusDays(3),
                LocalDateTime.now().minusDays(1));
        assertTrue(
                staffController
                        .findPeople("STAFF", "", otherVenue.getId(), authentication)
                        .isEmpty());
    }

    @Test
    void searchIncludesStaffWithoutProfileAndRestrictsOwnerSearch() {
        var people = staffController.findPeople("STAFF", "sta", null, authentication);
        assertEquals(1, people.size());
        assertEquals(staff.getId(), people.get(0).id());
        assertNull(people.get(0).fullName());
        assertThrows(
                ForbiddenException.class,
                () -> staffController.findPeople("OWNER", "", null, authentication));
        assertThrows(
                IllegalArgumentException.class,
                () -> staffController.findPeople("ADMIN", "", null, authentication));
        authenticate(admin, Permissions.UPDATE_OWN_VENUE);
        assertEquals(2, staffController.findPeople("OWNER", "", null, authentication).size());
    }

    @Test
    void staffSeesOnlyAssignedVenuesAndRevocationRemovesAccess() {
        staffController.assign(venue.getId(), staff.getId(), authentication);
        authenticate(
                staff,
                "ROLE_STAFF",
                Permissions.VIEW_VENUES,
                Permissions.VIEW_COURTS,
                Permissions.OPERATE_COURTS);
        assertEquals(
                List.of(venue.getId()),
                staffController.assignedVenues(authentication).stream()
                        .map(item -> item.id())
                        .toList());
        assertEquals(
                List.of(venue.getId()),
                staffController
                        .managedVenues("", "ACTIVE", null, 0, 12)
                        .map(item -> item.getId())
                        .getContent());
        assertEquals(venue.getId(), staffController.assignedVenue(venue.getId()).getId());
        assertThrows(
                ForbiddenException.class, () -> staffController.assignedVenue(otherVenue.getId()));
        assertEquals(
                List.of(court.getId()),
                operationsController.list(null, null, "", null, authentication).stream()
                        .map(item -> item.id())
                        .toList());
        assertTrue(
                operationsController
                        .list(otherVenue.getId(), null, "", null, authentication)
                        .isEmpty());
        authenticate(owner, Permissions.UPDATE_OWN_VENUE);
        staffController.revoke(venue.getId(), staff.getId(), authentication);
        authenticate(
                staff,
                "ROLE_STAFF",
                Permissions.VIEW_VENUES,
                Permissions.VIEW_COURTS,
                Permissions.OPERATE_COURTS);
        assertTrue(staffController.assignedVenues(authentication).isEmpty());
        assertTrue(staffController.managedVenues("", null, null, 0, 12).isEmpty());
        assertThrows(ForbiddenException.class, () -> staffController.assignedVenue(venue.getId()));
        assertTrue(operationsController.list(null, null, "", null, authentication).isEmpty());
        assertThrows(
                ForbiddenException.class,
                () ->
                        operationsController.updateStatus(
                                court.getId(), status("MAINTENANCE"), authentication));
    }

    @Test
    void expirationRemovesAccessEvenWhenStatusStillActive() {
        staffController.assign(venue.getId(), staff.getId(), authentication);
        jdbc.update(
                "UPDATE owner_staff_contracts SET end_at=? WHERE id=1",
                java.time.LocalDateTime.now(java.time.ZoneOffset.UTC).minusHours(1));
        authenticate(
                staff,
                Permissions.VIEW_VENUES,
                Permissions.VIEW_COURTS,
                Permissions.OPERATE_COURTS);
        assertTrue(staffController.assignedVenues(authentication).isEmpty());
        assertThrows(
                ForbiddenException.class,
                () ->
                        operationsController.updateStatus(
                                court.getId(), status("MAINTENANCE"), authentication));
    }

    @Test
    void ownerOperationsAreScopedAndAdminSeesAll() {
        assertEquals(
                List.of(court.getId()),
                operationsController.list(null, null, "", null, authentication).stream()
                        .map(item -> item.id())
                        .toList());
        authenticate(admin, Permissions.VIEW_COURTS);
        assertEquals(2, operationsController.list(null, null, "", null, authentication).size());
        assertEquals(
                1,
                operationsController
                        .list(otherVenue.getId(), null, "Court B", "AVAILABLE", authentication)
                        .size());
    }

    @Test
    void tournamentLocationsUseOwnershipAndActiveEmployment() {
        var secondVenue = venue(owner, "Venue C");
        entityManager.flush();
        assertTrue(
                assignments
                        .findById(new VenueStaffAssignmentId(secondVenue.getId(), staff.getId()))
                        .isEmpty());
        assertEquals(
                List.of(venue.getId(), secondVenue.getId()),
                tournamentLocations.venues(owner.getId(), 0, 50).content().stream()
                        .map(com.sporthub.service.TournamentLocationService.VenueOption::id)
                        .toList());
        assertEquals(
                List.of(venue.getId(), secondVenue.getId()),
                tournamentLocations.venues(staff.getId(), 0, 50).content().stream()
                        .map(com.sporthub.service.TournamentLocationService.VenueOption::id)
                        .toList());
        assertEquals(3, tournamentLocations.venues(admin.getId(), 0, 50).totalElements());
        jdbc.update(
                "UPDATE owner_staff_contracts SET end_at=? WHERE id=1",
                LocalDateTime.now(java.time.ZoneOffset.UTC).minusMinutes(1));
        assertTrue(tournamentLocations.venues(staff.getId(), 0, 50).content().isEmpty());
    }

    @Test
    void assignedStaffCanChangeConfiguredStatus() {
        staffController.assign(venue.getId(), staff.getId(), authentication);
        authenticate(staff, Permissions.OPERATE_COURTS, Permissions.VIEW_COURTS);
        assertEquals(
                204,
                operationsController
                        .updateStatus(court.getId(), status("MAINTENANCE"), authentication)
                        .getStatusCode()
                        .value());
        entityManager.flush();
        entityManager.clear();
        assertEquals("MAINTENANCE", courts.findById(court.getId()).orElseThrow().getStatus());
        assertEquals(
                1,
                operationsController
                        .list(
                                null,
                                court.getSport().getId(),
                                "Court A",
                                "MAINTENANCE",
                                authentication)
                        .size());
        assertTrue(
                operationsController.list(null, null, "", "AVAILABLE", authentication).isEmpty());
    }

    @Test
    void staffCanUpdateOnlyFacilitiesWithinAnActiveAssignment() {
        venue.setDescription("Mô tả sân\n<!--FACILITIES:[\"Wifi\"]-->");
        staffController.assign(venue.getId(), staff.getId(), authentication);
        var request =
                new VenueFacilitiesRequest(List.of("Bãi đỗ xe", "bãi đỗ xe", "Phòng A --> B"));
        authenticate(staff, "ROLE_STAFF", Permissions.VIEW_VENUES);
        assertThrows(
                AccessDeniedException.class,
                () -> staffController.updateFacilities(venue.getId(), request, authentication));

        authenticate(staff, "ROLE_STAFF", Permissions.VIEW_VENUES, Permissions.OPERATE_COURTS);
        assertThrows(
                ForbiddenException.class,
                () ->
                        staffController.updateFacilities(
                                otherVenue.getId(), request, authentication));
        var updated = staffController.updateFacilities(venue.getId(), request, authentication);
        assertEquals("Venue A", updated.getName());
        assertEquals(
                "Mô tả sân\n<!--FACILITIES:[\"Bãi đỗ xe\",\"Phòng A --\\u003e B\"]-->",
                updated.getDescription());
        entityManager.clear();
        assertEquals(
                updated.getDescription(),
                entityManager.find(Venue.class, venue.getId()).getDescription());
    }

    @Test
    void inactiveVenueHasEffectiveInactiveStatus() {
        venue.setStatus("INACTIVE");
        var result = operationsController.list(null, null, "", "INACTIVE", authentication);
        assertEquals(1, result.size());
        assertEquals("AVAILABLE", result.get(0).configuredStatus());
        assertEquals("INACTIVE", result.get(0).status());
        assertThrows(
                ConflictException.class,
                () ->
                        operationsController.updateStatus(
                                court.getId(), status("AVAILABLE"), authentication));
    }

    @Test
    void unassignedStaffAndUnrelatedOwnerCannotChangeStatus() {
        authenticate(staff, Permissions.OPERATE_COURTS);
        assertThrows(
                ForbiddenException.class,
                () ->
                        operationsController.updateStatus(
                                court.getId(), status("UNAVAILABLE"), authentication));
        authenticate(otherOwner, Permissions.OPERATE_COURTS);
        assertThrows(
                ForbiddenException.class,
                () ->
                        operationsController.updateStatus(
                                court.getId(), status("UNAVAILABLE"), authentication));
        assertEquals("AVAILABLE", court.getStatus());
    }

    @Test
    void inactiveStaffOrLostStaffRoleCannotOperate() {
        staffController.assign(venue.getId(), staff.getId(), authentication);
        staff.setStatus(UserStatus.INACTIVE);
        entityManager.flush();
        authenticate(staff, Permissions.OPERATE_COURTS, Permissions.VIEW_COURTS);
        assertThrows(
                ForbiddenException.class,
                () ->
                        operationsController.updateStatus(
                                court.getId(), status("UNAVAILABLE"), authentication));
        assertTrue(operationsController.list(null, null, "", null, authentication).isEmpty());
        staff.setStatus(UserStatus.ACTIVE);
        staff.getUserRoles().clear();
        assertThrows(
                ForbiddenException.class,
                () ->
                        operationsController.updateStatus(
                                court.getId(), status("UNAVAILABLE"), authentication));
    }

    @Test
    void permissionsAreRequiredEvenWithCorrectRole() {
        authenticate(owner);
        assertThrows(
                AccessDeniedException.class,
                () -> staffController.assign(venue.getId(), staff.getId(), authentication));
        assertThrows(
                AccessDeniedException.class,
                () -> staffController.listAssignments(venue.getId(), authentication));
        assertThrows(
                AccessDeniedException.class,
                () -> operationsController.list(null, null, "", null, authentication));
        assertThrows(
                AccessDeniedException.class,
                () ->
                        operationsController.updateStatus(
                                court.getId(), status("MAINTENANCE"), authentication));
    }

    @Test
    void invalidStatusAndInactiveCourtCannotBeActivatedThroughOperations() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        operationsController.updateStatus(
                                court.getId(), status("IN_USE"), authentication));
        court.setStatus("INACTIVE");
        assertThrows(
                ConflictException.class,
                () ->
                        operationsController.updateStatus(
                                court.getId(), status("AVAILABLE"), authentication));
    }

    @Test
    void expiredOwnerCanReadCourtOperationsButCannotChangeStatus() {
        authenticate(owner, "ROLE_OWNER", Permissions.VIEW_COURTS, Permissions.OPERATE_COURTS);
        jdbc.update(
                "UPDATE platform_invoices SET period_end_at=? WHERE id=1",
                LocalDateTime.now(java.time.ZoneOffset.UTC).minusMinutes(1));
        assertEquals(
                List.of(court.getId()),
                operationsController.list(venue.getId(), null, "", null, authentication).stream()
                        .map(item -> item.id())
                        .toList());
        assertTrue(contractScope.courtReadable(authentication, court.getId()));
        assertThrows(
                ForbiddenException.class,
                () ->
                        operationsController.updateStatus(
                                court.getId(), status("MAINTENANCE"), authentication));
    }

    @Test
    void matchScopeUsesCurrentCourtAndFallsBackToTournamentVenue() {
        staffController.assign(venue.getId(), staff.getId(), authentication);
        var tournament = new Tournament();
        tournament.setName("Scope cup");
        tournament.setSport(court.getSport());
        tournament.setCreatedBy(owner);
        tournament.setVenue(venue);
        tournament.setStartDate(java.time.LocalDate.now());
        tournament.setEndDate(tournament.getStartDate());
        entityManager.persist(tournament);
        var round = new TournamentRound();
        round.setTournament(tournament);
        round.setRoundNumber(1);
        entityManager.persist(round);
        var match = new Match();
        match.setTournament(tournament);
        match.setRound(round);
        match.setMatchNumber(1);
        entityManager.persist(match);
        entityManager.flush();
        authenticate(staff, "ROLE_STAFF", "MANAGE_MATCHES");
        assertTrue(contractScope.matchAllowed(authentication, match.getId()));
        var target =
                courts.findAll().stream()
                        .filter(
                                candidate ->
                                        candidate.getVenue().getId().equals(otherVenue.getId()))
                        .findFirst()
                        .orElseThrow();
        assertFalse(contractScope.courtAllowed(authentication, target.getId()));
        match.setCourt(target);
        entityManager.flush();
        assertFalse(contractScope.matchAllowed(authentication, match.getId()));
        authenticate(admin, "ROLE_ADMIN", "MANAGE_MATCHES");
        assertTrue(contractScope.matchAllowed(authentication, match.getId()));
    }

    @Test
    void reservationRejectsStaffOutsideCurrentAssignment() {
        authenticate(staff, Permissions.MANAGE_BOOKINGS);
        assertThrows(
                ForbiddenException.class,
                () ->
                        operationsController.reserve(
                                court.getId(), new ReserveCourtRequest(), authentication));
        org.mockito.Mockito.verifyNoInteractions(bookingService);
    }

    @Test
    void staffResponseUsesNetIsActiveProperty() throws Exception {
        staffController.assign(venue.getId(), staff.getId(), authentication);
        var response = staffController.listAssignments(venue.getId(), authentication).get(0);
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        var json = mapper.readTree(mapper.writeValueAsString(response));
        assertTrue(json.get("isActive").asBoolean());
        assertFalse(json.has("active"));
    }

    @Test
    void httpEndpointsPreserveStatusCodesAndErrorContract() throws Exception {
        var mvc =
                MockMvcBuilders.standaloneSetup(staffController, operationsController)
                        .setControllerAdvice(new GlobalExceptionHandler())
                        .build();
        mvc.perform(
                        put(
                                        "/api/owner/venues/{venueId}/staff/{userId}",
                                        venue.getId(),
                                        staff.getId())
                                .principal(authentication))
                .andExpect(MockMvcResultMatchers.status().isNoContent());
        mvc.perform(
                        get("/api/owner/venues/{venueId}/staff", venue.getId())
                                .principal(authentication))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$[0].isActive").value(true));
        mvc.perform(
                        put("/api/operations/courts/{id}/status", court.getId())
                                .principal(authentication)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"status\":\"\"}"))
                .andExpect(MockMvcResultMatchers.status().isBadRequest())
                .andExpect(jsonPath("$.errors.status").exists());
        mvc.perform(
                        put("/api/operations/courts/{id}/status", court.getId())
                                .principal(authentication)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"status\":\"MAINTENANCE\"}"))
                .andExpect(MockMvcResultMatchers.status().isNoContent());
        mvc.perform(
                        delete(
                                        "/api/owner/venues/{venueId}/staff/{userId}",
                                        otherVenue.getId(),
                                        staff.getId())
                                .principal(authentication))
                .andExpect(MockMvcResultMatchers.status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    private VenueStaffAssignment assignment() {
        return assignments
                .findById(new VenueStaffAssignmentId(venue.getId(), staff.getId()))
                .orElseThrow();
    }

    private CatalogStatusRequest status(String value) {
        CatalogStatusRequest request = new CatalogStatusRequest();
        request.setStatus(value);
        return request;
    }

    private void authenticate(User user, String... permissions) {
        authentication = new TestingAuthenticationToken(user.getUsername(), "unused", permissions);
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }

    private User user(String username, String roleName) {
        Role role = new Role();
        role.setName(roleName);
        role =
                entityManager
                        .createQuery(
                                "select role from Role role where role.name = :name", Role.class)
                        .setParameter("name", roleName)
                        .getResultStream()
                        .findFirst()
                        .orElse(role);
        if (role.getId() == null) entityManager.persist(role);
        User user = new User();
        user.setUsername(username);
        user.setEmail(username + "@example.test");
        user.setPasswordHash("unused");
        entityManager.persist(user);
        UserRole link = new UserRole();
        link.setId(new UserRoleId(user.getId(), role.getId()));
        link.setUser(user);
        link.setRole(role);
        entityManager.persist(link);
        user.getUserRoles().add(link);
        return user;
    }

    private Venue venue(User owner, String name) {
        Venue created = new Venue();
        created.setOwner(owner);
        created.setName(name);
        created.setAddress("Test address");
        entityManager.persist(created);
        return created;
    }

    private Court court(Venue venue, Sport sport, String name) {
        Court created = new Court();
        created.setVenue(venue);
        created.setSport(sport);
        created.setName(name);
        entityManager.persist(created);
        return created;
    }
}
