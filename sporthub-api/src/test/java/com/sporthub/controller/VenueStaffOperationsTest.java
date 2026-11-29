package com.sporthub.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.constant.Permissions;
import com.sporthub.dto.request.CatalogStatusRequest;
import com.sporthub.entity.*;
import com.sporthub.enums.UserStatus;
import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.repository.CourtRepository;
import com.sporthub.repository.VenueStaffAssignmentRepository;
import com.sporthub.security.AuthHelper;
import com.sporthub.exception.GlobalExceptionHandler;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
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

@DataJpaTest(showSql = false, properties = {
        "spring.datasource.url=${STAFF_TEST_DB_URL:jdbc:h2:mem:staff_operations;DB_CLOSE_DELAY=-1}",
        "spring.datasource.username=${STAFF_TEST_DB_USERNAME:sa}",
        "spring.datasource.password=${STAFF_TEST_DB_PASSWORD:}",
        "spring.datasource.driver-class-name=${STAFF_TEST_DB_DRIVER:org.h2.Driver}",
        "spring.jpa.database-platform=${STAFF_TEST_DB_DIALECT:org.hibernate.dialect.H2Dialect}",
        "spring.jpa.hibernate.ddl-auto=${STAFF_TEST_DB_DDL:create-only}",
        "spring.jpa.properties.hibernate.hbm2ddl.halt_on_error=true"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({VenueStaffController.class, CourtOperationsController.class, AuthHelper.class,
        VenueStaffOperationsTest.MethodSecurity.class})
class VenueStaffOperationsTest {
    @TestConfiguration
    @EnableMethodSecurity
    static class MethodSecurity {
    }

    @Autowired private EntityManager entityManager;
    @Autowired private VenueStaffController staffController;
    @Autowired private CourtOperationsController operationsController;
    @Autowired private VenueStaffAssignmentRepository assignments;
    @Autowired private CourtRepository courts;

    private User owner;
    private User staff;
    private User otherOwner;
    private User admin;
    private Venue venue;
    private Venue otherVenue;
    private Court court;
    private Authentication authentication;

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
        authenticate(owner, Permissions.UPDATE_OWN_VENUE, Permissions.VIEW_COURTS, Permissions.OPERATE_COURTS);
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void assignmentPersistsAndRepeatPutIsIdempotent() {
        assertEquals(204, staffController.assign(venue.getId(), staff.getId(), authentication).getStatusCode().value());
        entityManager.flush();
        entityManager.clear();
        VenueStaffAssignment assigned = assignment();
        LocalDateTime assignedAt = assigned.getAssignedAt();
        assertTrue(assigned.isActive());
        staffController.assign(venue.getId(), staff.getId(), authentication);
        entityManager.flush();
        assertEquals(1, assignments.count());
        assertEquals(assignedAt, assignment().getAssignedAt());
        assertTrue(staffController.listAssignments(venue.getId(), authentication).get(0).canOperate());
    }

    @Test
    void revokeRetainsHistoryAndReassignReactivates() {
        staffController.assign(venue.getId(), staff.getId(), authentication);
        staffController.revoke(venue.getId(), staff.getId(), authentication);
        assertFalse(assignment().isActive());
        assertNotNull(assignment().getRevokedAt());
        assertFalse(staffController.listAssignments(venue.getId(), authentication).get(0).canOperate());
        staffController.assign(venue.getId(), staff.getId(), authentication);
        assertTrue(assignment().isActive());
        assertNull(assignment().getRevokedAt());
        assertEquals(1, assignments.count());
    }

    @Test
    void ownerCannotReadAssignOrRevokeAnotherVenue() {
        assertThrows(ForbiddenException.class, () -> staffController.listAssignments(otherVenue.getId(), authentication));
        assertThrows(ForbiddenException.class, () -> staffController.assign(otherVenue.getId(), staff.getId(), authentication));
        assertThrows(ForbiddenException.class, () -> staffController.revoke(otherVenue.getId(), staff.getId(), authentication));
        assertEquals(0, assignments.count());
    }

    @Test
    void assignmentRejectsInactiveVenueAndNonStaffOrInactiveUser() {
        assertThrows(IllegalArgumentException.class, () -> staffController.assign(venue.getId(), owner.getId(), authentication));
        staff.setStatus(UserStatus.INACTIVE);
        assertThrows(IllegalArgumentException.class, () -> staffController.assign(venue.getId(), staff.getId(), authentication));
        venue.setStatus("INACTIVE");
        assertThrows(ConflictException.class, () -> staffController.assign(venue.getId(), staff.getId(), authentication));
        assertEquals(0, assignments.count());
    }

    @Test
    void searchIncludesStaffWithoutProfileAndRestrictsOwnerSearch() {
        var people = staffController.findPeople("STAFF", "sta", authentication);
        assertEquals(1, people.size());
        assertEquals(staff.getId(), people.get(0).id());
        assertNull(people.get(0).fullName());
        assertThrows(ForbiddenException.class, () -> staffController.findPeople("OWNER", "", authentication));
        assertThrows(IllegalArgumentException.class, () -> staffController.findPeople("ADMIN", "", authentication));
        authenticate(admin, Permissions.UPDATE_OWN_VENUE);
        assertEquals(2, staffController.findPeople("OWNER", "", authentication).size());
    }

    @Test
    void staffSeesOnlyAssignedVenuesAndRevocationRemovesAccess() {
        staffController.assign(venue.getId(), staff.getId(), authentication);
        authenticate(staff, Permissions.VIEW_VENUES, Permissions.VIEW_COURTS, Permissions.OPERATE_COURTS);
        assertEquals(List.of(venue.getId()), staffController.assignedVenues(authentication).stream().map(item -> item.id()).toList());
        assertEquals(List.of(court.getId()), operationsController.list(null, null, "", null, authentication)
                .stream().map(item -> item.id()).toList());
        assertTrue(operationsController.list(otherVenue.getId(), null, "", null, authentication).isEmpty());
        authenticate(owner, Permissions.UPDATE_OWN_VENUE);
        staffController.revoke(venue.getId(), staff.getId(), authentication);
        authenticate(staff, Permissions.VIEW_VENUES, Permissions.VIEW_COURTS, Permissions.OPERATE_COURTS);
        assertTrue(staffController.assignedVenues(authentication).isEmpty());
        assertTrue(operationsController.list(null, null, "", null, authentication).isEmpty());
        assertThrows(ForbiddenException.class, () -> operationsController.updateStatus(court.getId(), status("MAINTENANCE"), authentication));
    }

    @Test
    void ownerOperationsAreScopedAndAdminSeesAll() {
        assertEquals(List.of(court.getId()), operationsController.list(null, null, "", null, authentication)
                .stream().map(item -> item.id()).toList());
        authenticate(admin, Permissions.VIEW_COURTS);
        assertEquals(2, operationsController.list(null, null, "", null, authentication).size());
        assertEquals(1, operationsController.list(otherVenue.getId(), null, "Court B", "AVAILABLE", authentication).size());
    }

    @Test
    void assignedStaffCanChangeConfiguredStatus() {
        staffController.assign(venue.getId(), staff.getId(), authentication);
        authenticate(staff, Permissions.OPERATE_COURTS, Permissions.VIEW_COURTS);
        assertEquals(204, operationsController.updateStatus(court.getId(), status("MAINTENANCE"), authentication).getStatusCode().value());
        entityManager.flush();
        entityManager.clear();
        assertEquals("MAINTENANCE", courts.findById(court.getId()).orElseThrow().getStatus());
        assertEquals(1, operationsController.list(null, court.getSport().getId(), "Court A", "MAINTENANCE", authentication).size());
        assertTrue(operationsController.list(null, null, "", "AVAILABLE", authentication).isEmpty());
    }

    @Test
    void inactiveVenueHasEffectiveInactiveStatus() {
        venue.setStatus("INACTIVE");
        var result = operationsController.list(null, null, "", "INACTIVE", authentication);
        assertEquals(1, result.size());
        assertEquals("AVAILABLE", result.get(0).configuredStatus());
        assertEquals("INACTIVE", result.get(0).status());
        assertThrows(ConflictException.class, () -> operationsController.updateStatus(court.getId(), status("AVAILABLE"), authentication));
    }

    @Test
    void unassignedStaffAndUnrelatedOwnerCannotChangeStatus() {
        authenticate(staff, Permissions.OPERATE_COURTS);
        assertThrows(ForbiddenException.class, () -> operationsController.updateStatus(court.getId(), status("UNAVAILABLE"), authentication));
        authenticate(otherOwner, Permissions.OPERATE_COURTS);
        assertThrows(ForbiddenException.class, () -> operationsController.updateStatus(court.getId(), status("UNAVAILABLE"), authentication));
        assertEquals("AVAILABLE", court.getStatus());
    }

    @Test
    void inactiveStaffOrLostStaffRoleCannotOperate() {
        staffController.assign(venue.getId(), staff.getId(), authentication);
        staff.setStatus(UserStatus.INACTIVE);
        authenticate(staff, Permissions.OPERATE_COURTS, Permissions.VIEW_COURTS);
        assertThrows(ForbiddenException.class, () -> operationsController.updateStatus(court.getId(), status("UNAVAILABLE"), authentication));
        assertTrue(operationsController.list(null, null, "", null, authentication).isEmpty());
        staff.setStatus(UserStatus.ACTIVE);
        staff.getUserRoles().clear();
        assertThrows(ForbiddenException.class, () -> operationsController.updateStatus(court.getId(), status("UNAVAILABLE"), authentication));
    }

    @Test
    void permissionsAreRequiredEvenWithCorrectRole() {
        authenticate(owner);
        assertThrows(AccessDeniedException.class, () -> staffController.assign(venue.getId(), staff.getId(), authentication));
        assertThrows(AccessDeniedException.class, () -> staffController.listAssignments(venue.getId(), authentication));
        assertThrows(AccessDeniedException.class, () -> operationsController.list(null, null, "", null, authentication));
        assertThrows(AccessDeniedException.class, () -> operationsController.updateStatus(court.getId(), status("MAINTENANCE"), authentication));
    }

    @Test
    void invalidStatusAndInactiveCourtCannotBeActivatedThroughOperations() {
        assertThrows(IllegalArgumentException.class, () -> operationsController.updateStatus(court.getId(), status("IN_USE"), authentication));
        court.setStatus("INACTIVE");
        assertThrows(ConflictException.class, () -> operationsController.updateStatus(court.getId(), status("AVAILABLE"), authentication));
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
        var mvc = MockMvcBuilders.standaloneSetup(staffController, operationsController)
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        mvc.perform(put("/api/owner/venues/{venueId}/staff/{userId}", venue.getId(), staff.getId())
                        .principal(authentication))
                .andExpect(MockMvcResultMatchers.status().isNoContent());
        mvc.perform(get("/api/owner/venues/{venueId}/staff", venue.getId()).principal(authentication))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$[0].isActive").value(true));
        mvc.perform(put("/api/operations/courts/{id}/status", court.getId()).principal(authentication)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"\"}"))
                .andExpect(MockMvcResultMatchers.status().isBadRequest())
                .andExpect(jsonPath("$.errors.status").exists());
        mvc.perform(put("/api/operations/courts/{id}/status", court.getId()).principal(authentication)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"MAINTENANCE\"}"))
                .andExpect(MockMvcResultMatchers.status().isNoContent());
        mvc.perform(delete("/api/owner/venues/{venueId}/staff/{userId}", otherVenue.getId(), staff.getId())
                        .principal(authentication))
                .andExpect(MockMvcResultMatchers.status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    private VenueStaffAssignment assignment() {
        return assignments.findById(new VenueStaffAssignmentId(venue.getId(), staff.getId())).orElseThrow();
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
        role = entityManager.createQuery("select role from Role role where role.name = :name", Role.class)
                .setParameter("name", roleName).getResultStream().findFirst().orElse(role);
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
