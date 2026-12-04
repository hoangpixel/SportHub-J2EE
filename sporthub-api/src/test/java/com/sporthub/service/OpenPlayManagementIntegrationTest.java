package com.sporthub.service;

import com.sporthub.entity.*;
import com.sporthub.repository.UserRepository;
import com.sporthub.exception.*;
import org.junit.jupiter.api.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import java.util.*;
import java.time.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OpenPlayManagementIntegrationTest extends OpenPlayServiceIntegrationTest {
    OpenPlayManagementService management;
    ContractScope contracts;
    UserRepository users;
    Authentication admin, owner, other, staff, customer;

    Authentication actor(String name, long id, String role) {
        User user = new User();
        user.setId(id);
        user.setUsername(name);
        Role r = new Role();
        r.setName(role);
        UserRole link = new UserRole();
        link.setRole(r);
        user.setUserRoles(List.of(link));
        when(users.findWithRolesByUsername(name)).thenReturn(Optional.of(user));
        return new UsernamePasswordAuthenticationToken(name, "", List.of());
    }

    @BeforeEach
    void managementSetup() {
        management = context.getBean(OpenPlayManagementService.class);
        users = context.getBean(UserRepository.class);
        contracts = context.getBean(ContractScope.class);
        admin = actor("admin", 4, "ADMIN");
        owner = actor("owner", 1, "OWNER");
        other = actor("other", 9, "OWNER");
        staff = actor("staff", 2, "STAFF");
        customer = actor("customer", 3, "USER");
        when(contracts.staffVenues(2)).thenReturn(List.of(1L));
    }

    long session() {
        return service.publish(1, request(4, 2)).id();
    }

    @Test
    void adminOwnerStaffScopesApplyToEveryReadAndClose() {
        long id = session();
        assertEquals(1, management.list(admin, null, null, null, "", "", 0, 12).getTotalElements());
        assertEquals(1, management.list(owner, null, null, null, "", "", 0, 12).getTotalElements());
        assertEquals(0, management.list(other, null, null, null, "", "", 0, 12).getTotalElements());
        assertThrows(ResourceNotFoundException.class, () -> management.detail(id, other));
        assertThrows(ResourceNotFoundException.class, () -> management.participants(id, other));
        assertThrows(ResourceNotFoundException.class, () -> management.close(id, "Lý do", other));
        assertFalse(management.detail(id, staff).canClose());
        assertEquals(1, management.list(staff, null, null, null, "", "", 0, 12).getTotalElements());
        assertThrows(ForbiddenException.class, () -> management.close(id, "Lý do", staff));
        when(contracts.staffVenues(2)).thenReturn(List.of());
        assertEquals(0, management.list(staff, null, null, null, "", "", 0, 12).getTotalElements());
        assertThrows(ResourceNotFoundException.class, () -> management.detail(id, staff));
        assertThrows(ResourceNotFoundException.class, () -> management.participants(id, staff));
        assertThrows(ForbiddenException.class, () -> management.detail(id, customer));
        assertThrows(ForbiddenException.class, () -> management.courts(customer));
    }

    @Test
    void closeStoresAuditRetainsParticipantsAndDoesNotChangeBooking() {
        long id = session();
        service.participate(id, 2, true);
        assertThrows(IllegalArgumentException.class, () -> management.close(id, "  ", admin));
        var closed = management.close(id, "  Sân cần bảo trì  ", admin).session();
        assertEquals("CLOSED", closed.effectiveStatus());
        assertEquals("Sân cần bảo trì", closed.closedReason());
        assertEquals(4L, closed.closedByUserId());
        assertNotNull(closed.closedAt());
        assertFalse(service.get(id, 2L).canJoin());
        assertFalse(service.get(id, 2L).canLeave());
        assertTrue(service.get(id, 2L).joined());
        assertEquals(1, management.participants(id, admin).size());
        assertEquals(
                "CONFIRMED",
                jdbc.queryForObject("SELECT status FROM bookings WHERE id=10", String.class));
        assertThrows(ConflictException.class, () -> service.participate(id, 3, true));
        var retry = management.close(id, "Different retry", owner).session();
        assertEquals(closed.closedAt(), retry.closedAt());
        assertEquals(4L, retry.closedByUserId());
        assertEquals(closed.closedReason(), retry.closedReason());
    }

    @Test
    void serverFiltersPagingAndEffectiveStatusSharePublicLogic() {
        long id = session();
        assertEquals(
                1, management.list(admin, 1L, 2L, day, "OPEN", "host", 0, 1).getTotalElements());
        assertEquals(0, management.list(admin, 2L, null, null, "", "", 0, 1).getTotalElements());
        assertEquals(
                0,
                management
                        .list(admin, null, null, day.plusDays(1), "", "", 0, 1)
                        .getTotalElements());
        assertEquals(0, management.list(admin, null, null, null, "", "%", 0, 1).getTotalElements());
        assertTrue(management.list(admin, null, null, null, "", "", 1, 1).isEmpty());
        jdbc.update(
                "UPDATE open_play_sessions SET join_deadline=?", LocalDateTime.now().minusDays(1));
        assertEquals("EXPIRED", service.get(id, null).effectiveStatus());
        assertEquals(
                1,
                management.list(admin, null, null, null, "EXPIRED", "", 0, 12).getTotalElements());
        jdbc.update("UPDATE open_play_sessions SET end_at=?", LocalDateTime.now().minusDays(1));
        assertEquals("ENDED", management.detail(id, admin).session().effectiveStatus());
        jdbc.update("UPDATE bookings SET status='CANCELLED'");
        assertEquals("CANCELLED", service.get(id, null).effectiveStatus());
        assertThrows(ConflictException.class, () -> service.participate(id, 2, true));
    }

    @Test
    void publicJsonHidesBookingIdentifiersButManagementDetailIncludesThem() throws Exception {
        long id = session();
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        var publicJson = mapper.valueToTree(service.get(id, null));
        assertFalse(publicJson.has("bookingId"));
        assertFalse(publicJson.has("bookingCode"));
        var controller = new com.sporthub.controller.OpenPlayManagementController(management);
        var json = mapper.valueToTree(controller.detail(id, admin));
        assertEquals(10, json.path("session").path("bookingId").asLong());
        assertEquals("BOOK10", json.path("session").path("bookingCode").asText());
        assertEquals("Kèo cầu lông", json.path("session").path("title").asText());
    }

    @Test
    void simultaneousCloseAndJoinRetainOnlyParticipantsAdmittedBeforeClosure() throws Exception {
        long id = session();
        var gate = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var closing =
                    pool.submit(
                            () -> {
                                gate.await();
                                return management.close(id, "Đóng để nghiệm thu", admin);
                            });
            var joining =
                    pool.submit(
                            () -> {
                                gate.await();
                                try {
                                    return service.participate(id, 2, true).joined();
                                } catch (ConflictException expected) {
                                    return false;
                                }
                            });
            gate.countDown();
            closing.get(15, TimeUnit.SECONDS);
            boolean admitted = joining.get(15, TimeUnit.SECONDS);
            assertEquals(admitted ? 1 : 0, management.participants(id, admin).size());
            assertEquals("CLOSED", service.get(id, null).effectiveStatus());
            assertThrows(ConflictException.class, () -> service.participate(id, 3, true));
        } finally {
            pool.shutdownNow();
        }
    }

    OpenPlayManagementService.GuestInput guest(String phone) {
        return new OpenPlayManagementService.GuestInput(
                UUID.randomUUID().toString(), "Nguyễn Văn An", phone, "Liên hệ tại sân");
    }

    @Test
    void directGuestsShareSeatsWithAccountsAndRemovalKeepsAudit() {
        long id = session();
        var g = management.addGuest(id, guest("0901234567"), staff);
        assertEquals("Nguyễn Văn An", g.name());
        assertEquals(2, g.addedBy());
        assertEquals(1, service.get(id, null).directGuests());
        assertEquals(1, service.get(id, null).remainingSlots());
        service.participate(id, 3, true);
        assertEquals("FULL", service.get(id, null).effectiveStatus());
        assertEquals(4, service.get(id, null).participants());
        assertEquals(
                1, management.list(admin, null, null, null, "FULL", "", 0, 12).getTotalElements());
        assertThrows(
                ConflictException.class, () -> management.addGuest(id, guest("0912345678"), owner));
        var removed = management.removeGuest(id, g.id(), "Khách đổi kế hoạch", staff);
        assertEquals(2L, removed.removedBy());
        assertNotNull(removed.removedAt());
        assertEquals("Khách đổi kế hoạch", removed.removalReason());
        assertEquals(1, service.get(id, null).remainingSlots());
        assertEquals(1, service.get(id, null).joinedAccounts());
        assertEquals(0, service.get(id, null).directGuests());
        assertEquals(1, management.guests(id, admin).size());
        assertEquals(
                removed.removedAt(),
                management.removeGuest(id, g.id(), "Lệnh lặp", owner).removedAt());
        assertEquals(
                "CONFIRMED",
                jdbc.queryForObject("SELECT status FROM bookings WHERE id=10", String.class));
    }

    @Test
    void guestsAreScopedForEveryEndpointIncludingAssignedStaff() {
        long id = session();
        var g = management.addGuest(id, guest("0901234567"), owner);
        assertTrue(management.detail(id, staff).canManageGuests());
        assertThrows(ResourceNotFoundException.class, () -> management.guests(id, other));
        assertThrows(
                ResourceNotFoundException.class,
                () -> management.addGuest(id, guest("0912345678"), other));
        assertThrows(
                ResourceNotFoundException.class,
                () -> management.removeGuest(id, g.id(), "Không hợp lệ", other));
        assertThrows(ForbiddenException.class, () -> management.guests(id, customer));
        assertThrows(
                ForbiddenException.class,
                () -> management.addGuest(id, guest("0912345678"), customer));
        assertThrows(
                ForbiddenException.class,
                () -> management.removeGuest(id, g.id(), "Không hợp lệ", customer));
        when(contracts.staffVenues(2)).thenReturn(List.of());
        assertThrows(ResourceNotFoundException.class, () -> management.guests(id, staff));
        assertThrows(
                ResourceNotFoundException.class,
                () -> management.addGuest(id, guest("0912345678"), staff));
        assertThrows(
                ResourceNotFoundException.class,
                () -> management.removeGuest(id, g.id(), "Mất phân công", staff));
    }

    @Test
    void guestPhoneNormalizationDuplicateAndCommandRetryCannotConsumeTwoSeats() {
        long id = session();
        var input = guest("+84 901 234 567");
        var first = management.addGuest(id, input, owner);
        assertEquals("0901234567", first.phone());
        assertEquals(first.id(), management.addGuest(id, input, owner).id());
        assertEquals(1, service.get(id, null).directGuests());
        assertThrows(
                ConflictException.class,
                () -> management.addGuest(id, guest("0901.234.567"), owner));
        assertThrows(
                ConflictException.class,
                () ->
                        management.addGuest(
                                id,
                                new OpenPlayManagementService.GuestInput(
                                        input.commandId(),
                                        "Người khác",
                                        "0912345678",
                                        input.notes()),
                                owner));
        management.removeGuest(id, first.id(), "Khách rời", owner);
        assertNotNull(management.addGuest(id, input, owner).removedAt());
        assertEquals(0, service.get(id, null).directGuests());
        var next = management.addGuest(id, guest("0901234567"), owner);
        assertNotEquals(first.id(), next.id());
        assertEquals(2, management.guests(id, owner).size());
    }

    @Test
    void onlineAccountAndDirectGuestCompeteForExactlyOneFinalSeat() throws Exception {
        long id = service.publish(1, request(3, 2)).id();
        var gate = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var online =
                    pool.submit(
                            () -> {
                                gate.await();
                                try {
                                    service.participate(id, 3, true);
                                    return true;
                                } catch (ConflictException e) {
                                    return false;
                                }
                            });
            var direct =
                    pool.submit(
                            () -> {
                                gate.await();
                                try {
                                    management.addGuest(id, guest("0901234567"), staff);
                                    return true;
                                } catch (ConflictException e) {
                                    return false;
                                }
                            });
            gate.countDown();
            assertEquals(
                    1,
                    (online.get(15, TimeUnit.SECONDS) ? 1 : 0)
                            + (direct.get(15, TimeUnit.SECONDS) ? 1 : 0));
            assertEquals(0, service.get(id, null).remainingSlots());
            assertEquals(3, service.get(id, null).participants());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void guestGuardsRejectClosedExpiredPendingAndCancelledSessions() {
        long id = session();
        var g = management.addGuest(id, guest("0901234567"), owner);
        jdbc.update("UPDATE bookings SET status='PENDING'");
        assertThrows(
                ConflictException.class, () -> management.addGuest(id, guest("0912345678"), staff));
        jdbc.update("UPDATE bookings SET status='CANCELLED'");
        assertThrows(
                ConflictException.class, () -> management.addGuest(id, guest("0912345678"), staff));
        assertThrows(
                ConflictException.class, () -> management.removeGuest(id, g.id(), "Hủy", owner));
        jdbc.update("UPDATE bookings SET status='CONFIRMED'");
        jdbc.update(
                "UPDATE open_play_sessions SET join_deadline=?", LocalDateTime.now().minusDays(1));
        assertThrows(
                ConflictException.class, () -> management.addGuest(id, guest("0912345678"), staff));
        assertThrows(
                ConflictException.class,
                () -> management.removeGuest(id, g.id(), "Trễ hạn", owner));
        jdbc.update("UPDATE open_play_sessions SET join_deadline=?", day.atTime(17, 30));
        management.close(id, "Dừng buổi chơi", admin);
        assertThrows(
                ConflictException.class, () -> management.addGuest(id, guest("0912345678"), staff));
        assertThrows(
                ConflictException.class,
                () -> management.removeGuest(id, g.id(), "Đã đóng", staff));
        assertEquals(1, management.guests(id, admin).size());
    }

    @Test
    void invalidGuestInputAndMissingRemovalReasonNeverChangeSeats() {
        long id = session();
        assertThrows(
                IllegalArgumentException.class, () -> management.addGuest(id, guest("123"), staff));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        management.addGuest(
                                id,
                                new OpenPlayManagementService.GuestInput(
                                        UUID.randomUUID().toString(), " ", "0901234567", null),
                                owner));
        var g = management.addGuest(id, guest("0901234567"), staff);
        assertThrows(
                IllegalArgumentException.class,
                () -> management.removeGuest(id, g.id(), " ", staff));
        assertEquals(1, service.get(id, null).directGuests());
    }

    @Test
    void publicSessionsExposeCountsButNeverGuestContactInformation() throws Exception {
        long id = session();
        management.addGuest(id, guest("0901234567"), staff);
        String json =
                new com.fasterxml.jackson.databind.ObjectMapper()
                        .findAndRegisterModules()
                        .writeValueAsString(service.get(id, null));
        assertTrue(json.contains("directGuests"));
        assertFalse(json.contains("0901234567"));
        assertFalse(json.contains("Nguyễn Văn An"));
        assertTrue(management.participants(id, admin).isEmpty());
    }
}
