package com.sporthub.integration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.math.BigDecimal;
import java.util.Map;
import java.util.List;
import java.util.UUID;
import java.time.LocalTime;
import com.sporthub.entity.Court;
import com.sporthub.entity.CourtPrice;
import com.sporthub.entity.TimeSlot;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.doReturn;

@EnabledIfSystemProperty(named = "sporthub.mysql-test.run", matches = "true")
class J2eeBookingMysqlIntegrationTest extends J2eeBookingHttpIntegrationTest {
    @Test
    void mergedTeamMetadataAndPublicRankReadsKeepTheirSecurityContracts() {
        assertEquals(401, request(HttpMethod.GET, "/ranks/me", null, null).getStatusCode().value());
        assertEquals(
                200,
                request(HttpMethod.GET, "/ranks/users/" + fixture.bookerId(), null, null)
                        .getStatusCode()
                        .value());
        var command =
                Map.of(
                        "sportId",
                        fixture.sportId(),
                        "name",
                        "Parity " + UUID.randomUUID(),
                        "description",
                        "Isolated merge acceptance");
        assertEquals(
                403,
                request(HttpMethod.POST, "/teams", fixture.adminToken(), command)
                        .getStatusCode()
                        .value());

        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        tx -> {
                            var role =
                                    manager.createQuery(
                                                    "select r from Role r where r.name='ADMIN'",
                                                    com.sporthub.entity.Role.class)
                                            .getSingleResult();
                            var permissions =
                                    manager.createQuery(
                                                    "select p from Permission p where p.code='CREATE_TEAM'",
                                                    com.sporthub.entity.Permission.class)
                                            .getResultList();
                            var permission =
                                    permissions.isEmpty()
                                            ? new com.sporthub.entity.Permission()
                                            : permissions.getFirst();
                            if (permissions.isEmpty()) {
                                permission.setCode("CREATE_TEAM");
                                manager.persist(permission);
                            }
                            var link = new com.sporthub.entity.RolePermission();
                            link.setRole(role);
                            link.setPermission(permission);
                            link.setId(
                                    new com.sporthub.entity.RolePermissionId(
                                            role.getId(), permission.getId()));
                            manager.persist(link);
                        });
        var created = request(HttpMethod.POST, "/teams", fixture.adminToken(), command);
        assertEquals(201, created.getStatusCode().value(), created.toString());
        long id = created.getBody().path("id").asLong();
        assertTrue(id > 0);
        var mine = request(HttpMethod.GET, "/teams/me", fixture.adminToken(), null);
        assertEquals(200, mine.getStatusCode().value(), mine.toString());
        assertTrue(mine.getBody().path("content").toString().contains("Parity "));
        assertEquals(
                403,
                request(
                                HttpMethod.PUT,
                                "/teams/" + id,
                                fixture.strangerToken(),
                                Map.of("name", "Unauthorized change", "description", "Denied"))
                        .getStatusCode()
                        .value());
        assertEquals(
                200,
                request(
                                HttpMethod.GET,
                                "/ranks/leaderboard?sportId=" + fixture.sportId(),
                                null,
                                null)
                        .getStatusCode()
                        .value());
        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        tx ->
                                manager.createNativeQuery(
                                                "delete rp from role_permissions rp join roles r on r.id=rp.role_id join permissions p on p.id=rp.permission_id where r.name='ADMIN' and p.code='CREATE_TEAM'")
                                        .executeUpdate());
        assertEquals(
                403,
                request(HttpMethod.POST, "/teams", fixture.adminToken(), command)
                        .getStatusCode()
                        .value());
    }

    @Test
    void migratedSchemaReadsLegacyBookingsAndEnforcesConstraints() throws Exception {
        boolean parity = System.getProperty("sporthub.mysql-test.session", "").contains("parity/");
        if (!parity && !System.getProperty("sporthub.mysql-test.session", "").contains("p0/"))
            return;
        var session =
                new com.fasterxml.jackson.databind.ObjectMapper()
                        .readTree(
                                java.nio.file.Path.of(
                                                System.getProperty("sporthub.mysql-test.session"))
                                        .toFile());
        var jdbc = context.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
        assertEquals(
                parity ? "15" : "7",
                jdbc.queryForObject(
                        "select version from flyway_schema_history where success=1 order by installed_rank desc limit 1",
                        String.class));
        assertEquals(
                0,
                jdbc.queryForObject(
                        "select count(*) from information_schema.routines where routine_schema=database() and routine_name like 'sporthub_v5_%'",
                        Integer.class));
        assertEquals(
                1,
                jdbc.queryForObject(
                        "select count(distinct index_name) from information_schema.statistics where table_schema=database() and table_name='payments' and index_name='uk_payments_booking' and non_unique=0",
                        Integer.class));
        long bookingId = create();
        assertEquals(201, pay(bookingId, fixture.bookerToken()).getStatusCode().value());
        assertThrows(
                org.springframework.dao.DuplicateKeyException.class,
                () ->
                        jdbc.update(
                                "insert into payments(amount,booking_id,user_id,payment_method,status,created_at,refunded_amount) select amount,booking_id,user_id,payment_method,status,created_at,0 from payments where booking_id=?",
                                bookingId));
        assertThrows(
                org.springframework.dao.DataIntegrityViolationException.class,
                () ->
                        jdbc.update(
                                "insert into reviews(booking_id,court_id,user_id,rating,created_at) values(-1,?,?,5,'2026-11-01')",
                                fixture.courtId(),
                                fixture.bookerId()));
        if (session.path("schema").asText().endsWith("_clone")) {
            var snapshot =
                    new com.fasterxml.jackson.databind.ObjectMapper()
                            .readTree(
                                    java.nio.file.Path.of("target/p0/source-copy-fingerprints.json")
                                            .toFile());
            assertTrue(
                    snapshot.path("bookings").path("rows").asLong() > 0,
                    "A genuine preexisting booking is required for clone acceptance");

            Long id = jdbc.queryForObject("select min(id) from bookings", Long.class);
            var response = request(HttpMethod.GET, "/bookings/" + id, fixture.adminToken(), null);
            assertEquals(200, response.getStatusCode().value(), response.toString());
            assertEquals(id.longValue(), response.getBody().path("id").asLong());
            assertFalse(response.getBody().path("details").isEmpty());
        }
    }

    @DynamicPropertySource
    static void mysql(DynamicPropertyRegistry registry) throws Exception {
        MysqlTestEnvironment.verifiedProperties()
                .forEach((key, value) -> registry.add(key, () -> value));
    }

    private String voucher() {
        String code = "MYSQL_" + UUID.randomUUID().toString().substring(0, 8);
        assertEquals(
                201,
                request(
                                HttpMethod.POST,
                                "/admin/vouchers",
                                fixture.adminToken(),
                                Map.of(
                                        "code",
                                        code,
                                        "discountType",
                                        "FIXED",
                                        "discountValue",
                                        10000,
                                        "minOrderAmount",
                                        100000,
                                        "startAt",
                                        NOW.minusDays(1).toString(),
                                        "endAt",
                                        NOW.plusDays(3).toString(),
                                        "usageLimit",
                                        1,
                                        "perUserLimit",
                                        1))
                        .getStatusCode()
                        .value());
        return code;
    }

    @Test
    void multiSlotDashboardCountsPaymentOnceAndDeductsPartialRefund() {
        Long extraSlot =
                new TransactionTemplate(transactions)
                        .execute(
                                status -> {
                                    var slots =
                                            manager.createQuery(
                                                            "select s from TimeSlot s where s.startTime = :start and s.endTime = :end",
                                                            TimeSlot.class)
                                                    .setParameter("start", LocalTime.of(19, 0))
                                                    .setParameter("end", LocalTime.of(20, 0))
                                                    .getResultList();
                                    TimeSlot slot;
                                    if (slots.isEmpty()) {
                                        slot = new TimeSlot();
                                        slot.setStartTime(LocalTime.of(19, 0));
                                        slot.setEndTime(LocalTime.of(20, 0));
                                        manager.persist(slot);
                                    } else slot = slots.getFirst();
                                    var price = new CourtPrice();
                                    price.setCourt(manager.find(Court.class, fixture.courtId()));
                                    price.setTimeSlot(slot);
                                    price.setPrice(new BigDecimal("100000"));
                                    manager.persist(price);
                                    return slot.getId();
                                });
        var body =
                Map.of(
                        "courtId",
                        fixture.courtId(),
                        "bookingDate",
                        fixture.date().toString(),
                        "timeSlotIds",
                        List.of(fixture.slotId(), extraSlot),
                        "bookingType",
                        "PRIVATE");
        var created = request(HttpMethod.POST, "/bookings", fixture.bookerToken(), body);
        assertEquals(201, created.getStatusCode().value());
        long id = created.getBody().path("id").asLong();
        assertEquals(201, pay(id, fixture.bookerToken()).getStatusCode().value());
        var dashboard =
                request(HttpMethod.GET, "/owner/dashboard", fixture.ownerToken(), null).getBody();
        assertEquals(
                0, new BigDecimal("200000").compareTo(dashboard.path("revenue").decimalValue()));
        doReturn(fixture.date().atTime(17, 0)).when(time).now();
        var quote =
                request(
                                HttpMethod.GET,
                                "/bookings/" + id + "/cancellation-quote",
                                fixture.bookerToken(),
                                null)
                        .getBody();
        assertEquals(
                0, new BigDecimal("100000").compareTo(quote.path("refundAmount").decimalValue()));
        assertEquals(
                200,
                request(
                                HttpMethod.PUT,
                                "/bookings/" + id + "/cancel",
                                fixture.bookerToken(),
                                Map.of(
                                        "expectedRefundAmount",
                                        quote.path("refundAmount").decimalValue()))
                        .getStatusCode()
                        .value());
        var after =
                request(HttpMethod.GET, "/owner/dashboard", fixture.ownerToken(), null).getBody();
        assertEquals(0, new BigDecimal("100000").compareTo(after.path("revenue").decimalValue()));
        assertEquals(
                403,
                request(HttpMethod.GET, "/admin/dashboard", fixture.ownerToken(), null)
                        .getStatusCode()
                        .value());
        assertEquals(
                403,
                request(HttpMethod.GET, "/owner/dashboard", fixture.bookerToken(), null)
                        .getStatusCode()
                        .value());
    }

    @Test
    void expiryAndUnpaidCancellationReleaseQuotaButRefundConsumesIt() {
        String code = voucher();
        var created =
                request(
                        HttpMethod.POST,
                        "/bookings",
                        fixture.bookerToken(),
                        booking(fixture.courtId(), code));
        assertEquals(201, created.getStatusCode().value());
        long expired = created.getBody().path("id").asLong();
        doReturn(NOW.plusMinutes(15)).when(time).now();
        assertEquals(409, pay(expired, fixture.bookerToken()).getStatusCode().value());
        var replacement =
                request(
                        HttpMethod.POST,
                        "/bookings",
                        fixture.bookerToken(),
                        booking(fixture.courtId(), code));
        assertEquals(201, replacement.getStatusCode().value());
        long unpaid = replacement.getBody().path("id").asLong();
        assertEquals(
                200,
                request(
                                HttpMethod.PUT,
                                "/bookings/" + unpaid + "/cancel",
                                fixture.bookerToken(),
                                Map.of("expectedRefundAmount", BigDecimal.ZERO))
                        .getStatusCode()
                        .value());
        var paid =
                request(
                        HttpMethod.POST,
                        "/bookings",
                        fixture.bookerToken(),
                        booking(fixture.courtId(), code));
        assertEquals(201, paid.getStatusCode().value());
        long id = paid.getBody().path("id").asLong();
        assertEquals(201, pay(id, fixture.bookerToken()).getStatusCode().value());
        var quote =
                request(
                                HttpMethod.GET,
                                "/bookings/" + id + "/cancellation-quote",
                                fixture.bookerToken(),
                                null)
                        .getBody();
        assertEquals(
                0, new BigDecimal("90000").compareTo(quote.path("refundAmount").decimalValue()));
        assertEquals(
                200,
                request(
                                HttpMethod.PUT,
                                "/bookings/" + id + "/cancel",
                                fixture.bookerToken(),
                                Map.of(
                                        "expectedRefundAmount",
                                        quote.path("refundAmount").decimalValue()))
                        .getStatusCode()
                        .value());
        assertEquals(
                409,
                request(
                                HttpMethod.POST,
                                "/bookings",
                                fixture.bookerToken(),
                                booking(fixture.courtId(), code))
                        .getStatusCode()
                        .value());
        assertEquals(
                201,
                request(
                                HttpMethod.POST,
                                "/bookings",
                                fixture.bookerToken(),
                                booking(fixture.courtId(), ""))
                        .getStatusCode()
                        .value());
        var history =
                request(HttpMethod.GET, "/payments/my", fixture.bookerToken(), null).getBody();
        assertEquals(1, history.path("totalElements").asInt());
        assertEquals("REFUNDED", history.path("content").get(0).path("status").asText());
    }
}
