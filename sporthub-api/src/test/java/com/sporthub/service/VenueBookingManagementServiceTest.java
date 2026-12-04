package com.sporthub.service;

import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.core.Authentication;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import com.sporthub.exception.ForbiddenException;
import java.time.*;
import java.util.*;

class VenueBookingManagementServiceTest {
    JdbcTemplate jdbc;
    ContractScope scope;
    Authentication actor;
    VenueBookingManagementService service;
    LocalDate day = LocalDate.of(2026, 12, 7);

    @BeforeEach
    void setup() {
        jdbc =
                new JdbcTemplate(
                        new DriverManagerDataSource(
                                "jdbc:h2:mem:grouped_bookings_"
                                        + UUID.randomUUID()
                                        + ";MODE=MySQL;DB_CLOSE_DELAY=-1",
                                "sa",
                                ""));
        scope = mock(ContractScope.class);
        actor = mock(Authentication.class);
        when(scope.venueReadable(actor, 1)).thenReturn(true);
        service = new VenueBookingManagementService(jdbc, scope);
        for (String sql :
                List.of(
                        "CREATE TABLE users(id BIGINT PRIMARY KEY,username VARCHAR(40),status VARCHAR(20))",
                        "CREATE TABLE user_profiles(user_id BIGINT,full_name VARCHAR(100))",
                        "CREATE TABLE venues(id BIGINT PRIMARY KEY,name VARCHAR(100),owner_id BIGINT)",
                        "CREATE TABLE courts(id BIGINT PRIMARY KEY,venue_id BIGINT,name VARCHAR(100))",
                        "CREATE TABLE bookings(id BIGINT PRIMARY KEY,user_id BIGINT,booking_code VARCHAR(40),status VARCHAR(30),subtotal DECIMAL(12,2),discount_amount DECIMAL(12,2),total_amount DECIMAL(12,2),note VARCHAR(500))",
                        "CREATE TABLE time_slots(id BIGINT PRIMARY KEY,start_time TIME,end_time TIME)",
                        "CREATE TABLE booking_details(id BIGINT PRIMARY KEY,booking_id BIGINT,court_id BIGINT,booking_date DATE,time_slot_id BIGINT,unit_price DECIMAL(12,2))"))
            jdbc.execute(sql);
        jdbc.update(
                "INSERT INTO users VALUES(1,'huy','ACTIVE'),(2,'owner','ACTIVE'),(3,'staff','ACTIVE'),(4,'inactive','INACTIVE')");
        jdbc.update("INSERT INTO user_profiles VALUES(1,'Huy Lê')");
        jdbc.update("INSERT INTO venues VALUES(1,'Phú Thọ',2),(2,'Cơ sở khác',4)");
        jdbc.update("INSERT INTO courts VALUES(1,1,'Sân 1'),(2,1,'Sân 2'),(3,2,'Sân ngoài cơ sở')");
        jdbc.update(
                "INSERT INTO bookings VALUES(10,1,'BOOK10','CONFIRMED',400000,20000,380000,'Giao lưu'),(11,1,'BOOK11','PENDING',50000,0,50000,NULL)");
        for (int i = 0; i < 4; i++) {
            jdbc.update(
                    "INSERT INTO time_slots VALUES(?,?,?)",
                    i + 1,
                    LocalTime.of(18, 0).plusMinutes(i * 30),
                    LocalTime.of(18, 0).plusMinutes((i + 1) * 30));
            jdbc.update("INSERT INTO booking_details VALUES(?,10,1,?,?,50000)", i + 1, day, i + 1);
        }
        jdbc.update(
                "INSERT INTO booking_details VALUES(5,10,2,?,3,50000),(6,10,1,?,1,50000),(7,11,1,?,1,50000),(8,10,3,?,1,50000)",
                day,
                day.plusDays(1),
                day,
                day);
        jdbc.execute("ALTER TABLE bookings ADD COLUMN booking_group_id BIGINT");
    }

    @Test
    void recurringSessionShowsItsGroupWithinTheExistingVenueScope() {
        jdbc.update("UPDATE bookings SET booking_group_id=87 WHERE id=10");
        var rows = service.list(1, actor, 10L, null, null, "", "", 0, 12).getContent();
        assertEquals(3, rows.size());
        assertTrue(
                rows.stream()
                        .allMatch(
                                row ->
                                        Long.valueOf(87).equals(row.bookingGroupId())
                                                && row.courtId() != 3));
    }

    @Test
    void contiguousSlotsBecomeOneRangeAndBookingCourtDayAreSeparate() {
        var page = service.list(1, actor, null, null, null, "", "", 0, 12);
        assertEquals(4, page.getTotalElements());
        var row = service.list(1, actor, 10L, 1L, day, "", "", 0, 12).getContent().getFirst();
        assertEquals(4, row.slots().size());
        assertEquals(1, row.ranges().size());
        assertEquals(LocalTime.of(18, 0), row.ranges().getFirst().start());
        assertEquals(LocalTime.of(20, 0), row.ranges().getFirst().end());
        assertEquals(120, row.durationMinutes());
        assertEquals("Huy Lê", row.customerName());
        assertEquals(200000, row.courtSubtotal().intValue());
        assertEquals(380000, row.totalAmount().intValue());
        assertTrue(page.getContent().stream().noneMatch(r -> r.courtId() == 3));
    }

    @Test
    void paginationCountsGroupsAndNeverTruncatesTheirSlots() {
        var first = service.list(1, actor, 10L, 1L, null, "", "", 0, 1);
        var second = service.list(1, actor, 10L, 1L, null, "", "", 1, 1);
        assertEquals(2, first.getTotalElements());
        assertEquals(2, first.getTotalPages());
        assertEquals(1, first.getContent().getFirst().slots().size());
        assertEquals(4, second.getContent().getFirst().slots().size());
        assertEquals(120, second.getContent().getFirst().durationMinutes());
    }

    @Test
    void nonContiguousTimesNeverHideTheGap() {
        jdbc.update("DELETE FROM booking_details WHERE id=2");
        var row = service.list(1, actor, 10L, 1L, day, "", "", 0, 12).getContent().getFirst();
        assertEquals(2, row.ranges().size());
        assertEquals(LocalTime.of(18, 30), row.ranges().getFirst().end());
        assertEquals(LocalTime.of(19, 0), row.ranges().get(1).start());
        assertEquals(90, row.durationMinutes());
    }

    @Test
    void filtersApplyBeforeCountingAndDoNotMergeDifferentBookings() {
        assertEquals(
                1,
                service.list(1, actor, null, 1L, day, "PENDING", "Huy", 0, 12).getTotalElements());
        assertEquals(
                3,
                service.list(1, actor, null, null, null, "", "BOOK10", 0, 12).getTotalElements());
        assertEquals(
                0, service.list(1, actor, null, null, null, "", "%", 0, 12).getTotalElements());
        assertEquals(2, service.courts(1, actor).size());
    }

    @Test
    void scopeAndInvalidFiltersRejectBeforeReturningDetails() {
        assertThrows(
                ForbiddenException.class,
                () -> service.list(2, actor, null, null, null, "", "", 0, 12));
        assertThrows(ForbiddenException.class, () -> service.courts(2, actor));
        assertThrows(
                IllegalArgumentException.class,
                () -> service.list(1, actor, null, null, null, "", "", -1, 12));
        assertThrows(
                IllegalArgumentException.class,
                () -> service.list(1, actor, null, null, null, "", "", 0, 51));
    }

    @Test
    void allVenuesListsOnlyAuthorizedGroups() {
        when(scope.readableVenueIds(actor)).thenReturn(List.of(1L, 2L), List.of(1L), List.of());
        var all = service.listAll(actor, null, null, "", "", 0, 12);
        assertEquals(5, all.getTotalElements());
        assertTrue(all.stream().anyMatch(row -> row.venueName().equals("Cơ sở khác")));
        var restricted = service.listAll(actor, null, null, "", "", 0, 12);
        assertEquals(4, restricted.getTotalElements());
        assertTrue(restricted.stream().allMatch(row -> row.venueName().equals("Phú Thọ")));
        assertTrue(service.listAll(actor, null, null, "", "", 0, 12).isEmpty());
    }

    @Test
    void allVenuesUsesActiveOwnerAndStaffAssignmentScope() {
        var realScope = spy(new ContractScope(jdbc));
        doReturn(List.of(2L)).when(realScope).staffVenues(3L);
        var scopedService = new VenueBookingManagementService(jdbc, realScope);
        assertEquals(
                5,
                scopedService
                        .listAll(actorAs("admin", "ADMIN"), null, null, "", "", 0, 12)
                        .getTotalElements());
        assertEquals(
                4,
                scopedService
                        .listAll(actorAs("owner", "OWNER"), null, null, "", "", 0, 12)
                        .getTotalElements());
        assertEquals(
                1,
                scopedService
                        .listAll(actorAs("staff", "STAFF"), null, null, "", "", 0, 12)
                        .getTotalElements());
        assertTrue(
                scopedService
                        .listAll(actorAs("inactive", "OWNER"), null, null, "", "", 0, 12)
                        .isEmpty());
    }

    private Authentication actorAs(String username, String role) {
        return UsernamePasswordAuthenticationToken.authenticated(
                username, null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
