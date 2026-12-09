package com.sporthub.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.sporthub.dto.request.*;
import com.sporthub.dto.response.SupportConversationResponse;
import com.sporthub.entity.*;
import com.sporthub.enums.*;
import com.sporthub.event.*;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.repository.*;
import com.sporthub.service.mail.*;
import com.sporthub.service.supportmail.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.transaction.*;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.*;

@DataJpaTest(
        properties = {
            "spring.jpa.hibernate.ddl-auto=create-drop",
            "spring.sql.init.mode=never",
            "spring.jpa.show-sql=false",
            "logging.level.root=ERROR",
            "logging.level.org.hibernate.SQL=OFF",
            "logging.level.com.sporthub.service.supportmail=WARN",
            "notifications.support-email.enabled=true"
        },
        showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY)
@Import({
    SupportService.class,
    SupportVisibilityRepository.class,
    SupportAccessPolicy.class,
    SupportEmailRecipientResolver.class,
    SupportEmailNotificationListener.class,
    SupportEmailIntegrationTest.Config.class
})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ExtendWith(OutputCaptureExtension.class)
class SupportEmailIntegrationTest {
    static class QueueExecutor implements Executor {
        final Queue<Runnable> tasks = new ConcurrentLinkedQueue<>();
        boolean reject;

        public void execute(Runnable task) {
            if (reject) throw new RejectedExecutionException("synthetic-private-queue-detail");
            tasks.add(task);
        }

        void drain() {
            for (Runnable task; (task = tasks.poll()) != null; ) task.run();
        }
    }

    static class Capture {
        final List<SupportEmailNotificationEvent> events = new CopyOnWriteArrayList<>();

        @EventListener
        public void receive(SupportEmailNotificationEvent e) {
            events.add(e);
        }
    }

    @TestConfiguration
    static class Config {
        @Bean("supportEmailExecutor")
        QueueExecutor queue() {
            return new QueueExecutor();
        }

        @Bean
        SupportEmailDeduplicator deduplicator() {
            return new SupportEmailDeduplicator(
                    Clock.fixed(Instant.parse("2030-01-01T00:00:00Z"), ZoneOffset.UTC),
                    10_000,
                    Duration.ofHours(24));
        }

        @Bean
        Capture capture() {
            return new Capture();
        }
    }

    @Autowired SupportService support;
    @Autowired SupportEmailRecipientResolver resolver;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired UserRoleRepository userRoles;
    @Autowired SupportConversationRepository conversations;
    @Autowired SupportMessageRepository messages;
    @Autowired SupportConversationEventRepository audits;
    @Autowired SupportContactGrantRepository grants;
    @Autowired PlatformTransactionManager manager;
    @Autowired ApplicationEventPublisher publisher;
    @Autowired QueueExecutor queue;
    @Autowired Capture capture;
    @Autowired jakarta.persistence.EntityManager em;
    @Autowired DataSource dataSource;
    @MockBean MailService mail;
    @MockBean PermissionRepository permissions;
    @MockBean ContractScope contracts;
    User customer, admin, staff;

    <T> T tx(java.util.function.Supplier<T> work) {
        return new TransactionTemplate(manager).execute(status -> work.get());
    }

    @BeforeEach
    void setup() throws Exception {
        try (var connection = dataSource.getConnection()) {
            assertEquals("H2", connection.getMetaData().getDatabaseProductName());
        }
        queue.reject = false;
        queue.tasks.clear();
        capture.events.clear();
        var manage = new Permission();
        manage.setCode("MANAGE_SUPPORT");
        when(permissions.findPermissionsByUsername(anyString())).thenReturn(List.of(manage));
        doAnswer(
                        call -> {
                            assertFalse(
                                    TransactionSynchronizationManager.isActualTransactionActive(),
                                    "SMTP cannot hold a DB transaction");
                            return null;
                        })
                .when(mail)
                .sendText(anyString(), anyString(), anyString());
        customer = user("USER");
        admin = user("ADMIN");
        staff = user("STAFF");
    }

    @AfterEach
    void cleanup() {
        queue.tasks.clear();
        tx(
                () -> {
                    grants.deleteAllInBatch();
                    messages.deleteAllInBatch();
                    audits.deleteAllInBatch();
                    conversations.deleteAllInBatch();
                    userRoles.deleteAllInBatch();
                    users.deleteAllInBatch();
                    return null;
                });
    }

    User user(String role) {
        return tx(
                () -> {
                    Role r =
                            roles.findByName(role)
                                    .orElseGet(
                                            () -> {
                                                var value = new Role();
                                                value.setName(role);
                                                return roles.save(value);
                                            });
                    var u = new User();
                    u.setUsername("mail" + UUID.randomUUID().toString().replace("-", ""));
                    u.setEmail(u.getUsername() + "@example.invalid");
                    users.saveAndFlush(u);
                    var ur = new UserRole();
                    ur.setId(new UserRoleId(u.getId(), r.getId()));
                    ur.setUser(u);
                    ur.setRole(r);
                    userRoles.saveAndFlush(ur);
                    return u;
                });
    }

    CreateSupportConversationRequest request() {
        var r = new CreateSupportConversationRequest();
        r.setSubject("private-subject-must-not-email");
        r.setInitialMessage("private-message-and-token-must-not-email");
        return r;
    }

    SupportConversationResponse create() {
        return support.createConversation(customer.getUsername(), request());
    }

    Long grant() {
        var general = new Permission();
        general.setCode("MANAGE_GENERAL_SUPPORT");
        var scoped = new Permission();
        scoped.setCode("MANAGE_SUPPORT");
        when(permissions.findPermissionsByUsername(staff.getUsername()))
                .thenReturn(List.of(general, scoped));
        return support.grantContact(
                admin.getUsername(),
                new SupportContactGrantRequest(
                        staff.getId(), customer.getId(), "private-internal-grant-reason"));
    }

    Long reply(User sender, Long id) {
        var r = new SendSupportMessageRequest();
        r.setContent("private-reply-and-token-must-not-email");
        return support.sendMessage(sender.getUsername(), id, r).getId();
    }

    SupportConversationResponse acknowledged() {
        var c = create();
        queue.drain();
        clearInvocations(mail);
        capture.events.clear();
        return c;
    }

    void republish(SupportEmailNotificationEvent event) {
        tx(
                () -> {
                    publisher.publishEvent(event);
                    return null;
                });
    }

    @Test
    void receiptQueuesOnlyAfterCommitAndUsesSafeUtf8Text() {
        var outer = new TransactionTemplate(manager);
        var c =
                outer.execute(
                        status -> {
                            var created = create();
                            assertTrue(queue.tasks.isEmpty());
                            verifyNoInteractions(mail);
                            return created;
                        });
        assertEquals(2, queue.tasks.size());
        verifyNoInteractions(mail);
        queue.drain();
        verify(mail)
                .sendText(
                        eq(customer.getEmail()),
                        eq("SportHub - Đã tiếp nhận yêu cầu hỗ trợ"),
                        argThat(
                                body ->
                                        body.contains("#" + c.getId())
                                                && body.contains("đăng nhập SportHub")
                                                && !body.contains("private-")
                                                && !body.contains(customer.getEmail())));
        assertEquals(
                SupportEmailNotificationEvent.Kind.REQUEST_RECEIVED, capture.events.get(0).kind());
    }

    @Test
    void authorizedPublicReplySendsOneMailToPersistedCustomerNotOperator() {
        grant();
        var c = acknowledged();
        Long id = reply(staff, c.getId());
        verifyNoInteractions(mail);
        assertEquals(1, queue.tasks.size());
        queue.drain();
        verify(mail)
                .sendText(
                        eq(customer.getEmail()),
                        eq("SportHub - Yêu cầu hỗ trợ có phản hồi mới"),
                        argThat(b -> !b.contains("private-")));
        assertEquals(id, capture.events.get(0).messageId());
    }

    @Test
    void rollbackOfCreateDiscardsNotificationEvenWhenIntentWasPublished() {
        long before = conversations.count();
        new TransactionTemplate(manager)
                .executeWithoutResult(
                        status -> {
                            create();
                            status.setRollbackOnly();
                        });
        assertEquals(2, capture.events.size());
        assertEquals(before, conversations.count());
        assertTrue(queue.tasks.isEmpty());
        queue.drain();
        verifyNoInteractions(mail);
    }

    @Test
    void rollbackOfReplyDiscardsMailAndMessage() {
        var c = acknowledged();
        long before = messages.count();
        new TransactionTemplate(manager)
                .executeWithoutResult(
                        status -> {
                            reply(admin, c.getId());
                            status.setRollbackOnly();
                        });
        assertEquals(before, messages.count());
        assertEquals(1, capture.events.size());
        assertTrue(queue.tasks.isEmpty());
        verifyNoInteractions(mail);
    }

    @Test
    void smtpFailureCannotChangeCommittedSupportAndIsNotRetriedOrLogged(CapturedOutput output) {
        doThrow(new IllegalStateException("private-provider-credential-and-body"))
                .when(mail)
                .sendText(anyString(), anyString(), anyString());
        var c = create();
        var event = capture.events.get(0);
        assertDoesNotThrow(queue::drain);
        assertTrue(conversations.existsById(c.getId()));
        assertEquals(1, messages.count());
        republish(event);
        queue.drain();
        verify(mail, times(2)).sendText(anyString(), anyString(), anyString());
        assertFalse(output.getAll().contains("private-provider-credential-and-body"));
        assertFalse(output.getAll().contains(customer.getEmail()));
    }

    @Test
    void rejectedQueueDoesNotFailCommitAndRetainsSuppression(CapturedOutput output) {
        queue.reject = true;
        var c = assertDoesNotThrow(this::create);
        assertTrue(conversations.existsById(c.getId()));
        queue.reject = false;
        republish(capture.events.get(0));
        queue.drain();
        verifyNoInteractions(mail);
        assertFalse(output.getAll().contains("synthetic-private-queue-detail"));
    }

    @Test
    void duplicateAndConcurrentCommittedEventsReserveOneDispatch() throws Exception {
        create();
        var event = capture.events.get(0);
        var pool = Executors.newFixedThreadPool(4);
        try {
            var futures = new ArrayList<Future<?>>();
            for (int i = 0; i < 16; i++) futures.add(pool.submit(() -> republish(event)));
            for (var future : futures) future.get(10, TimeUnit.SECONDS);
            assertEquals(2, queue.tasks.size());
            queue.drain();
            republish(event);
            queue.drain();
            verify(mail, times(2)).sendText(anyString(), anyString(), anyString());
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void distinctRepliesInOneConversationAreNotDeduplicatedTogether() {
        grant();
        var c = acknowledged();
        reply(staff, c.getId());
        reply(admin, c.getId());
        queue.drain();
        verify(mail, times(2))
                .sendText(
                        eq(customer.getEmail()),
                        eq("SportHub - Yêu cầu hỗ trợ có phản hồi mới"),
                        anyString());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "invalid",
                "One <one@example.invalid>",
                "one@example.invalid,two@example.invalid",
                "one@example.invalid\r\nBcc:other@example.invalid"
            })
    void malformedPersistedRecipientIsSkippedBeforeCallingMailService(String address) {
        create();
        tx(
                () -> {
                    users.findById(customer.getId()).orElseThrow().setEmail(address);
                    return null;
                });
        queue.drain();
        verify(mail).sendText(eq(admin.getEmail()), anyString(), anyString());
        verifyNoMoreInteractions(mail);
    }

    @Test
    void inactiveCustomerIsSkippedAtDispatch() {
        create();
        tx(
                () -> {
                    users.findById(customer.getId()).orElseThrow().setStatus(UserStatus.INACTIVE);
                    return null;
                });
        queue.drain();
        verifyNoInteractions(mail);
    }

    @Test
    void recipientIsReadFromCurrentAccountRatherThanCapturedOrClientEmail() {
        create();
        tx(
                () -> {
                    users.findById(customer.getId())
                            .orElseThrow()
                            .setEmail("current-owner@example.invalid");
                    return null;
                });
        queue.drain();
        verify(mail).sendText(eq("current-owner@example.invalid"), anyString(), anyString());
    }

    @Test
    void missingScopeOrManagePermissionCannotPublishReply() {
        var c = acknowledged();
        assertThrows(ForbiddenException.class, () -> reply(staff, c.getId()));
        grant();
        var read = new Permission();
        read.setCode("VIEW_GENERAL_SUPPORT");
        when(permissions.findPermissionsByUsername(staff.getUsername())).thenReturn(List.of(read));
        assertThrows(ForbiddenException.class, () -> reply(staff, c.getId()));
        assertTrue(capture.events.isEmpty());
        queue.drain();
        verifyNoInteractions(mail);
    }

    @Test
    void revokedGeneralPermissionAfterCommitSuppressesQueuedReply() {
        Long grant = grant();
        var c = acknowledged();
        reply(staff, c.getId());
        support.revokeContact(admin.getUsername(), grant);
        when(permissions.findPermissionsByUsername(staff.getUsername())).thenReturn(List.of());
        queue.drain();
        verifyNoInteractions(mail);
        assertEquals(2, messages.count());
    }

    @Test
    void permissionRemovedAfterCommitSuppressesQueuedReply() {
        grant();
        var c = acknowledged();
        reply(staff, c.getId());
        when(permissions.findPermissionsByUsername(staff.getUsername())).thenReturn(List.of());
        queue.drain();
        verifyNoInteractions(mail);
    }

    @Test
    void deletedMessageCannotNotify() {
        var c = acknowledged();
        Long id = reply(admin, c.getId());
        tx(
                () -> {
                    messages.findById(id).orElseThrow().setDeleted(true);
                    return null;
                });
        queue.drain();
        verifyNoInteractions(mail);
    }

    @Test
    void missingOrMismatchedMessageCannotRedirectNotification() {
        var c = acknowledged();
        Long id = reply(admin, c.getId());
        queue.drain();
        clearInvocations(mail);
        republish(
                new SupportEmailNotificationEvent(
                        SupportEmailNotificationEvent.Kind.PUBLIC_REPLY_RECEIVED,
                        c.getId() + 10000,
                        id));
        republish(
                new SupportEmailNotificationEvent(
                        SupportEmailNotificationEvent.Kind.PUBLIC_REPLY_RECEIVED,
                        c.getId(),
                        Long.MAX_VALUE));
        queue.drain();
        verifyNoInteractions(mail);
    }

    @Test
    void customerFollowupNotifiesAuthorizedOperatorsButInternalEventsDoNotEmail() {
        grant();
        var c = acknowledged();
        var assignment = new AssignSupportConversationRequest();
        assignment.setStaffId(staff.getId());
        support.assignConversation(admin.getUsername(), c.getId(), assignment);
        var status = new UpdateSupportConversationStatusRequest();
        status.setStatus(SupportStatus.RESOLVED);
        status.setReason("private-internal-note");
        support.updateStatus(admin.getUsername(), c.getId(), status);
        support.reopenConversation(customer.getUsername(), c.getId());
        assertTrue(capture.events.isEmpty());
        Long followup = reply(customer, c.getId());
        assertEquals(
                SupportEmailNotificationEvent.Kind.CUSTOMER_MESSAGE_RECEIVED,
                capture.events.get(0).kind());
        tx(
                () -> {
                    publisher.publishEvent(
                            new SupportChangedEvent(c.getId(), List.of(customer.getUsername())));
                    publisher.publishEvent(new SupportMessageCreatedEvent(c.getId(), null));
                    return null;
                });
        republish(
                new SupportEmailNotificationEvent(
                        SupportEmailNotificationEvent.Kind.PUBLIC_REPLY_RECEIVED,
                        c.getId(),
                        followup));
        republish(
                new SupportEmailNotificationEvent(
                        SupportEmailNotificationEvent.Kind.REQUEST_RECEIVED, c.getId(), followup));
        queue.drain();
        verify(mail)
                .sendText(eq(staff.getEmail()), anyString(), argThat(b -> !b.contains("private-")));
        verify(mail).sendText(eq(admin.getEmail()), anyString(), anyString());
        verify(mail, never()).sendText(eq(customer.getEmail()), anyString(), anyString());
    }

    @Test
    void proactiveStaffCreationIsNeitherCustomerReceiptNorReply() {
        var r = new CreateStaffSupportConversationRequest();
        r.setCustomerUserId(customer.getId());
        r.setSubject("private-proactive-subject");
        r.setInitialMessage("private-outreach");
        var c = support.createStaffConversation(admin.getUsername(), r);
        assertTrue(capture.events.isEmpty());
        var first = messages.findFirstMessageId(c.getId());
        for (var kind : SupportEmailNotificationEvent.Kind.values())
            republish(new SupportEmailNotificationEvent(kind, c.getId(), first));
        queue.drain();
        verifyNoInteractions(mail);
    }

    @Test
    void publishingWithoutTransactionDoesNotDispatchWithFallbackDisabled() {
        var c = acknowledged();
        Long id =
                tx(
                        () -> {
                            var m = new SupportMessage();
                            m.setConversation(conversations.findById(c.getId()).orElseThrow());
                            m.setSender(users.findById(admin.getId()).orElseThrow());
                            m.setContent("synthetic-public-reply");
                            return messages.saveAndFlush(m).getId();
                        });
        publisher.publishEvent(
                new SupportEmailNotificationEvent(
                        SupportEmailNotificationEvent.Kind.PUBLIC_REPLY_RECEIVED, c.getId(), id));
        assertEquals(1, capture.events.size());
        assertTrue(queue.tasks.isEmpty());
        verifyNoInteractions(mail);
    }

    @Test
    void newRequestFansOutToEveryAuthorizedAdminAndGeneralStaff() {
        User second = user("ADMIN");
        grant();
        create();
        queue.drain();
        for (User u : List.of(customer, admin, second, staff))
            verify(mail)
                    .sendText(eq(u.getEmail()), anyString(), argThat(b -> !b.contains("private-")));
        verifyNoMoreInteractions(mail);
    }

    @Test
    void unscopedStaffAndOwnerWithoutSupportPermissionAreExcluded() {
        var owner = user("OWNER");
        when(permissions.findPermissionsByUsername(owner.getUsername())).thenReturn(List.of());
        create();
        queue.drain();
        verify(mail).sendText(eq(customer.getEmail()), anyString(), anyString());
        verify(mail).sendText(eq(admin.getEmail()), anyString(), anyString());
        verifyNoMoreInteractions(mail);
    }

    @Test
    void followupsFanOutRegardlessOfAssignee() {
        grant();
        var c = acknowledged();
        assign(c.getId(), staff);
        reply(customer, c.getId());
        reply(customer, c.getId());
        queue.drain();
        verify(mail, times(2)).sendText(eq(staff.getEmail()), anyString(), anyString());
        verify(mail, times(2)).sendText(eq(admin.getEmail()), anyString(), anyString());
        verifyNoMoreInteractions(mail);
    }

    @Test
    void viewOnlyGeneralStaffMayReceiveButUserOnlyMayNot() {
        grant();
        var view = new Permission();
        view.setCode("VIEW_GENERAL_SUPPORT");
        when(permissions.findPermissionsByUsername(staff.getUsername())).thenReturn(List.of(view));
        User other = user("USER");
        create();
        queue.drain();
        verify(mail).sendText(eq(staff.getEmail()), anyString(), anyString());
        verify(mail, never()).sendText(eq(other.getEmail()), anyString(), anyString());
    }

    @Test
    void multipleRolesDoNotDuplicateRecipient() {
        tx(
                () -> {
                    var r = roles.findByName("STAFF").orElseThrow();
                    var link = new UserRole();
                    link.setId(new UserRoleId(admin.getId(), r.getId()));
                    link.setUser(users.findById(admin.getId()).orElseThrow());
                    link.setRole(r);
                    userRoles.saveAndFlush(link);
                    return null;
                });
        create();
        queue.drain();
        verify(mail, times(1)).sendText(eq(admin.getEmail()), anyString(), anyString());
    }

    @Test
    void revokedGeneralPermissionBeforeDispatchExcludesStaffButNotAdmins() {
        Long contact = grant();
        var c = acknowledged();
        reply(customer, c.getId());
        support.revokeContact(admin.getUsername(), contact);
        when(permissions.findPermissionsByUsername(staff.getUsername())).thenReturn(List.of());
        queue.drain();
        verify(mail).sendText(eq(admin.getEmail()), anyString(), anyString());
        verifyNoMoreInteractions(mail);
    }

    @Test
    void removedPermissionExcludesStaffButNotAdmins() {
        grant();
        var c = acknowledged();
        reply(customer, c.getId());
        when(permissions.findPermissionsByUsername(staff.getUsername())).thenReturn(List.of());
        queue.drain();
        verify(mail).sendText(eq(admin.getEmail()), anyString(), anyString());
        verifyNoMoreInteractions(mail);
    }

    @Test
    void inactiveOrInvalidRecipientsDoNotBlockOthers() {
        grant();
        User inactive = user("ADMIN");
        var c = acknowledged();
        reply(customer, c.getId());
        tx(
                () -> {
                    users.findById(inactive.getId()).orElseThrow().setStatus(UserStatus.INACTIVE);
                    users.findById(staff.getId())
                            .orElseThrow()
                            .setEmail("One <one@example.invalid>");
                    return null;
                });
        queue.drain();
        verify(mail).sendText(eq(admin.getEmail()), anyString(), anyString());
        verifyNoMoreInteractions(mail);
    }

    @Test
    void failureOfOneMailboxDoesNotBlockOthersOrLoseMessage() {
        User second = user("ADMIN");
        var c = acknowledged();
        doThrow(new IllegalStateException("synthetic-smtp-failure"))
                .when(mail)
                .sendText(eq(admin.getEmail()), anyString(), anyString());
        Long id = reply(customer, c.getId());
        var event = capture.events.get(0);
        assertDoesNotThrow(queue::drain);
        assertTrue(messages.existsById(id));
        verify(mail).sendText(eq(second.getEmail()), anyString(), anyString());
        republish(event);
        queue.drain();
        verify(mail, times(1)).sendText(eq(admin.getEmail()), anyString(), anyString());
        verify(mail, times(1)).sendText(eq(second.getEmail()), anyString(), anyString());
    }

    @Test
    void rollbackCustomerMessageDoesNotSendToAnyone() {
        grant();
        var c = acknowledged();
        long before = messages.count();
        new TransactionTemplate(manager)
                .executeWithoutResult(
                        status -> {
                            reply(customer, c.getId());
                            status.setRollbackOnly();
                        });
        assertEquals(before, messages.count());
        assertTrue(queue.tasks.isEmpty());
        verifyNoInteractions(mail);
    }

    @Test
    void concurrentReplayFansOutOncePerRecipient() throws Exception {
        grant();
        var c = acknowledged();
        reply(customer, c.getId());
        var event = capture.events.get(0);
        var pool = Executors.newFixedThreadPool(4);
        try {
            var jobs = new ArrayList<Future<?>>();
            for (int i = 0; i < 12; i++) jobs.add(pool.submit(() -> republish(event)));
            for (var job : jobs) job.get(10, TimeUnit.SECONDS);
            assertEquals(1, queue.tasks.size());
            queue.drain();
            verify(mail).sendText(eq(staff.getEmail()), anyString(), anyString());
            verify(mail).sendText(eq(admin.getEmail()), anyString(), anyString());
            verifyNoMoreInteractions(mail);
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    void assign(Long conversationId, User assignee) {
        var r = new AssignSupportConversationRequest();
        r.setStaffId(assignee.getId());
        r.setReason("synthetic-private-handover-reason");
        support.assignConversation(admin.getUsername(), conversationId, r);
    }
}
