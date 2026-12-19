package com.sporthub.service;

import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import javax.sql.DataSource;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import com.sporthub.exception.*;

class OpenPlayServiceIntegrationTest {
    AnnotationConfigApplicationContext context;
    JdbcTemplate jdbc;
    OpenPlayService service;
    LocalDate day = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(1);

    @Configuration
    @EnableTransactionManagement(proxyTargetClass = true)
    static class Config {
        @Bean
        DataSource ds() {
            return new DriverManagerDataSource(
                    "jdbc:h2:mem:op_"
                            + UUID.randomUUID()
                            + ";MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
                    "sa",
                    "");
        }

        @Bean
        JdbcTemplate jdbc(DataSource ds) {
            return new JdbcTemplate(ds);
        }

        @Bean
        PlatformTransactionManager tx(DataSource ds) {
            return new DataSourceTransactionManager(ds);
        }

        @Bean
        OpenPlayService service(JdbcTemplate jdbc) {
            return new OpenPlayService(jdbc);
        }

        @Bean
        com.sporthub.repository.UserRepository users() {
            return org.mockito.Mockito.mock(com.sporthub.repository.UserRepository.class);
        }

        @Bean
        ContractScope contracts() {
            return org.mockito.Mockito.mock(ContractScope.class);
        }

        @Bean
        OpenPlayManagementService management(
                JdbcTemplate jdbc,
                OpenPlayService service,
                com.sporthub.repository.UserRepository users,
                ContractScope contracts) {
            return new OpenPlayManagementService(jdbc, service, users, contracts);
        }
    }

    @BeforeEach
    void prepare() {
        context = new AnnotationConfigApplicationContext(Config.class);
        jdbc = context.getBean(JdbcTemplate.class);
        service = context.getBean(OpenPlayService.class);
        for (String sql :
                List.of(
                        "CREATE TABLE users(id BIGINT PRIMARY KEY,username VARCHAR(40))",
                        "CREATE TABLE user_profiles(user_id BIGINT PRIMARY KEY,full_name VARCHAR(100))",
                        "CREATE TABLE sports(id BIGINT PRIMARY KEY,name VARCHAR(100),status VARCHAR(8) NOT NULL DEFAULT 'ACTIVE')",
                        "CREATE TABLE venues(id BIGINT PRIMARY KEY,name VARCHAR(100),address VARCHAR(100),image_url VARCHAR(500),ward VARCHAR(100),district VARCHAR(100),city VARCHAR(100),owner_id BIGINT DEFAULT 1,latitude DECIMAL(10,7),longitude DECIMAL(10,7))",
                        "CREATE TABLE courts(id BIGINT PRIMARY KEY,venue_id BIGINT,sport_id BIGINT,name VARCHAR(100))",
                        "CREATE TABLE bookings(id BIGINT PRIMARY KEY,user_id BIGINT,booking_code VARCHAR(40),status VARCHAR(30),total_amount DECIMAL(12,2),booking_type VARCHAR(20),booking_group_id BIGINT)",
                        "CREATE TABLE time_slots(id BIGINT PRIMARY KEY,start_time TIME,end_time TIME)",
                        "CREATE TABLE booking_details(id BIGINT PRIMARY KEY,booking_id BIGINT,court_id BIGINT,booking_date DATE,time_slot_id BIGINT)",
                        "CREATE TABLE open_play_sessions(id BIGINT AUTO_INCREMENT PRIMARY KEY,booking_id BIGINT UNIQUE,court_id BIGINT,title VARCHAR(150),description VARCHAR(500),level VARCHAR(30),capacity INT,start_at DATETIME(6),end_at DATETIME(6),join_deadline DATETIME(6))",
                        "CREATE TABLE booking_participants(booking_id BIGINT,user_id BIGINT,joined_at DATETIME(6),PRIMARY KEY(booking_id,user_id))"))
            jdbc.execute(sql);

        try (var connection = context.getBean(DataSource.class).getConnection()) {

            String raw =
                    new org.springframework.core.io.ClassPathResource(
                                    "db/venue-operations/V16__open_play_booking_flow.sql")
                            .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
            for (String statement : raw.split(";")) {
                String table =
                        statement.contains("ALTER TABLE courts") ? "courts" : "open_play_sessions";
                String normalized =
                        statement.replaceAll(",\\s*ADD ", "; ALTER TABLE " + table + " ADD ");
                org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(
                        connection,
                        new org.springframework.core.io.ByteArrayResource(
                                (normalized + ";")
                                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            }
            org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(
                    connection,
                    new org.springframework.core.io.ClassPathResource(
                            "db/venue-operations/V17__open_play_management.sql"));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        try (var connection = context.getBean(DataSource.class).getConnection()) {
            String raw =
                    new org.springframework.core.io.ClassPathResource(
                                    "db/venue-operations/V19__open_play_direct_guests.sql")
                            .getContentAsString(java.nio.charset.StandardCharsets.UTF_8)
                            .replace(" STORED", "");
            org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(
                    connection,
                    new org.springframework.core.io.ByteArrayResource(
                            raw.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        jdbc.update("INSERT INTO users VALUES (1,'host'),(2,'alice'),(3,'bob'),(4,'charlie')");
        jdbc.update("INSERT INTO sports(id,name) VALUES(2,'Cầu lông')");
        jdbc.update(
                "INSERT INTO venues(id,name,address,image_url) VALUES(1,'SportHub','HCM','/uploads/venue-one.jpg')");
        jdbc.update(
                "INSERT INTO courts(id,venue_id,sport_id,name) VALUES(1,1,2,'Sân 1'),(2,1,2,'Sân 2')");
        jdbc.update(
                "INSERT INTO time_slots VALUES(1,'18:00','18:30'),(2,'18:30','19:00'),(3,'19:30','20:00')");
        jdbc.update(
                "INSERT INTO bookings(id,user_id,booking_code,status,total_amount,booking_type) VALUES(10,1,'BOOK10','CONFIRMED',100000,'PRIVATE')");
        jdbc.update("INSERT INTO booking_details VALUES(1,10,1,?,1),(2,10,1,?,2)", day, day);
    }

    @AfterEach
    void close() {
        context.close();
    }

    OpenPlayService.Publish request(int capacity, int group) {
        return new OpenPlayService.Publish(
                null, "Kèo cầu lông", "Thu tại sân", "ANY", capacity, null, 10L, group, 20000L);
    }

    @Test
    void fourPlayersWithExistingGroupTwoJoinLeaveAndDuplicateRequests() {
        var s = service.publish(1, request(4, 2));
        assertEquals(2, s.remainingSlots());
        assertEquals(2, s.participants());
        service.participate(s.id(), 2, true);
        service.participate(s.id(), 2, true);
        var full = service.participate(s.id(), 3, true);
        assertEquals(0, full.remainingSlots());
        assertEquals("FULL", full.status());
        assertEquals(4, full.participants());
        assertThrows(ConflictException.class, () -> service.participate(s.id(), 4, true));
        var left = service.participate(s.id(), 2, false);
        assertEquals(1, left.remainingSlots());
        assertEquals(1, service.participate(s.id(), 2, false).remainingSlots());
        assertEquals(1, service.list(null).getFirst().remainingSlots());
        assertEquals(20000, left.feePerPersonVnd());
    }

    @Test
    void recurringBookingIsNotEligibleForPublication() {
        jdbc.update("UPDATE bookings SET booking_group_id=42 WHERE id=10");
        assertTrue(service.myBookings(1).isEmpty());
        assertThrows(ResourceNotFoundException.class, () -> service.publish(1, request(4, 2)));
        assertEquals(
                0, jdbc.queryForObject("SELECT COUNT(*) FROM open_play_sessions", Integer.class));
    }

    @Test
    void onlyOneConcurrentAccountGetsFinalSeat() throws Exception {
        var s = service.publish(1, request(3, 2));
        var gate = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (long actor : List.of(2L, 3L))
                futures.add(
                        pool.submit(
                                () -> {
                                    gate.await();
                                    try {
                                        service.participate(s.id(), actor, true);
                                        return true;
                                    } catch (ConflictException e) {
                                        return false;
                                    }
                                }));
            gate.countDown();
            int admitted = 0;
            for (var result : futures) if (result.get(15, TimeUnit.SECONDS)) admitted++;
            assertEquals(1, admitted);
            assertEquals(0, service.get(s.id(), null).remainingSlots());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void foreignBookingIsNeverPublished() {
        assertThrows(ResourceNotFoundException.class, () -> service.publish(2, request(4, 2)));
        assertEquals(
                0, jdbc.queryForObject("SELECT COUNT(*) FROM open_play_sessions", Integer.class));
    }

    @Test
    void pendingPaymentCannotBePublished() {
        jdbc.update("UPDATE bookings SET status='PENDING'");
        assertThrows(ConflictException.class, () -> service.publish(1, request(4, 2)));
        assertFalse(service.myBookings(1).getFirst().openPlayEligible());
    }

    @Test
    void cancellationKeepsPublicLinkAndParticipantNoticeButBlocksJoining() {
        var s = service.publish(1, request(4, 2));
        service.participate(s.id(), 2, true);
        jdbc.update("UPDATE bookings SET status='CANCELLED'");
        var cancelled = service.get(s.id(), 2L);
        assertEquals("CANCELLED", cancelled.status());
        assertTrue(cancelled.joined());
        assertFalse(cancelled.canJoin());
        assertEquals("CANCELLED", service.list(2L).getFirst().status());
        assertThrows(ConflictException.class, () -> service.participate(s.id(), 3, true));
        assertThrows(ConflictException.class, () -> service.participate(s.id(), 2, false));
    }

    @Test
    void deadlineClosesBothMutations() {
        var s = service.publish(1, request(4, 2));
        service.participate(s.id(), 2, true);
        jdbc.update(
                "UPDATE open_play_sessions SET join_deadline=?", LocalDateTime.now().minusDays(1));
        assertEquals("CLOSED", service.get(s.id(), null).status());
        assertThrows(ConflictException.class, () -> service.participate(s.id(), 3, true));
        assertThrows(ConflictException.class, () -> service.participate(s.id(), 2, false));
    }

    @Test
    void rejectsDiscontinuousOrMixedCourtSlots() {
        jdbc.update("UPDATE booking_details SET time_slot_id=3 WHERE id=2");
        assertThrows(ConflictException.class, () -> service.publish(1, request(4, 2)));
        jdbc.update("UPDATE booking_details SET time_slot_id=2,court_id=2 WHERE id=2");
        assertThrows(ConflictException.class, () -> service.publish(1, request(4, 2)));
    }

    @Test
    void disablingCourtBlocksNewPostsButKeepsExistingSessions() {
        var s = service.publish(1, request(4, 2));
        jdbc.update("UPDATE courts SET open_play_enabled=FALSE WHERE id=1");
        assertEquals(s.id(), service.get(s.id(), null).id());
        assertTrue(service.participate(s.id(), 2, true).joined());
        jdbc.update(
                "INSERT INTO bookings(id,user_id,booking_code,status,total_amount,booking_type) VALUES(11,1,'BOOK11','PAID',100000,'PRIVATE')");
        jdbc.update("INSERT INTO booking_details VALUES(3,11,1,?,1)", day);
        assertThrows(
                ConflictException.class,
                () ->
                        service.publish(
                                1,
                                new OpenPlayService.Publish(
                                        "BOOK11", "Test", null, "ANY", 4, null)));
    }

    @Test
    void usesCourtDefaultDeadlineAndEnforcesCapacity() {
        jdbc.update(
                "UPDATE courts SET open_play_max_capacity=3,open_play_close_before_minutes=30 WHERE id=1");
        assertThrows(IllegalArgumentException.class, () -> service.publish(1, request(4, 2)));
        var option = service.myBookings(1).getFirst();
        assertEquals(day.atTime(17, 30), option.defaultJoinDeadline());
        var s = service.publish(1, request(3, 2));
        assertEquals(option.defaultJoinDeadline(), s.joinDeadline());
        assertEquals(s.id(), service.myBookings(1).getFirst().openPlayId());
    }

    @Test
    void legacyPayloadDefaultsToOneAndZeroFee() {
        var s =
                service.publish(
                        1, new OpenPlayService.Publish("BOOK10", "Legacy", null, "ANY", 4, null));
        assertEquals(1, s.existingGroupSize());
        assertEquals(3, s.remainingSlots());
        assertEquals(0, s.feePerPersonVnd());
    }

    @Test
    void invalidGroupOrFeeCannotBeSaved() {
        assertThrows(IllegalArgumentException.class, () -> service.publish(1, request(4, 5)));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        service.publish(
                                1,
                                new OpenPlayService.Publish(
                                        null, "Fee", null, "ANY", 4, null, 10L, 2, -1L)));
    }

    @Test
    void hostCannotConsumeAnotherSeat() {
        var s = service.publish(1, request(4, 2));
        assertThrows(ForbiddenException.class, () -> service.participate(s.id(), 1, true));
        assertEquals(2, service.get(s.id(), null).remainingSlots());
    }

    @Test
    void usesTheBookingsVenueImageInBothListAndDetail() {
        var session = service.publish(1, request(4, 2));
        assertEquals("/uploads/venue-one.jpg", session.venueImageUrl());
        assertEquals(session.venueImageUrl(), service.list(null).getFirst().venueImageUrl());
        jdbc.update("UPDATE venues SET image_url='/uploads/venue-updated.jpg' WHERE id=1");
        assertEquals("/uploads/venue-updated.jpg", service.get(session.id(), null).venueImageUrl());
    }

    @Test
    void legacyPendingBookingAllowsWithdrawalButNeverNewJoins() {
        var session = service.publish(1, request(4, 2));
        service.participate(session.id(), 2, true);
        jdbc.update("UPDATE bookings SET status='PENDING' WHERE id=10");
        var before = service.get(session.id(), 2L);
        assertTrue(before.joined());
        assertTrue(before.canLeave());
        assertFalse(before.canJoin());
        assertThrows(ConflictException.class, () -> service.participate(session.id(), 3, true));
        var after = service.participate(session.id(), 2, false);
        assertFalse(after.joined());
        assertEquals(2, after.remainingSlots());
        assertEquals(2, service.participate(session.id(), 2, false).remainingSlots());
        jdbc.update(
                "UPDATE open_play_sessions SET join_deadline=?", LocalDateTime.now().minusDays(1));
        assertFalse(service.get(session.id(), 2L).canLeave());
        assertThrows(ConflictException.class, () -> service.participate(session.id(), 2, false));
    }

    @Test
    void feeIsBoundByActualBookingTotalAcrossTheWholeGroup() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        service.publish(
                                1,
                                new OpenPlayService.Publish(
                                        null, "Fee", null, "ANY", 4, null, 10L, 2, 25001L)));
        assertEquals(
                0, jdbc.queryForObject("SELECT COUNT(*) FROM open_play_sessions", Integer.class));
        assertEquals(
                25000,
                service.publish(
                                1,
                                new OpenPlayService.Publish(
                                        null, "Fee", null, "ANY", 4, null, 10L, 2, 25000L))
                        .feePerPersonVnd());
    }

    @Test
    void discountedOrFreeBookingCannotBeUsedToOvercharge() {
        jdbc.update("UPDATE bookings SET total_amount=0 WHERE id=10");
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        service.publish(
                                1,
                                new OpenPlayService.Publish(
                                        null, "Fee", null, "ANY", 4, null, 10L, 1, 1L)));
        assertEquals(
                0,
                service.publish(
                                1,
                                new OpenPlayService.Publish(
                                        null, "Free", null, "ANY", 4, null, 10L, 1, 0L))
                        .feePerPersonVnd());
    }

    @Test
    void exposesFullVenueAddressAndCoordinatesForDirections() {
        jdbc.update(
                "UPDATE venues SET ward='Phường 5',district='Quận 5',city='Thành phố Hồ Chí Minh',latitude=10.7597031,longitude=106.6817595 WHERE id=1");
        var view = service.publish(1, request(4, 2));
        assertEquals("HCM, Phường 5, Quận 5, Thành phố Hồ Chí Minh", view.address());
        assertEquals(0, new java.math.BigDecimal("10.7597031").compareTo(view.venueLatitude()));
        assertEquals(0, new java.math.BigDecimal("106.6817595").compareTo(view.venueLongitude()));
    }
}
