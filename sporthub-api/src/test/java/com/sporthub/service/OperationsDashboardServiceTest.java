package com.sporthub.service;

import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.authentication.TestingAuthenticationToken;
import com.sporthub.exception.ForbiddenException;
import java.time.*;
import java.util.*;

class OperationsDashboardServiceTest {
    JdbcTemplate jdbc;
    ContractScope contracts;
    OperationsDashboardService service;
    LocalDate today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));

    @BeforeEach
    void setup() {
        jdbc =
                new JdbcTemplate(
                        new DriverManagerDataSource(
                                "jdbc:h2:mem:dashboard_"
                                        + UUID.randomUUID()
                                        + ";MODE=MySQL;DB_CLOSE_DELAY=-1",
                                "sa",
                                ""));
        contracts = mock(ContractScope.class);
        service = new OperationsDashboardService(jdbc, contracts);
        for (String sql :
                List.of(
                        "CREATE TABLE users(id BIGINT PRIMARY KEY,username VARCHAR(40),status VARCHAR(20))",
                        "CREATE TABLE user_profiles(user_id BIGINT,full_name VARCHAR(100))",
                        "CREATE TABLE roles(id BIGINT PRIMARY KEY,name VARCHAR(30))",
                        "CREATE TABLE permissions(id BIGINT PRIMARY KEY,code VARCHAR(50))",
                        "CREATE TABLE user_roles(user_id BIGINT,role_id BIGINT)",
                        "CREATE TABLE role_permissions(role_id BIGINT,permission_id BIGINT)",
                        "CREATE TABLE venues(id BIGINT PRIMARY KEY,owner_id BIGINT,name VARCHAR(100),status VARCHAR(20))",
                        "CREATE TABLE sports(id BIGINT PRIMARY KEY,name VARCHAR(100))",
                        "CREATE TABLE courts(id BIGINT PRIMARY KEY,venue_id BIGINT,sport_id BIGINT,name VARCHAR(100))",
                        "CREATE TABLE bookings(id BIGINT PRIMARY KEY,user_id BIGINT,booking_code VARCHAR(40),status VARCHAR(30),subtotal DECIMAL(12,2),total_amount DECIMAL(12,2))",
                        "CREATE TABLE time_slots(id BIGINT PRIMARY KEY,start_time TIME,end_time TIME)",
                        "CREATE TABLE booking_details(id BIGINT PRIMARY KEY,booking_id BIGINT,court_id BIGINT,booking_date DATE,time_slot_id BIGINT,unit_price DECIMAL(12,2))",
                        "CREATE TABLE tournaments(id BIGINT PRIMARY KEY,sport_id BIGINT,venue_id BIGINT,name VARCHAR(100),status VARCHAR(30),start_date DATE,end_date DATE,max_teams INT)",
                        "CREATE TABLE teams(id BIGINT PRIMARY KEY,name VARCHAR(100))",
                        "CREATE TABLE tournament_teams(id BIGINT PRIMARY KEY,tournament_id BIGINT,team_id BIGINT,registration_status VARCHAR(30))",
                        "CREATE TABLE matches(id BIGINT PRIMARY KEY,tournament_id BIGINT,court_id BIGINT,tournament_team1_id BIGINT,tournament_team2_id BIGINT,team1_score INT,team2_score INT,status VARCHAR(30),scheduled_start_at TIMESTAMP)"))
            jdbc.execute(sql);
        jdbc.update(
                "INSERT INTO users VALUES(1,'admin','ACTIVE'),(2,'owner','ACTIVE'),(3,'staff','ACTIVE'),(4,'customer','ACTIVE'),(5,'viewer','ACTIVE')");
        jdbc.update("INSERT INTO user_profiles VALUES(4,'Khách thật')");
        jdbc.update(
                "INSERT INTO roles VALUES(1,'ADMIN'),(2,'OWNER'),(3,'STAFF'),(4,'USER'),(5,'STAFF')");
        jdbc.update("INSERT INTO user_roles VALUES(1,1),(2,2),(3,3),(4,4),(5,5)");
        jdbc.update(
                "INSERT INTO permissions VALUES(1,'VIEW_VENUES'),(2,'VIEW_OWNER_BOOKINGS'),(3,'MANAGE_BOOKINGS'),(4,'MANAGE_TOURNAMENTS'),(5,'MANAGE_MATCHES')");
        jdbc.update(
                "INSERT INTO role_permissions VALUES(2,1),(2,2),(2,4),(2,5),(3,1),(3,3),(3,4),(3,5),(5,1)");
        jdbc.update(
                "INSERT INTO venues VALUES(1,2,'Cơ sở A','ACTIVE'),(2,99,'Cơ sở B','INACTIVE')");
        jdbc.update("INSERT INTO sports VALUES(1,'Cầu lông')");
        jdbc.update("INSERT INTO courts VALUES(1,1,1,'Sân A'),(2,2,1,'Sân B')");
        jdbc.update(
                "INSERT INTO bookings VALUES(10,4,'REAL10','CONFIRMED',400,320),(11,4,'REAL11','PENDING',100,100),(12,4,'REAL12','CANCELLED',100,100)");
        jdbc.update(
                "INSERT INTO time_slots VALUES(1,'18:00','18:30'),(2,'18:30','19:00'),(3,'19:30','20:00')");
        jdbc.update(
                "INSERT INTO booking_details VALUES(1,10,1,?,1,100),(2,10,1,?,3,100),(3,10,2,?,1,100),(4,10,2,?,2,100),(5,11,1,?,1,100),(6,12,1,?,1,100)",
                today,
                today,
                today,
                today,
                today,
                today);
        jdbc.update(
                "INSERT INTO tournaments VALUES(1,1,1,'Giải A','ONGOING',?,?,8),(2,1,2,'Giải B','ONGOING',?,?,8),(3,1,1,'Giải sắp diễn ra','UPCOMING',?,?,8),(4,1,1,'Giải cũ','COMPLETED',?,?,8)",
                today,
                today.plusDays(1),
                today,
                today.plusDays(1),
                today.plusDays(1),
                today.plusDays(2),
                today.minusDays(1),
                today);
        jdbc.update("INSERT INTO teams VALUES(1,'Đội A'),(2,'Đội B')");
        jdbc.update(
                "INSERT INTO tournament_teams VALUES(1,1,1,'APPROVED'),(2,1,2,'APPROVED'),(3,2,2,'APPROVED')");
        jdbc.update(
                "INSERT INTO matches VALUES(1,1,1,1,2,NULL,NULL,'IN_PROGRESS',?),(2,2,2,3,NULL,NULL,NULL,'CREATED',NULL)",
                today.atTime(18, 0));
        when(contracts.staffVenues(3)).thenReturn(List.of(1L));
        jdbc.execute("ALTER TABLE venues ADD open_time TIME");
        jdbc.execute("ALTER TABLE venues ADD close_time TIME");
        jdbc.execute("ALTER TABLE courts ADD status VARCHAR(20) DEFAULT 'AVAILABLE'");
        jdbc.execute("ALTER TABLE teams ADD logo_url VARCHAR(500)");
        jdbc.execute(
                "CREATE TABLE court_schedules(court_id BIGINT,day_of_week INT,open_time TIME,close_time TIME,is_active BOOLEAN,available BOOLEAN)");
    }

    TestingAuthenticationToken actor(String name) {
        return new TestingAuthenticationToken(name, "", List.of());
    }

    @Test
    void adminSeesActualCountsAndDiscountedValueWithoutMultiplyingSlots() {
        var view = service.get(actor("admin"), "7d");
        assertEquals(2, view.venueCount());
        assertEquals(1, view.activeVenues());
        assertEquals(3, view.todayBookings());
        assertEquals(3, view.periodBookings());
        assertEquals(320, view.confirmedValue().intValue());
        assertEquals(320, view.averageConfirmedBookingValue().intValue());
        assertEquals(7, view.daily().size());
        assertEquals(4, view.bookings().size());
        assertEquals(3, view.tournaments().size());
        assertEquals(2, view.matches().size());
        assertEquals(2, view.teams().size());
        assertEquals(3, ((Number) view.bySport().getFirst().get("bookings")).intValue());
    }

    @Test
    void ownerCannotSeeOtherVenueBookingsOrFullCrossVenueBookingValue() {
        var view = service.get(actor("owner"), "7d");
        assertEquals(1, view.venueCount());
        assertEquals(1, view.courtCount());
        assertEquals(160, view.confirmedValue().intValue());
        assertEquals(3, view.bookings().size());
        assertEquals(2, view.tournaments().size());
        assertEquals(1, view.matches().size());
        assertTrue(
                view.bookings().stream()
                        .allMatch(b -> ((Number) b.get("venueId")).longValue() == 1));
        assertEquals("Khách thật", view.bookings().getFirst().get("customerName"));
    }

    @Test
    void staffUsesCurrentAssignmentsAndUnassignedStaffGetEmptyData() {
        var view = service.get(actor("staff"), "30d");
        assertEquals(1, view.venueCount());
        assertEquals(160, view.confirmedValue().intValue());
        assertEquals(30, view.daily().size());
        when(contracts.staffVenues(3)).thenReturn(List.of());
        var empty = service.get(actor("staff"), "7d");
        assertEquals(0, empty.venueCount());
        assertEquals(0, empty.todayBookings());
        assertTrue(empty.bookings().isEmpty());
        assertTrue(empty.tournaments().isEmpty());
        assertTrue(empty.matches().isEmpty());
    }

    @Test
    void noBookingPermissionHidesFinancialAndCustomerData() {
        var view = service.get(actor("viewer"), "7d");
        assertFalse(view.canViewBookings());
        assertNull(view.todayBookings());
        assertNull(view.confirmedValue());
        assertTrue(view.bookings().isEmpty());
        assertTrue(view.daily().isEmpty());
    }

    @Test
    void customerAndInactiveUsersCannotReadDashboard() {
        assertThrows(ForbiddenException.class, () -> service.get(actor("customer"), "7d"));
        jdbc.update("UPDATE users SET status='INACTIVE' WHERE id=1");
        assertThrows(ForbiddenException.class, () -> service.get(actor("admin"), "7d"));
        assertThrows(IllegalArgumentException.class, () -> service.get(actor("owner"), "wrong"));
    }

    @Test
    void disjointSlotsAreNotPresentedAsContinuousBooking() {
        var row =
                service.get(actor("owner"), "7d").bookings().stream()
                        .filter(b -> ((Number) b.get("bookingId")).longValue() == 10)
                        .findFirst()
                        .orElseThrow();
        var ranges = (List<VenueBookingManagementService.Range>) row.get("ranges");
        assertEquals(2, ranges.size());
        assertEquals(LocalTime.of(18, 30), ranges.getFirst().end());
        assertEquals(LocalTime.of(19, 30), ranges.get(1).start());
    }

    @Test
    void datesControlAllAnalyticsAndNeverReuseFixedDemoTotals() {
        jdbc.update("UPDATE booking_details SET booking_date=?", today.minusDays(10));
        var week = service.get(actor("admin"), "7d");
        assertEquals(0, week.periodBookings());
        assertEquals(0, week.confirmedValue().signum());
        assertTrue(week.bySport().isEmpty());
        assertEquals(3, service.get(actor("admin"), "30d").periodBookings());
        assertEquals(0, week.todayBookings());
    }

    @Test
    void occupancyUsesScopedOperatingHoursAndCountsOverlapsOnce() {
        int weekday = today.getDayOfWeek().getValue();
        jdbc.update("UPDATE venues SET open_time='18:15', close_time='20:15' WHERE id=1");
        jdbc.update(
                "INSERT INTO court_schedules VALUES(1,?,'18:00','21:00',TRUE,TRUE),(2,?,'06:00','21:00',TRUE,TRUE)",
                weekday,
                weekday);
        jdbc.update("INSERT INTO time_slots VALUES(4,'18:15','18:45')");
        jdbc.update("INSERT INTO booking_details VALUES(7,10,1,?,4,100)", today);
        var hours = service.get(actor("staff"), "7d").hourlyOccupancy();
        assertEquals(
                List.of(
                        new OperationsDashboardService.HourlyOccupancy(
                                "18:00–19:00", 67, 1800, 2700),
                        new OperationsDashboardService.HourlyOccupancy(
                                "19:00–20:00", 50, 1800, 3600),
                        new OperationsDashboardService.HourlyOccupancy("20:00–21:00", 0, 0, 900)),
                hours);
        assertEquals(hours, service.get(actor("admin"), "7d").hourlyOccupancy());
        assertTrue(service.get(actor("viewer"), "7d").hourlyOccupancy().isEmpty());
    }

    @Test
    void liveMatchReturnsTheLogoOfEachTeam() {
        jdbc.update(
                "UPDATE teams SET logo_url=CASE id WHEN 1 THEN '/home.png' ELSE '/away.png' END");
        var match = service.get(actor("owner"), "7d").matches().getFirst();
        assertEquals("/home.png", match.get("homeLogoUrl"));
        assertEquals("/away.png", match.get("awayLogoUrl"));
    }
}
