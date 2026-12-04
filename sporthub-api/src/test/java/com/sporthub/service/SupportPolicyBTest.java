package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sporthub.entity.*;
import com.sporthub.enums.*;
import com.sporthub.event.SupportEmailNotificationEvent;
import com.sporthub.repository.*;
import com.sporthub.service.supportmail.SupportEmailRecipientResolver;
import java.util.*;
import org.junit.jupiter.api.*;

class SupportPolicyBTest {
    SupportContactGrantRepository grants;
    PermissionRepository permissions;
    ContractScope contracts;
    SupportAccessPolicy policy;
    User customer, staff, owner, admin;
    SupportConversation generic, scoped;
    Venue venue;

    @BeforeEach
    void setup() {
        grants = mock(SupportContactGrantRepository.class);
        permissions = mock(PermissionRepository.class);
        contracts = mock(ContractScope.class);
        policy = new SupportAccessPolicy(grants, permissions, contracts);
        customer = user(1L, "USER");
        staff = user(2L, "STAFF");
        owner = user(3L, "OWNER");
        admin = user(4L, "ADMIN");
        generic = conversation(10L);
        scoped = conversation(11L);
        venue = new Venue();
        venue.setId(20L);
        venue.setOwner(owner);
        scoped.setVenue(venue);
        when(contracts.entitled(owner.getId())).thenReturn(true);
        when(contracts.staffVenues(staff.getId())).thenReturn(List.of(venue.getId()));
        when(contracts.staffContractIds(staff.getId())).thenReturn(List.of(100L));
    }

    User user(Long id, String... roles) {
        var u = new User();
        u.setId(id);
        u.setUsername("fixture" + id);
        u.setEmail("fixture" + id + "@example.invalid");
        u.setStatus(UserStatus.ACTIVE);
        for (String name : roles) {
            var role = new Role();
            role.setName(name);
            var link = new UserRole();
            link.setUser(u);
            link.setRole(role);
            u.getUserRoles().add(link);
        }
        return u;
    }

    SupportConversation conversation(Long id) {
        var c = new SupportConversation();
        c.setId(id);
        c.setCustomerUser(customer);
        return c;
    }

    void allow(User u, String... codes) {
        when(permissions.findPermissionsByUsername(u.getUsername()))
                .thenReturn(
                        Arrays.stream(codes)
                                .map(
                                        code -> {
                                            var p = new Permission();
                                            p.setCode(code);
                                            return p;
                                        })
                                .toList());
    }

    SupportContactGrant grant(User u, Venue v) {
        var g = new SupportContactGrant();
        g.setOperator(u);
        g.setCustomer(customer);
        g.setVenue(v);
        if (u == staff && v != null) g.setStaffContractId(100L);
        when(grants.findByOperator_IdAndCustomer_Id(u.getId(), customer.getId()))
                .thenReturn(java.util.List.of(g));
        return g;
    }

    @Test
    void activeAdminIsGlobalAndInactiveAdminIsDenied() {
        assertTrue(policy.view(admin, generic));
        assertTrue(policy.view(admin, scoped));
        admin.setStatus(UserStatus.INACTIVE);
        assertFalse(policy.view(admin, generic));
        assertFalse(policy.reply(admin, scoped));
    }

    @Test
    void generalStaffNeedsExplicitPermissionAndNeverInheritsScopedAccess() {
        allow(staff, "MANAGE_SUPPORT");
        grant(staff, null);
        assertFalse(policy.view(staff, generic));
        allow(staff, "VIEW_GENERAL_SUPPORT");
        assertTrue(policy.view(staff, generic));
        assertFalse(policy.reply(staff, generic));
        assertFalse(policy.view(staff, scoped));
        allow(staff, "MANAGE_GENERAL_SUPPORT");
        assertTrue(policy.reply(staff, generic));
    }

    @Test
    void genericPermissionDoesNotDependOnAssigneeOrCustomerGrant() {
        allow(staff, "VIEW_GENERAL_SUPPORT");
        assertTrue(policy.view(staff, generic));
        var another = conversation(12L);
        another.setCustomerUser(user(9L, "USER"));
        another.setAssignedStaff(admin);
        assertTrue(policy.view(staff, another));
    }

    @Test
    void scopedGrantMustMatchCustomerVenueTournamentAndRemainValid() {
        allow(staff, "MANAGE_SUPPORT");
        grant(staff, venue);
        assertTrue(policy.view(staff, scoped));
        assertTrue(policy.reply(staff, scoped));
        var wrong = conversation(12L);
        wrong.setCustomerUser(user(8L, "USER"));
        wrong.setVenue(venue);
        assertFalse(policy.view(staff, wrong));
        var otherVenue = new Venue();
        otherVenue.setId(21L);
        grant(staff, otherVenue);
        assertFalse(policy.view(staff, scoped));
        grant(staff, venue);
        var tournament = new Tournament();
        tournament.setId(30L);
        scoped.setTournament(tournament);
        assertFalse(policy.view(staff, scoped));
        scoped.setTournament(null);
        scoped.setAssignedStaff(staff);
        when(grants.findByOperator_IdAndCustomer_Id(staff.getId(), customer.getId()))
                .thenReturn(java.util.List.of());
        assertFalse(policy.view(staff, scoped));
        assertFalse(policy.reply(staff, scoped));
    }

    @Test
    void ownerNeedsPermissionGrantAndOwnershipAndNeverGetsGenericByOwnerRole() {
        grant(owner, venue);
        assertFalse(policy.view(owner, scoped));
        allow(owner, "MANAGE_SUPPORT");
        assertTrue(policy.view(owner, scoped));
        assertTrue(policy.manage(owner, scoped));
        venue.setOwner(admin);
        assertFalse(policy.view(owner, scoped));
        venue.setOwner(owner);
        allow(owner, "VIEW_SUPPORT", "MANAGE_GENERAL_SUPPORT");
        assertFalse(policy.view(owner, generic));
    }

    @Test
    void venueGrantDoesNotReviveWhenStaffReturnsUnderAnotherContract() {
        allow(staff, "MANAGE_SUPPORT", "MANAGE_GENERAL_SUPPORT");
        grant(staff, venue);
        when(contracts.hasEmploymentHistory(staff.getId())).thenReturn(true);
        assertFalse(policy.reply(staff, generic));
        assertFalse(policy.reply(staff, scoped));
        when(contracts.staffContractIds(staff.getId())).thenReturn(List.of(101L));
        assertFalse(policy.reply(staff, scoped));
    }

    @Test
    void multiRoleRequiresStaffPlusExplicitGeneralCapability() {
        var both = user(5L, "OWNER", "STAFF");
        allow(both, "VIEW_SUPPORT");
        assertFalse(policy.view(both, generic));
        allow(both, "VIEW_GENERAL_SUPPORT");
        assertTrue(policy.view(both, generic));
        assertFalse(policy.view(both, scoped));
        var staffUser = user(6L, "STAFF", "USER");
        allow(staffUser, "VIEW_GENERAL_SUPPORT");
        assertTrue(policy.view(staffUser, generic));
        var ownerUser = user(7L, "OWNER", "USER");
        allow(ownerUser, "VIEW_GENERAL_SUPPORT");
        assertFalse(policy.view(ownerUser, generic));
        assertTrue(policy.view(user(8L, "ADMIN", "STAFF"), scoped));
    }

    @Test
    void customerCannotReadOthersAndInactiveOperatorCannotRead() {
        assertTrue(policy.view(customer, generic));
        assertFalse(policy.view(user(8L, "USER"), generic));
        allow(staff, "MANAGE_GENERAL_SUPPORT");
        staff.setStatus(UserStatus.INACTIVE);
        assertFalse(policy.view(staff, generic));
        assertFalse(policy.reply(staff, generic));
    }

    @Test
    void fanoutUsesSamePolicyDeduplicatesMailboxesAndRechecksRevocation() {
        var messages = mock(SupportMessageRepository.class);
        var users = mock(UserRepository.class);
        var resolver = new SupportEmailRecipientResolver(messages, policy, users);
        var message = new SupportMessage();
        message.setId(50L);
        message.setDeleted(false);
        message.setMessageType(SupportMessageType.TEXT);
        message.setConversation(generic);
        message.setSender(customer);
        when(messages.findById(50L)).thenReturn(Optional.of(message));
        when(messages.findFirstMessageId(10L)).thenReturn(49L);
        var duplicate = user(8L, "ADMIN", "STAFF");
        duplicate.setEmail(admin.getEmail().toUpperCase(Locale.ROOT));
        when(users.findSupportEmailCandidates())
                .thenReturn(List.of(admin, staff, owner, duplicate));
        allow(staff, "VIEW_GENERAL_SUPPORT");
        allow(owner, "VIEW_SUPPORT");
        var event =
                new SupportEmailNotificationEvent(
                        SupportEmailNotificationEvent.Kind.CUSTOMER_MESSAGE_RECEIVED, 10L, 50L);
        assertEquals(2, resolver.resolve(event).size());
        allow(staff);
        assertEquals(1, resolver.resolve(event).size());
        message.setConversation(scoped);
        allow(staff, "VIEW_SUPPORT");
        allow(owner, "VIEW_SUPPORT");
        grant(staff, venue);
        grant(owner, venue);
        when(messages.findFirstMessageId(11L)).thenReturn(49L);
        var scopedEvent =
                new SupportEmailNotificationEvent(
                        SupportEmailNotificationEvent.Kind.CUSTOMER_MESSAGE_RECEIVED, 11L, 50L);
        assertEquals(3, resolver.resolve(scopedEvent).size());
        when(grants.findByOperator_IdAndCustomer_Id(staff.getId(), customer.getId()))
                .thenReturn(java.util.List.of());
        assertEquals(2, resolver.resolve(scopedEvent).size());
    }

    @Test
    void tournamentOwnerOrTournamentVenueOwnerStillNeedsMatchingGrant() {
        var tournament = new Tournament();
        tournament.setId(30L);
        tournament.setCreatedBy(owner);
        scoped.setVenue(null);
        scoped.setTournament(tournament);
        allow(owner, "VIEW_SUPPORT");
        var g = grant(owner, null);
        g.setTournament(tournament);
        assertTrue(policy.view(owner, scoped));
        tournament.setCreatedBy(admin);
        assertFalse(policy.view(owner, scoped));
        tournament.setVenue(venue);
        assertTrue(policy.view(owner, scoped));
        var different = new Tournament();
        different.setId(31L);
        different.setCreatedBy(owner);
        g.setTournament(different);
        assertFalse(policy.view(owner, scoped));
    }
}
