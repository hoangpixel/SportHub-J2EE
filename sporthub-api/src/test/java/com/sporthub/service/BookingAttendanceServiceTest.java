package com.sporthub.service;

import com.sporthub.exception.ConflictException;
import com.sporthub.exception.ForbiddenException;
import com.sporthub.exception.ResourceNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.core.Authentication;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static com.sporthub.service.BookingAttendanceService.Action.CHECK_IN;
import static com.sporthub.service.BookingAttendanceService.Action.CHECK_OUT;
import static com.sporthub.service.BookingAttendanceService.Status.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BookingAttendanceServiceTest {
    private final LocalDate day = LocalDate.of(2026, 12, 4);
    private final Authentication staff = mock(Authentication.class);
    private final ContractScope scope = mock(ContractScope.class);
    private final BookingTime time = mock(BookingTime.class);
    private JdbcTemplate jdbc;
    private BookingAttendanceService service;

    @BeforeEach
    void setUp() {
        var ds =
                new DriverManagerDataSource(
                        "jdbc:h2:mem:attendance_"
                                + UUID.randomUUID()
                                + ";MODE=MySQL;DB_CLOSE_DELAY=-1",
                        "sa",
                        "");
        jdbc = new JdbcTemplate(ds);
        List.of(
                        "CREATE TABLE users(id BIGINT PRIMARY KEY, username VARCHAR(40))",
                        "CREATE TABLE user_profiles(user_id BIGINT, full_name VARCHAR(100))",
                        "CREATE TABLE venues(id BIGINT PRIMARY KEY, status VARCHAR(20))",
                        "CREATE TABLE courts(id BIGINT PRIMARY KEY, venue_id BIGINT, name VARCHAR(100))",
                        "CREATE TABLE bookings(id BIGINT PRIMARY KEY, user_id BIGINT, booking_code VARCHAR(40), status VARCHAR(30))",
                        "CREATE TABLE time_slots(id BIGINT PRIMARY KEY, start_time TIME, end_time TIME)",
                        "CREATE TABLE booking_details(id BIGINT PRIMARY KEY, booking_id BIGINT, court_id BIGINT, booking_date DATE, time_slot_id BIGINT)")
                .forEach(jdbc::execute);
        new ResourceDatabasePopulator(
                        new ClassPathResource("db/booking/V25__booking_attendance.sql"))
                .execute(ds);
        jdbc.update("INSERT INTO users VALUES (1,'customer'),(2,'staff')");
        jdbc.update("INSERT INTO user_profiles VALUES (1,'Khách A')");
        jdbc.update("INSERT INTO venues VALUES (1,'ACTIVE'),(2,'ACTIVE')");
        jdbc.update("INSERT INTO courts VALUES (1,1,'Sân 1'),(2,1,'Sân 2'),(3,2,'Sân 3')");
        jdbc.update("INSERT INTO bookings VALUES (10,1,'BOOK10','CONFIRMED')");
        jdbc.update(
                "INSERT INTO time_slots VALUES (1,'18:00:00','18:30:00'),(2,'18:30:00','19:00:00'),(3,'20:00:00','20:30:00')");
        jdbc.update(
                "INSERT INTO booking_details VALUES (11,10,1,?,1),(12,10,1,?,2),(13,10,2,?,1),(14,10,1,?,3),(15,10,3,?,1)",
                day,
                day,
                day,
                day,
                day);
        when(scope.venueAllowed(staff, 1)).thenReturn(true);
        when(time.now()).thenReturn(day.atTime(17, 46));
        service =
                new BookingAttendanceService(
                        jdbc,
                        scope,
                        time,
                        new BookingCheckInCode(Base64.getEncoder().encodeToString(new byte[32])));
    }

    @Test
    void scanResolvesOnlyEligibleSessionsInAssignedVenue() {
        var code = service.customerCode(10, 1).value();
        var rows = service.scan(staff, 1, code);
        assertEquals(
                List.of(11L, 13L),
                rows.stream().map(BookingAttendanceService.Session::id).toList());
        assertEquals(LocalTime.of(19, 0), rows.getFirst().endsAt().toLocalTime());
        assertEquals(UPCOMING, service.list(staff, 1, day).getLast().status());
        assertThrows(ForbiddenException.class, () -> service.scan(staff, 2, code));
        when(scope.venueAllowed(staff, 2)).thenReturn(true);
        assertThrows(
                ResourceNotFoundException.class,
                () -> service.update(staff, 2, 2, 10, 11, day, CHECK_IN));
        assertThrows(
                ConflictException.class,
                () -> service.scan(staff, 1, code.replace(".10.", ".11.")));
        assertThrows(ResourceNotFoundException.class, () -> service.customerCode(10, 2));
    }

    @Test
    void recordsArrivalAndDepartureOnceWithoutChangingOtherCourtsOrBooking() {
        assertThrows(
                ConflictException.class, () -> service.update(staff, 2, 1, 10, 14, day, CHECK_IN));
        var first = service.update(staff, 2, 1, 10, 11, day, CHECK_IN);
        assertEquals(IN_USE, first.status());
        assertEquals(first, service.update(staff, 2, 1, 10, 11, day, CHECK_IN));
        assertEquals(READY, service.list(staff, 1, day).get(1).status());
        assertEquals(CHECKED_OUT, service.update(staff, 2, 1, 10, 11, day, CHECK_OUT).status());
        when(time.now()).thenReturn(day.atTime(19, 0));
        assertEquals(
                NO_SHOW,
                service.update(staff, 2, 1, 10, 13, day, BookingAttendanceService.Action.NO_SHOW)
                        .status());
        assertEquals(
                2L,
                jdbc.queryForObject(
                        "SELECT checked_out_by FROM booking_attendance WHERE booking_detail_id=11",
                        Long.class));
        assertEquals(
                "CONFIRMED",
                jdbc.queryForObject("SELECT status FROM bookings WHERE id=10", String.class));
        when(scope.venueAllowed(staff, 1)).thenReturn(false);
        assertThrows(
                ForbiddenException.class,
                () -> service.update(staff, 2, 1, 10, 11, day, CHECK_OUT));
    }
}
