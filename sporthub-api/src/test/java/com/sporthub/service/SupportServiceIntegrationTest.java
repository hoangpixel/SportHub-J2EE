package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.sporthub.dto.request.*;
import com.sporthub.dto.response.*;
import com.sporthub.entity.*;
import com.sporthub.enums.*;
import com.sporthub.event.SupportChangedEvent;
import com.sporthub.exception.*;
import com.sporthub.repository.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;

@DataJpaTest(
        properties = {
            "spring.jpa.hibernate.ddl-auto=create-drop",
            "sporthub.test.support-visibility=true",
            "spring.jpa.show-sql=false",
            "logging.level.root=WARN",
            "logging.level.org.hibernate.SQL=OFF",
            "logging.level.org.springframework=ERROR"
        },
        showSql = false)
@Import({
    SupportService.class,
    SupportAccessPolicy.class,
    SupportVisibilityRepository.class,
    SupportServiceIntegrationTest.Config.class
})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class SupportServiceIntegrationTest {
    @Autowired SupportService service;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired VenueRepository venues;
    @Autowired jakarta.persistence.EntityManager entityManager;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Autowired UserRoleRepository userRoles;
    @Autowired SupportConversationRepository conversations;
    @org.springframework.boot.test.mock.mockito.SpyBean SupportMessageRepository messages;
    @Autowired SupportConversationEventRepository events;
    @Autowired PlatformTransactionManager txManager;
    @Autowired Capture capture;
    @MockBean PermissionRepository permissions;
    @MockBean ContractScope contracts;

    @TestConfiguration
    static class Config {
        @Bean
        Capture capture() {
            return new Capture();
        }
    }

    static class Capture {
        final List<com.sporthub.event.SupportEmailNotificationEvent> emails =
                new CopyOnWriteArrayList<>();

        @EventListener
        public void email(com.sporthub.event.SupportEmailNotificationEvent e) {
            emails.add(e);
        }

        final List<SupportChangedEvent> changes = new CopyOnWriteArrayList<>();
        final List<SupportChangedEvent> committed = new CopyOnWriteArrayList<>();

        @EventListener
        public void receive(SupportChangedEvent e) {
            changes.add(e);
        }

        @org.springframework.transaction.event.TransactionalEventListener
        public void committed(SupportChangedEvent e) {
            committed.add(e);
        }
    }

    User customer, other, admin, staff, second, owner;

    @BeforeEach
    void setup() {
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS support_conversation_visibility (
                  conversation_id BIGINT NOT NULL REFERENCES support_conversations(id),
                  user_id BIGINT NOT NULL REFERENCES users(id),
                  hidden BOOLEAN NOT NULL,
                  PRIMARY KEY (conversation_id, user_id)
                )
                """);
        when(contracts.entitled(anyLong())).thenReturn(true);
        when(contracts.customerAtVenue(anyLong(), anyLong())).thenReturn(true);
        when(contracts.activeStaffContract(anyLong(), anyLong())).thenReturn(100L);
        when(contracts.staffContractIds(anyLong())).thenReturn(List.of(100L));
        when(contracts.staffVenues(anyLong()))
                .thenAnswer(invocation -> venues.findAll().stream().map(Venue::getId).toList());
        Permission p = new Permission();
        p.setCode("MANAGE_SUPPORT");
        when(permissions.findPermissionsByUsername(anyString())).thenReturn(List.of(p));
        customer = create("USER");
        other = create("USER");
        admin = create("ADMIN");
        staff = create("STAFF");
        second = create("STAFF");
        owner = create("OWNER");
        capture.changes.clear();
        capture.committed.clear();
    }

    User create(String role) {
        return new TransactionTemplate(txManager)
                .execute(
                        tx -> {
                            Role r =
                                    roles.findByName(role)
                                            .orElseGet(
                                                    () -> {
                                                        Role v = new Role();
                                                        v.setName(role);
                                                        return roles.save(v);
                                                    });
                            User u = new User();
                            u.setUsername("u" + UUID.randomUUID().toString().replace("-", ""));
                            u.setEmail(u.getUsername() + "@test.com");
                            u.setPasswordHash("old-hash");
                            users.saveAndFlush(u);
                            var ur = new UserRole();
                            ur.setId(new UserRoleId(u.getId(), r.getId()));
                            ur.setUser(u);
                            ur.setRole(r);
                            userRoles.save(ur);
                            return u;
                        });
    }

    @Test
    void hiddenConversationIsPersonalAndOnlyIncomingMessagesRestoreIt() {
        var c = create();
        long id = c.getId();
        var admin2 = create("ADMIN");
        assertThrows(ForbiddenException.class, () -> service.hideConversation(other.getUsername(), id, false));
        assertThrows(ForbiddenException.class, () -> service.hideConversation(customer.getUsername(), id, true));
        service.hideConversation(customer.getUsername(), id, false);
        service.hideConversation(customer.getUsername(), id, false);
        assertTrue(service.getMyConversations(customer.getUsername(), 0, 100).isEmpty());
        assertTrue(hasStaffConversation(admin, id, false));
        assertEquals(1, service.getMessages(admin.getUsername(), id, 0, 30).getTotalElements());

        var reply = new SendSupportMessageRequest();
        reply.setContent("Trả lời kiểm thử");
        service.sendMessage(admin.getUsername(), id, reply);
        assertEquals(id, service.getMyConversations(customer.getUsername(), 0, 100).getContent().getFirst().getId());
        service.hideConversation(admin.getUsername(), id, true);
        assertFalse(hasStaffConversation(admin, id, false));
        assertTrue(hasStaffConversation(admin, id, true));
        assertTrue(hasStaffConversation(admin2, id, false));
        assertEquals(SupportStatus.OPEN, service.getConversation(customer.getUsername(), id).getStatus());
        assertEquals(2, service.getMessages(customer.getUsername(), id, 0, 30).getTotalElements());

        var close = new UpdateSupportConversationStatusRequest();
        close.setStatus(SupportStatus.CLOSED);
        close.setReason("Kiểm thử đóng");
        service.updateStatus(admin2.getUsername(), id, close);
        assertThrows(ConflictException.class, () -> service.sendMessage(customer.getUsername(), id, reply));
        assertFalse(hasStaffConversation(admin, id, false));
        assertFalse(hasStaffConversation(admin, id, true));
    }

    private boolean hasStaffConversation(User operator, long id, boolean operationalQueue) {
        return service.getStaffConversations(operator.getUsername(), null, 0, 100, operationalQueue)
                .stream().anyMatch(item -> item.getId() == id);
    }

    void grant(User op) {
        if (!op.getId().equals(owner.getId())) {
            var general = new Permission();
            general.setCode("MANAGE_GENERAL_SUPPORT");
            var scoped = new Permission();
            scoped.setCode("MANAGE_SUPPORT");
            when(permissions.findPermissionsByUsername(op.getUsername()))
                    .thenReturn(List.of(general, scoped));
        }
        Long venueId = null;
        if (op.getId().equals(owner.getId())) {
            var venue = new Venue();
            venue.setOwner(owner);
            venue.setName("Owner venue");
            venue.setAddress("Test address");
            venueId = venues.saveAndFlush(venue).getId();
        }
        service.grantContact(
                admin.getUsername(),
                new SupportContactGrantRequest(
                        op.getId(),
                        customer.getId(),
                        "Assigned customer support responsibility",
                        venueId,
                        null));
    }

    CreateSupportConversationRequest request() {
        var r = new CreateSupportConversationRequest();
        r.setSubject("Đặt sân");
        r.setInitialMessage("Xin hỗ trợ");
        return r;
    }

    SupportConversationResponse create() {
        return service.createConversation(customer.getUsername(), request());
    }

    void assign(User op, Long id, String reason) {
        var r = new AssignSupportConversationRequest();
        r.setStaffId(op.getId());
        r.setReason(reason);
        service.assignConversation(op.getUsername(), id, r);
    }

    void status(Long id, SupportStatus s) {
        var r = new UpdateSupportConversationStatusRequest();
        r.setStatus(s);
        service.updateStatus(admin.getUsername(), id, r);
    }

    void send(User u, Long id) {
        var r = new SendSupportMessageRequest();
        r.setContent("hello");
        service.sendMessage(u.getUsername(), id, r);
    }

    @Test
    void customerCreatesMessageAndAuditAtomically() {
        var c = create();
        assertEquals(customer.getId(), c.getInitiatedByUserId());
        assertEquals(
                1,
                service.getMessages(customer.getUsername(), c.getId(), 0, 10).getTotalElements());
        assertEquals(
                "CREATED",
                service.getEvents(customer.getUsername(), c.getId(), 0, 10)
                        .getContent()
                        .get(0)
                        .eventType());
    }

    @Test
    void customersAndStaffCannotReadOutsideScope() {
        var c = create();
        assertThrows(
                ForbiddenException.class,
                () -> service.getMessages(other.getUsername(), c.getId(), 0, 10));
        assertThrows(
                ForbiddenException.class,
                () -> service.getEvents(staff.getUsername(), c.getId(), 0, 10));
        assertTrue(service.getStaffConversations(staff.getUsername(), null, 0, 10).isEmpty());
        assertTrue(
                service.searchCustomers(owner.getUsername(), customer.getUsername(), 0, 10)
                        .isEmpty());
    }

    @Test
    void ownerContactRequiresExplicitGrant() {
        var r = new CreateStaffSupportConversationRequest();
        r.setCustomerUserId(customer.getId());
        r.setSubject("Đổi lịch");
        r.setInitialMessage("Sân cần đổi lịch");
        assertThrows(
                ForbiddenException.class,
                () -> service.createStaffConversation(owner.getUsername(), r));
        grant(owner);
        var c = service.createStaffConversation(owner.getUsername(), r);
        assertEquals(owner.getId(), c.getAssignedStaff().getId());
        assertNotNull(c.getAssignedAt());
        assertEquals(
                1,
                service.searchCustomers(owner.getUsername(), customer.getUsername(), 0, 10)
                        .getTotalElements());
        assertThrows(
                ForbiddenException.class,
                () ->
                        service.grantContact(
                                owner.getUsername(),
                                new SupportContactGrantRequest(
                                        second.getId(), other.getId(), "unauthorized")));
    }

    @Test
    void ownerCannotUseWrongVenueOrSeeGenericCustomerConversation() {
        var venue = new Venue();
        venue.setOwner(admin);
        venue.setName("Other venue");
        venue.setAddress("Test");
        venue = venues.saveAndFlush(venue);
        var r =
                new SupportContactGrantRequest(
                        owner.getId(), customer.getId(), "Not actually owner", venue.getId(), null);
        assertThrows(ForbiddenException.class, () -> service.grantContact(admin.getUsername(), r));
        grant(owner);
        var c = create();
        assertThrows(
                ForbiddenException.class,
                () -> service.getMessages(owner.getUsername(), c.getId(), 0, 10));
        assertTrue(service.getStaffConversations(owner.getUsername(), null, 0, 100).isEmpty());
    }

    @Test
    void adminAndScopedStaffCreateAndUseRealSender() {
        var r = new CreateStaffSupportConversationRequest();
        r.setCustomerUserId(customer.getId());
        r.setSubject("Thanh toán");
        r.setInitialMessage("Xác minh");
        var c = service.createStaffConversation(admin.getUsername(), r);
        assertEquals(
                admin.getId(),
                service.getMessages(customer.getUsername(), c.getId(), 0, 10)
                        .getContent()
                        .get(0)
                        .getSender()
                        .getId());
        grant(staff);
        var s = service.createStaffConversation(staff.getUsername(), r);
        assertEquals(staff.getId(), s.getAssignedStaff().getId());
    }

    @Test
    void resolvedReopensButClosedRejectsEverySender() {
        var c = create();
        status(c.getId(), SupportStatus.RESOLVED);
        send(customer, c.getId());
        assertEquals(
                SupportStatus.OPEN,
                service.getConversation(customer.getUsername(), c.getId()).getStatus());
        status(c.getId(), SupportStatus.CLOSED);
        long before = service.getEvents(admin.getUsername(), c.getId(), 0, 100).getTotalElements();
        status(c.getId(), SupportStatus.CLOSED);
        assertEquals(
                before,
                service.getEvents(admin.getUsername(), c.getId(), 0, 100).getTotalElements());
        assertThrows(ConflictException.class, () -> send(customer, c.getId()));
        assertThrows(ConflictException.class, () -> send(admin, c.getId()));
        assertThrows(
                ConflictException.class,
                () -> service.reopenConversation(customer.getUsername(), c.getId()));
        assertEquals(
                SupportStatus.CLOSED,
                service.getConversation(customer.getUsername(), c.getId()).getStatus());
    }

    @Test
    void assignmentCannotBeOverwrittenAndTransferIsAudited() {
        grant(staff);
        grant(second);
        var c = create();
        assign(staff, c.getId(), null);
        assertThrows(ConflictException.class, () -> assign(second, c.getId(), null));
        var r = new AssignSupportConversationRequest();
        r.setStaffId(second.getId());
        r.setReason("Shift handover");
        service.assignConversation(admin.getUsername(), c.getId(), r);
        assertEquals(
                second.getId(),
                service.getConversation(customer.getUsername(), c.getId())
                        .getAssignedStaff()
                        .getId());
        var ev = service.getEvents(admin.getUsername(), c.getId(), 0, 10).getContent().get(0);
        assertEquals("REASSIGNED", ev.eventType());
        assertEquals(staff.getId(), ev.oldAssigneeId());
        assertEquals(second.getId(), ev.newAssigneeId());
        send(staff, c.getId());
        assertEquals(
                staff.getId(),
                service.getConversation(customer.getUsername(), c.getId())
                        .getAssignedStaff()
                        .getId());
    }

    @Test
    void firstReplyAutomaticallyAssignsAndFurtherRepliesDoNotDuplicateAssignment() {
        grant(staff);
        var c = create();
        send(staff, c.getId());
        var detail = service.getConversation(customer.getUsername(), c.getId());
        assertEquals(staff.getId(), detail.getAssignedStaff().getId());
        assertNotNull(detail.getAssignedAt());
        send(staff, c.getId());
        var history = service.getEvents(customer.getUsername(), c.getId(), 0, 20).getContent();
        assertEquals(1, history.stream().filter(e -> e.eventType().equals("ASSIGNED")).count());
        assertEquals(0, history.stream().filter(e -> e.eventType().equals("REASSIGNED")).count());
    }

    @Test
    void authorizedStaffReplyTakesOverFromOwnerAndOwnerCanReplyBack() {
        grant(owner);
        var r = new CreateStaffSupportConversationRequest();
        r.setCustomerUserId(customer.getId());
        r.setSubject("Venue issue");
        r.setInitialMessage("Owner started support");
        var c = service.createStaffConversation(owner.getUsername(), r);
        Long venueId =
                new TransactionTemplate(txManager)
                        .execute(
                                tx ->
                                        conversations
                                                .findById(c.getId())
                                                .orElseThrow()
                                                .getVenue()
                                                .getId());
        service.grantContact(
                admin.getUsername(),
                new SupportContactGrantRequest(
                        staff.getId(),
                        customer.getId(),
                        "Same venue responsibility",
                        venueId,
                        null));
        send(staff, c.getId());
        var moved = service.getEvents(customer.getUsername(), c.getId(), 0, 20).getContent().get(0);
        assertEquals("REASSIGNED", moved.eventType());
        assertEquals(owner.getId(), moved.oldAssigneeId());
        assertEquals(staff.getId(), moved.newAssigneeId());
        assertEquals(
                staff.getId(),
                service.getConversation(customer.getUsername(), c.getId())
                        .getAssignedStaff()
                        .getId());
        send(owner, c.getId());
        assertEquals(
                owner.getId(),
                service.getConversation(customer.getUsername(), c.getId())
                        .getAssignedStaff()
                        .getId());
    }

    @Test
    void unauthorizedOrViewOnlyReplyCannotTakeOver() {
        var c = create();
        send(admin, c.getId());
        assertThrows(ForbiddenException.class, () -> send(staff, c.getId()));
        grant(staff);
        Permission read = new Permission();
        read.setCode("VIEW_SUPPORT");
        when(permissions.findPermissionsByUsername(staff.getUsername())).thenReturn(List.of(read));
        assertThrows(ForbiddenException.class, () -> send(staff, c.getId()));
        assertEquals(
                admin.getId(),
                service.getConversation(customer.getUsername(), c.getId())
                        .getAssignedStaff()
                        .getId());
    }

    @Test
    void failedMessageRollsBackAutomaticHandover() {
        grant(staff);
        grant(second);
        var c = create();
        send(staff, c.getId());
        long before =
                service.getEvents(customer.getUsername(), c.getId(), 0, 20).getTotalElements();
        doThrow(
                        new org.springframework.dao.DataIntegrityViolationException(
                                "Synthetic send failure"))
                .when(messages)
                .saveAndFlush(any(SupportMessage.class));
        try {
            assertThrows(
                    org.springframework.dao.DataIntegrityViolationException.class,
                    () -> send(second, c.getId()));
        } finally {
            reset(messages);
        }
        assertEquals(
                staff.getId(),
                service.getConversation(customer.getUsername(), c.getId())
                        .getAssignedStaff()
                        .getId());
        assertEquals(
                before,
                service.getEvents(customer.getUsername(), c.getId(), 0, 20).getTotalElements());
    }

    @Test
    void concurrentRepliesPersistBothMessagesAndAssignLastReplySender() throws Exception {
        grant(staff);
        grant(second);
        var c = create();
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            List<Future<?>> replies = new ArrayList<>();
            for (User u : List.of(staff, second))
                replies.add(
                        pool.submit(
                                () -> {
                                    start.await();
                                    send(u, c.getId());
                                    return null;
                                }));
            start.countDown();
            for (var f : replies) f.get(15, TimeUnit.SECONDS);
            var all = service.getMessages(customer.getUsername(), c.getId(), 0, 10).getContent();
            assertEquals(3, all.size());
            var last =
                    all.stream()
                            .max(Comparator.comparing(SupportMessageResponse::getId))
                            .orElseThrow();
            assertEquals(
                    last.getSender().getId(),
                    service.getConversation(customer.getUsername(), c.getId())
                            .getAssignedStaff()
                            .getId());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void closedReplyCannotChangeAssignee() {
        grant(staff);
        var c = create();
        send(admin, c.getId());
        status(c.getId(), SupportStatus.CLOSED);
        assertThrows(ConflictException.class, () -> send(staff, c.getId()));
        assertEquals(
                admin.getId(),
                service.getConversation(customer.getUsername(), c.getId())
                        .getAssignedStaff()
                        .getId());
    }

    @Test
    void concurrentClaimHasExactlyOneWinner() throws Exception {
        grant(staff);
        grant(second);
        var c = create();
        var pool = Executors.newFixedThreadPool(2);
        var latch = new CountDownLatch(1);
        try {
            List<Future<Boolean>> attempts = new ArrayList<>();
            for (User u : List.of(staff, second))
                attempts.add(
                        pool.submit(
                                () -> {
                                    latch.await();
                                    try {
                                        assign(u, c.getId(), null);
                                        return true;
                                    } catch (ConflictException e) {
                                        return false;
                                    }
                                }));
            latch.countDown();
            int winners = 0;
            for (var f : attempts) if (f.get(15, TimeUnit.SECONDS)) winners++;
            assertEquals(1, winners);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void closedCanOnlyReopenWithManagementReason() {
        var c = create();
        status(c.getId(), SupportStatus.CLOSED);
        var r = new UpdateSupportConversationStatusRequest();
        r.setStatus(SupportStatus.OPEN);
        assertThrows(
                ForbiddenException.class,
                () -> service.updateStatus(admin.getUsername(), c.getId(), r));
        r.setReason("Recheck case");
        assertEquals(
                SupportStatus.OPEN,
                service.updateStatus(admin.getUsername(), c.getId(), r).getStatus());
    }

    @Test
    void rollbackPreservesAtomicCreateAndEventRecipientsAreScoped() {
        long before = conversations.count();
        var tx = new TransactionTemplate(txManager);
        tx.executeWithoutResult(
                t -> {
                    service.createConversation(customer.getUsername(), request());
                    t.setRollbackOnly();
                });
        assertEquals(before, conversations.count());
        assertTrue(capture.committed.isEmpty());
        var c = create();
        assertEquals(1, capture.committed.size());
        var e = capture.changes.get(capture.changes.size() - 1);
        assertTrue(e.recipients().contains(customer.getUsername()));
        assertTrue(e.recipients().contains(admin.getUsername()));
        assertFalse(e.recipients().contains(staff.getUsername()));
        assertFalse(e.recipients().contains(other.getUsername()));
        assertEquals(c.getId(), e.conversationId());
    }

    @Test
    void messageSaveFailureRollsBackConversationAndAudit() {
        long count = conversations.count(), auditCount = events.count();
        doThrow(
                        new org.springframework.dao.DataIntegrityViolationException(
                                "Synthetic message failure"))
                .when(messages)
                .saveAndFlush(any(SupportMessage.class));
        try {
            assertThrows(
                    org.springframework.dao.DataIntegrityViolationException.class, () -> create());
            assertEquals(count, conversations.count());
            assertEquals(auditCount, events.count());
            assertTrue(capture.committed.isEmpty());
        } finally {
            reset(messages);
        }
    }

    @Test
    void revokedScopeRemovesReadSearchAndSendAccess() {
        grant(staff);
        var c = create();
        assign(staff, c.getId(), null);
        var grant =
                service.grantContact(
                        admin.getUsername(),
                        new SupportContactGrantRequest(
                                second.getId(), customer.getId(), "Temporary support"));
        service.revokeContact(admin.getUsername(), grant);
        assertThrows(
                ForbiddenException.class,
                () -> service.getMessages(second.getUsername(), c.getId(), 0, 10));
        assertTrue(
                service.searchCustomers(second.getUsername(), customer.getUsername(), 0, 10)
                        .isEmpty());
    }

    @Test
    void rejectsBlankMessageBeforeCreatingRows() {
        long before = conversations.count();
        var r = request();
        r.setInitialMessage("  ");
        assertThrows(
                IllegalArgumentException.class,
                () -> service.createConversation(customer.getUsername(), r));
        assertEquals(before, conversations.count());
        assertThrows(
                IllegalArgumentException.class,
                () -> service.getMyConversations(customer.getUsername(), 0, 101));
    }

    @Test
    void policyBGeneralListingDetailHistoryAndViewOnlyMutationsAgree() {
        var view = new Permission();
        view.setCode("VIEW_GENERAL_SUPPORT");
        when(permissions.findPermissionsByUsername(staff.getUsername())).thenReturn(List.of(view));
        long before =
                service.getStaffConversations(staff.getUsername(), SupportStatus.OPEN, 0, 1)
                        .getTotalElements();
        var one = create();
        var two = service.createConversation(other.getUsername(), request());
        var listing = service.getStaffConversations(staff.getUsername(), SupportStatus.OPEN, 0, 1);
        assertEquals(before + 2, listing.getTotalElements());
        assertEquals(1, listing.getContent().size());
        for (Long id : List.of(one.getId(), two.getId())) {
            assertEquals(id, service.getConversation(staff.getUsername(), id).getId());
            assertEquals(1, service.getMessages(staff.getUsername(), id, 0, 10).getTotalElements());
            assertFalse(service.getEvents(staff.getUsername(), id, 0, 10).isEmpty());
            assertThrows(ForbiddenException.class, () -> send(staff, id));
            assertThrows(ForbiddenException.class, () -> assign(staff, id, null));
            var status = new UpdateSupportConversationStatusRequest();
            status.setStatus(SupportStatus.RESOLVED);
            assertThrows(
                    ForbiddenException.class,
                    () -> service.updateStatus(staff.getUsername(), id, status));
        }
        when(permissions.findPermissionsByUsername(staff.getUsername())).thenReturn(List.of());
        assertThrows(
                ForbiddenException.class,
                () -> service.getStaffConversations(staff.getUsername(), null, 0, 10));
        assertThrows(
                ForbiddenException.class,
                () -> service.getConversation(staff.getUsername(), one.getId()));
        assertThrows(
                ForbiddenException.class,
                () -> service.getMessages(staff.getUsername(), one.getId(), 0, 10));
        assertThrows(
                ForbiddenException.class,
                () -> service.getEvents(staff.getUsername(), one.getId(), 0, 10));
    }

    @Test
    void policyBScopedOwnerAndStaffQueriesAgreeWithDetail() {
        grant(owner);
        var request = new CreateStaffSupportConversationRequest();
        request.setCustomerUserId(customer.getId());
        request.setSubject("Scoped fixture");
        request.setInitialMessage("Hello");
        var c = service.createStaffConversation(owner.getUsername(), request);
        var grant =
                new SupportContactGrantRequest(
                        staff.getId(), customer.getId(), "Scoped fixture", c.getVenueId(), null);
        Long id = service.grantContact(admin.getUsername(), grant);
        for (User op : List.of(owner, staff, admin)) {
            assertTrue(
                    service
                            .getStaffConversations(op.getUsername(), null, 0, 100)
                            .getContent()
                            .stream()
                            .anyMatch(v -> v.getId().equals(c.getId())));
            assertEquals(c.getId(), service.getConversation(op.getUsername(), c.getId()).getId());
            assertFalse(service.getMessages(op.getUsername(), c.getId(), 0, 10).isEmpty());
            assertFalse(service.getEvents(op.getUsername(), c.getId(), 0, 10).isEmpty());
        }
        service.revokeContact(admin.getUsername(), id);
        assertTrue(service.getStaffConversations(staff.getUsername(), null, 0, 100).isEmpty());
        assertThrows(
                ForbiddenException.class,
                () -> service.getConversation(staff.getUsername(), c.getId()));
    }

    void explicitPermissions(User u, String... codes) {
        when(permissions.findPermissionsByUsername(u.getUsername()))
                .thenReturn(
                        Arrays.stream(codes)
                                .map(
                                        code -> {
                                            var permission = new Permission();
                                            permission.setCode(code);
                                            return permission;
                                        })
                                .toList());
    }

    CreateStaffSupportConversationRequest staffRequest() {
        var r = new CreateStaffSupportConversationRequest();
        r.setCustomerUserId(customer.getId());
        r.setSubject("Security fixture");
        r.setInitialMessage("Initial public message");
        return r;
    }

    void assertCreateDeniedWithoutSideEffects(User actor) {
        long cs = conversations.count(), ms = messages.count(), es = events.count();
        capture.changes.clear();
        capture.committed.clear();
        capture.emails.clear();
        assertThrows(
                ForbiddenException.class,
                () -> service.createStaffConversation(actor.getUsername(), staffRequest()));
        assertEquals(cs, conversations.count());
        assertEquals(ms, messages.count());
        assertEquals(es, events.count());
        assertTrue(capture.changes.isEmpty());
        assertTrue(capture.committed.isEmpty());
        assertTrue(capture.emails.isEmpty());
    }

    @Test
    void assignedStaffCanContactBookedCustomerWithoutGrant() {
        var venue = new Venue();
        venue.setOwner(owner);
        venue.setName("Assigned venue");
        venue.setAddress("Fixture");
        Long venueId = venues.saveAndFlush(venue).getId();
        when(contracts.hasEmploymentHistory(staff.getId())).thenReturn(true);
        when(contracts.staffVenues(staff.getId())).thenReturn(List.of(venueId));
        explicitPermissions(staff, "MANAGE_SUPPORT");

        var conversation = service.createStaffConversation(staff.getUsername(), staffRequest());
        assertEquals(venueId, conversation.getVenueId());
        assertEquals(
                conversation.getId(),
                service.getConversation(staff.getUsername(), conversation.getId()).getId());

        when(contracts.staffVenues(staff.getId())).thenReturn(List.of());
        assertCreateDeniedWithoutSideEffects(staff);
        assertThrows(
                ForbiddenException.class,
                () -> service.getConversation(staff.getUsername(), conversation.getId()));
    }

    @Test
    void bookedCustomerInTwoVenuesUsesSelectedDetailAndLosesAccessWhenAssignmentEnds() {
        var venueIds =
                new TransactionTemplate(txManager)
                        .execute(
                                tx -> {
                                    var sport = new Sport();
                                    sport.setName("Support fixture");
                                    sport.setDefaultMatchDurationMinutes(60);
                                    entityManager.persist(sport);
                                    var slot = new TimeSlot();
                                    slot.setStartTime(java.time.LocalTime.of(8, 0));
                                    slot.setEndTime(java.time.LocalTime.of(9, 0));
                                    entityManager.persist(slot);
                                    var booking = new Booking();
                                    booking.setUser(
                                            entityManager.getReference(
                                                    User.class, customer.getId()));
                                    booking.setBookingCode(UUID.randomUUID().toString());
                                    booking.setBookingDate(java.time.LocalDate.now());
                                    booking.setSubtotal(java.math.BigDecimal.ZERO);
                                    booking.setTotalAmount(java.math.BigDecimal.ZERO);
                                    var createdAt = booking.getBookingDate().atStartOfDay();
                                    booking.setCreatedAt(createdAt);
                                    booking.setUpdatedAt(createdAt);
                                    entityManager.persist(booking);
                                    var ids = new ArrayList<Long>();
                                    for (String name : List.of("Venue A", "Venue B")) {
                                        var venue = new Venue();
                                        venue.setName(name);
                                        venue.setAddress("Fixture");
                                        venue.setOwner(
                                                entityManager.getReference(
                                                        User.class, owner.getId()));
                                        entityManager.persist(venue);
                                        var court = new Court();
                                        court.setName(name);
                                        court.setVenue(venue);
                                        court.setSport(sport);
                                        entityManager.persist(court);
                                        var detail = new BookingDetail();
                                        detail.setBooking(booking);
                                        detail.setBookingDate(booking.getBookingDate());
                                        detail.setCourt(court);
                                        detail.setTimeSlot(slot);
                                        detail.setUnitPrice(java.math.BigDecimal.ZERO);
                                        detail.setCreatedAt(createdAt);
                                        entityManager.persist(detail);
                                        ids.add(venue.getId());
                                    }
                                    return ids;
                                });
        when(contracts.hasEmploymentHistory(staff.getId())).thenReturn(true);
        when(contracts.staffVenues(staff.getId())).thenReturn(venueIds);
        var liveScope = new ContractScope(jdbc);
        when(contracts.customerAtVenue(anyLong(), anyLong()))
                .thenAnswer(
                        call ->
                                liveScope.customerAtVenue(
                                        call.getArgument(0), call.getArgument(1)));
        explicitPermissions(staff, "MANAGE_SUPPORT");
        var request = staffRequest();
        assertEquals(
                venueIds,
                service.customerVenues(staff.getUsername(), customer.getId()).stream()
                        .map(SupportService.CustomerVenue::id)
                        .toList());
        assertThrows(
                IllegalArgumentException.class,
                () -> service.createStaffConversation(staff.getUsername(), request));
        request.setVenueId(venueIds.getLast());
        var conversation = service.createStaffConversation(staff.getUsername(), request);
        assertEquals(venueIds.getLast(), conversation.getVenueId());
        assertEquals(
                1,
                service.getStaffConversations(staff.getUsername(), null, 0, 10).getTotalElements());
        when(contracts.staffVenues(staff.getId())).thenReturn(List.of(venueIds.getFirst()));
        assertFalse(
                service.searchCustomers(staff.getUsername(), customer.getUsername(), 0, 10)
                        .isEmpty());
        assertTrue(service.getStaffConversations(staff.getUsername(), null, 0, 10).isEmpty());
        assertThrows(
                ForbiddenException.class,
                () -> service.getConversation(staff.getUsername(), conversation.getId()));
        assertThrows(
                ForbiddenException.class,
                () ->
                        service.sendMessage(
                                staff.getUsername(),
                                conversation.getId(),
                                new SendSupportMessageRequest()));
        assertThrows(
                ForbiddenException.class,
                () -> service.createStaffConversation(staff.getUsername(), request));
        assertEquals(
                conversation.getId(),
                service.getConversation(customer.getUsername(), conversation.getId()).getId());
    }

    @Test
    void pb01ScopedManageCannotWriteGeneralWithGeneralViewOnly() {
        service.grantContact(
                admin.getUsername(),
                new SupportContactGrantRequest(staff.getId(), customer.getId(), "Generic grant"));
        explicitPermissions(staff, "VIEW_GENERAL_SUPPORT", "MANAGE_SUPPORT");
        assertCreateDeniedWithoutSideEffects(staff);
    }

    @Test
    void pb01GeneralManageCannotWriteScopedWithScopedViewOnly() {
        var venue = new Venue();
        venue.setOwner(owner);
        venue.setName("Scope");
        venue.setAddress("Fixture");
        Long vid = venues.saveAndFlush(venue).getId();
        service.grantContact(
                admin.getUsername(),
                new SupportContactGrantRequest(
                        staff.getId(), customer.getId(), "Scoped grant", vid, null));
        explicitPermissions(staff, "MANAGE_GENERAL_SUPPORT", "VIEW_SUPPORT");
        assertCreateDeniedWithoutSideEffects(staff);
    }

    @Test
    void pb01MatchingGeneralAndScopedManageAndAdminMayCreate() {
        explicitPermissions(staff, "MANAGE_GENERAL_SUPPORT");
        var general = service.createStaffConversation(staff.getUsername(), staffRequest());
        assertNull(general.getVenueId());
        assertNull(general.getTournamentId());
        var venue = new Venue();
        venue.setOwner(owner);
        venue.setName("Scope");
        venue.setAddress("Fixture");
        Long vid = venues.saveAndFlush(venue).getId();
        service.grantContact(
                admin.getUsername(),
                new SupportContactGrantRequest(
                        staff.getId(), customer.getId(), "Scoped grant", vid, null));
        explicitPermissions(staff, "MANAGE_SUPPORT");
        assertEquals(
                vid,
                service.createStaffConversation(staff.getUsername(), staffRequest()).getVenueId());
        assertNotNull(service.createStaffConversation(admin.getUsername(), staffRequest()).getId());
    }

    @Test
    void pb01OwnerStaffCannotBypassOwnershipWithGeneralManage() {
        grant(owner);
        var request = staffRequest();
        assertNotNull(service.createStaffConversation(owner.getUsername(), request).getId());
        new TransactionTemplate(txManager)
                .executeWithoutResult(
                        tx -> {
                            var u = users.findById(owner.getId()).orElseThrow();
                            var role = roles.findByName("STAFF").orElseThrow();
                            var link = new UserRole();
                            link.setId(new UserRoleId(u.getId(), role.getId()));
                            link.setUser(u);
                            link.setRole(role);
                            userRoles.save(link);
                            venues.findAll().stream()
                                    .filter(v -> v.getOwner().getId().equals(owner.getId()))
                                    .forEach(v -> v.setOwner(admin));
                        });
        explicitPermissions(owner, "MANAGE_GENERAL_SUPPORT", "MANAGE_SUPPORT");
        assertCreateDeniedWithoutSideEffects(owner);
    }
}
