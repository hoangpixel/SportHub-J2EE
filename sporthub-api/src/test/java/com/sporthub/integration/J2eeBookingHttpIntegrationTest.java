package com.sporthub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.sporthub.entity.*;
import com.sporthub.enums.UserStatus;
import com.sporthub.service.BookingTime;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationContext;
import org.springframework.http.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.doReturn;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "spring.datasource.url=jdbc:h2:mem:j2ee_http;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
            "sporthub.payment.mock-enabled=true"
        })
class J2eeBookingHttpIntegrationTest {
    protected static final LocalDateTime NOW = LocalDateTime.of(2030, 1, 1, 10, 0);
    @Autowired protected ApplicationContext context;
    @Autowired protected TestRestTemplate http;
    @Autowired protected EntityManager manager;
    @Autowired protected PlatformTransactionManager transactions;
    @SpyBean protected BookingTime time;
    protected J2eeBookingFixtures.Fixture fixture;

    @BeforeEach
    void setUp() {
        http.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
        doReturn(NOW).when(time).now();
        fixture = J2eeBookingFixtures.create(context, NOW);
    }

    protected ResponseEntity<JsonNode> request(
            HttpMethod method, String path, String token, Object body) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return http.exchange(
                "/api" + path, method, new HttpEntity<>(body, headers), JsonNode.class);
    }

    protected Map<String, Object> booking(Long courtId, String voucher) {
        return Map.of(
                "courtId",
                courtId,
                "bookingDate",
                fixture.date().toString(),
                "timeSlotIds",
                List.of(fixture.slotId()),
                "bookingType",
                "PRIVATE",
                "voucherCode",
                voucher);
    }

    protected long create() {
        var response =
                request(
                        HttpMethod.POST,
                        "/bookings",
                        fixture.bookerToken(),
                        booking(fixture.courtId(), ""));
        assertEquals(201, response.getStatusCode().value(), response.toString());
        return response.getBody().get("id").asLong();
    }

    protected ResponseEntity<JsonNode> pay(long id, String token) {
        return request(
                HttpMethod.POST,
                "/payments",
                token,
                Map.of("bookingId", id, "paymentMethod", "BANK_TRANSFER"));
    }

    private Map<String, Object> confirmed(String voucher) {
        var body = new java.util.LinkedHashMap<String, Object>(booking(fixture.courtId(), voucher));
        return confirm(body);
    }

    private Map<String, Object> confirm(Map<String, Object> body) {
        var quote = request(HttpMethod.POST, "/bookings/quote", fixture.bookerToken(), body);
        assertEquals(200, quote.getStatusCode().value(), quote.toString());
        assertTrue(quote.getBody().path("voucherValid").asBoolean(), quote.toString());
        var result = new java.util.LinkedHashMap<String, Object>(body);
        result.put("expectedTotal", quote.getBody().path("totalAmount").decimalValue());
        result.put("revision", quote.getBody().path("revision").asText());
        result.put("requestId", UUID.randomUUID().toString());
        return result;
    }

    private void changePrice(java.math.BigDecimal price) {
        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        status ->
                                manager.createQuery(
                                                "select p from CourtPrice p where p.court.id=:court",
                                                CourtPrice.class)
                                        .setParameter("court", fixture.courtId())
                                        .getResultList()
                                        .forEach(p -> p.setPrice(price)));
    }

    private Map<String, Object> reservation(Map<String, Object> body) {
        var result = new java.util.LinkedHashMap<String, Object>(body);
        result.put("date", result.remove("bookingDate"));
        result.remove("courtId");
        result.remove("bookingType");
        return result;
    }

    private String makeVoucher() {
        String code =
                ("QUOTE_" + UUID.randomUUID().toString().substring(0, 8))
                        .toUpperCase(java.util.Locale.ROOT);
        var response =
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
                                "startAt",
                                NOW.minusDays(1).toString(),
                                "endAt",
                                NOW.plusDays(3).toString(),
                                "usageLimit",
                                1,
                                "perUserLimit",
                                1));
        assertEquals(201, response.getStatusCode().value());
        return code;
    }

    @Test
    void quotePriceChangeRequiresExplicitReconfirmationAndRollsBackUsage() {
        String voucher = makeVoucher();
        var body = confirmed(voucher);
        changePrice(new BigDecimal("120000"));
        var conflict = request(HttpMethod.POST, "/bookings", fixture.bookerToken(), body);
        assertEquals(409, conflict.getStatusCode().value());
        assertEquals("QUOTE_CHANGED", conflict.getBody().path("code").asText());
        assertEquals(
                0,
                new BigDecimal("110000")
                        .compareTo(
                                conflict.getBody()
                                        .path("currentQuote")
                                        .path("totalAmount")
                                        .decimalValue()));
        var jdbc = context.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
        assertEquals(
                0,
                jdbc.queryForObject(
                        "select count(*) from voucher_usages u join vouchers v on v.id=u.voucher_id where v.code=?",
                        Integer.class,
                        voucher));
        body.put(
                "expectedTotal",
                conflict.getBody().path("currentQuote").path("totalAmount").decimalValue());
        body.put("revision", conflict.getBody().path("currentQuote").path("revision").asText());
        var created = request(HttpMethod.POST, "/bookings", fixture.bookerToken(), body);
        assertEquals(201, created.getStatusCode().value(), created.toString());
        assertEquals(
                0,
                new BigDecimal("110000")
                        .compareTo(created.getBody().path("totalAmount").decimalValue()));
        assertEquals(
                201,
                pay(created.getBody().path("id").asLong(), fixture.bookerToken())
                        .getStatusCode()
                        .value());
    }

    @Test
    void revisionDetectsSameTotalWhenSlotPricesAreRedistributed() {
        long extra =
                new TransactionTemplate(transactions)
                        .execute(
                                status -> {
                                    var slot = new TimeSlot();
                                    slot.setStartTime(java.time.LocalTime.of(19, 0));
                                    slot.setEndTime(java.time.LocalTime.of(20, 0));
                                    var found =
                                            manager.createQuery(
                                                            "select s from TimeSlot s where s.startTime=:start and s.endTime=:end",
                                                            TimeSlot.class)
                                                    .setParameter("start", slot.getStartTime())
                                                    .setParameter("end", slot.getEndTime())
                                                    .getResultList();
                                    if (found.isEmpty()) manager.persist(slot);
                                    else slot = found.getFirst();
                                    var p = new CourtPrice();
                                    p.setCourt(manager.find(Court.class, fixture.courtId()));
                                    p.setTimeSlot(slot);
                                    p.setPrice(new BigDecimal("100000"));
                                    manager.persist(p);
                                    return slot.getId();
                                });
        var input = new java.util.LinkedHashMap<String, Object>(booking(fixture.courtId(), ""));
        input.put("timeSlotIds", List.of(fixture.slotId(), extra));
        var body = confirm(input);
        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        status ->
                                manager.createQuery(
                                                "select p from CourtPrice p where p.court.id=:court",
                                                CourtPrice.class)
                                        .setParameter("court", fixture.courtId())
                                        .getResultList()
                                        .forEach(
                                                p ->
                                                        p.setPrice(
                                                                new BigDecimal(
                                                                        p.getTimeSlot()
                                                                                        .getId()
                                                                                        .equals(
                                                                                                extra)
                                                                                ? "80000"
                                                                                : "120000"))));
        var response = request(HttpMethod.POST, "/bookings", fixture.bookerToken(), body);
        assertEquals(409, response.getStatusCode().value());
        assertEquals("QUOTE_CHANGED", response.getBody().path("code").asText());
        assertEquals(
                0,
                new BigDecimal("200000")
                        .compareTo(
                                response.getBody()
                                        .path("currentQuote")
                                        .path("totalAmount")
                                        .decimalValue()));
        assertNotEquals(
                body.get("revision"),
                response.getBody().path("currentQuote").path("revision").asText());
    }

    @Test
    void voucherOnlyChangeAtSameTotalAlsoInvalidatesRevision() {
        String code = makeVoucher();
        var body = confirmed(code);
        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        status ->
                                manager.createQuery(
                                                "select v from Voucher v where v.code=:code",
                                                Voucher.class)
                                        .setParameter("code", code)
                                        .getSingleResult()
                                        .setEndAt(NOW.plusDays(4)));
        var response = request(HttpMethod.POST, "/bookings", fixture.bookerToken(), body);
        assertEquals(409, response.getStatusCode().value());
        assertEquals("QUOTE_CHANGED", response.getBody().path("code").asText());
        assertEquals(
                0,
                new BigDecimal("90000")
                        .compareTo(
                                response.getBody()
                                        .path("currentQuote")
                                        .path("totalAmount")
                                        .decimalValue()));
    }

    @Test
    void retryAcrossEndpointsReturnsOriginalEvenAfterVoucherExpiresAndDatePasses() {
        var body = confirmed(makeVoucher());
        var created = request(HttpMethod.POST, "/bookings", fixture.bookerToken(), body);
        assertEquals(201, created.getStatusCode().value());
        doReturn(NOW.plusDays(5)).when(time).now();
        changePrice(new BigDecimal("130000"));
        var replay =
                request(
                        HttpMethod.POST,
                        "/courts/" + fixture.courtId() + "/reservations",
                        fixture.bookerToken(),
                        reservation(body));
        assertEquals(200, replay.getStatusCode().value(), replay.toString());
        assertEquals(created.getBody().path("id"), replay.getBody().path("id"));
        var denied = request(HttpMethod.POST, "/bookings", fixture.strangerToken(), body);
        assertEquals(409, denied.getStatusCode().value());
        body.put("note", "different request");
        assertEquals(
                409,
                request(HttpMethod.POST, "/bookings", fixture.bookerToken(), body)
                        .getStatusCode()
                        .value());
    }

    @Test
    void expiredVoucherReturnsCurrentQuoteWithoutReservingOrSilentlyDroppingCode() {
        var body = confirmed(makeVoucher());
        doReturn(NOW.plusDays(4)).when(time).now();

        body.put("bookingDate", NOW.plusDays(6).toLocalDate().toString());

        body.put("bookingDate", fixture.date().plusWeeks(1).toString());
        var preview = request(HttpMethod.POST, "/bookings/quote", fixture.bookerToken(), body);
        assertEquals(200, preview.getStatusCode().value(), preview.toString());
        assertFalse(preview.getBody().path("voucherValid").asBoolean());
        var response = request(HttpMethod.POST, "/bookings", fixture.bookerToken(), body);
        assertEquals(409, response.getStatusCode().value());
        assertEquals("QUOTE_CHANGED", response.getBody().path("code").asText());
        assertFalse(response.getBody().path("currentQuote").path("voucherValid").asBoolean());
        assertEquals(
                body.get("voucherCode"),
                response.getBody().path("currentQuote").path("voucherCode").asText());
    }

    @Test
    void simultaneousSameIdentityAcrossApisCreatesOneBookingAndUsage() throws Exception {
        var body = confirmed(makeVoucher());
        try (var executor = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            var first =
                    executor.submit(
                            () -> {
                                start.await();
                                return request(
                                        HttpMethod.POST, "/bookings", fixture.bookerToken(), body);
                            });
            var second =
                    executor.submit(
                            () -> {
                                start.await();
                                return request(
                                        HttpMethod.POST,
                                        "/courts/" + fixture.courtId() + "/reservations",
                                        fixture.bookerToken(),
                                        reservation(body));
                            });
            start.countDown();
            var a = first.get(20, TimeUnit.SECONDS);
            var b = second.get(20, TimeUnit.SECONDS);
            assertEquals(201, a.getStatusCode().value(), a.toString());
            assertTrue(List.of(200, 201).contains(b.getStatusCode().value()), b.toString());
            assertEquals(a.getBody().path("id"), b.getBody().path("id"));
            var jdbc = context.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
            assertEquals(
                    1,
                    jdbc.queryForObject(
                            "select count(*) from voucher_usages where booking_id=?",
                            Integer.class,
                            a.getBody().path("id").asLong()));
        }
    }

    @Test
    void quoteRequiresCurrentCreatePermission() {
        assertEquals(
                401,
                request(HttpMethod.POST, "/bookings/quote", null, booking(fixture.courtId(), ""))
                        .getStatusCode()
                        .value());

        var jdbc = context.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
        String role = "NO_BOOK_" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("insert into roles(name) values(?)", role);
        Long roleId = jdbc.queryForObject("select id from roles where name=?", Long.class, role);
        jdbc.update("update user_roles set role_id=? where user_id=?", roleId, fixture.ownerId());
        assertEquals(
                403,
                request(
                                HttpMethod.POST,
                                "/bookings/quote",
                                fixture.ownerToken(),
                                booking(fixture.courtId(), ""))
                        .getStatusCode()
                        .value());
    }

    @Test
    void differentCustomersAcrossApisCannotReserveTheSameSlot() throws Exception {
        var firstBody = confirmed("");
        var otherQuote =
                request(
                        HttpMethod.POST,
                        "/bookings/quote",
                        fixture.strangerToken(),
                        booking(fixture.courtId(), ""));
        assertEquals(200, otherQuote.getStatusCode().value());
        var otherBody = new java.util.LinkedHashMap<String, Object>(firstBody);
        otherBody.put("requestId", UUID.randomUUID().toString());
        otherBody.put("revision", otherQuote.getBody().path("revision").asText());
        try (var executor = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            var a =
                    executor.submit(
                            () -> {
                                start.await();
                                return request(
                                                HttpMethod.POST,
                                                "/bookings",
                                                fixture.bookerToken(),
                                                firstBody)
                                        .getStatusCode()
                                        .value();
                            });
            var b =
                    executor.submit(
                            () -> {
                                start.await();
                                return request(
                                                HttpMethod.POST,
                                                "/courts/" + fixture.courtId() + "/reservations",
                                                fixture.strangerToken(),
                                                reservation(otherBody))
                                        .getStatusCode()
                                        .value();
                            });
            start.countDown();
            var statuses =
                    new java.util.ArrayList<>(
                            List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS)));
            statuses.sort(Integer::compareTo);
            assertEquals(List.of(201, 409), statuses);
        }
    }

    @Test
    void reservationEndpointSharesHoldPaymentAndIdempotencyWithBookingEndpoint() {
        String path = "/courts/" + fixture.courtId() + "/reservations";
        var body =
                Map.of(
                        "date",
                        fixture.date().toString(),
                        "timeSlotIds",
                        List.of(fixture.slotId()),
                        "expectedTotal",
                        100000,
                        "requestId",
                        UUID.randomUUID().toString());
        var created = request(HttpMethod.POST, path, fixture.bookerToken(), body);
        assertEquals(201, created.getStatusCode().value(), created.toString());
        long id = created.getBody().get("id").asLong();
        assertEquals(
                200,
                request(HttpMethod.POST, path, fixture.bookerToken(), body)
                        .getStatusCode()
                        .value());
        assertEquals(
                409,
                request(
                                HttpMethod.POST,
                                "/bookings",
                                fixture.strangerToken(),
                                booking(fixture.courtId(), ""))
                        .getStatusCode()
                        .value());
        assertEquals(201, pay(id, fixture.bookerToken()).getStatusCode().value());
        assertEquals(409, pay(id, fixture.bookerToken()).getStatusCode().value());
    }

    @Test
    void expiredBookingHoldIsReleasedForReservationEndpoint() {
        create();
        String path = "/courts/" + fixture.courtId() + "/reservations";
        var body =
                Map.of(
                        "date",
                        fixture.date().toString(),
                        "timeSlotIds",
                        List.of(fixture.slotId()),
                        "expectedTotal",
                        100000,
                        "requestId",
                        UUID.randomUUID().toString());
        assertEquals(
                409,
                request(HttpMethod.POST, path, fixture.strangerToken(), body)
                        .getStatusCode()
                        .value());
        doReturn(NOW.plusMinutes(15)).when(time).now();
        var response = request(HttpMethod.POST, path, fixture.strangerToken(), body);
        assertEquals(201, response.getStatusCode().value(), response.toString());
    }

    @Test
    void ownerWithVoucherGrantCanManageVouchers() {
        grantOwnerVoucherManagement();
        try {
            verifyOwnerVoucherOperations();
        } finally {
            revokeOwnerVoucherManagement();
        }
    }

    protected void grantOwnerVoucherManagement() {
        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        tx -> {
                            var role =
                                    manager.createQuery(
                                                    "select r from Role r where r.name='OWNER'",
                                                    Role.class)
                                            .getSingleResult();
                            var permission =
                                    manager.createQuery(
                                                    "select p from Permission p where p.code='MANAGE_VOUCHERS'",
                                                    Permission.class)
                                            .getResultStream()
                                            .findFirst()
                                            .orElseGet(
                                                    () -> {
                                                        var created = new Permission();
                                                        created.setCode("MANAGE_VOUCHERS");
                                                        manager.persist(created);
                                                        return created;
                                                    });
                            var link = new RolePermission();
                            link.setRole(role);
                            link.setPermission(permission);
                            link.setId(new RolePermissionId(role.getId(), permission.getId()));
                            manager.persist(link);
                        });
    }

    protected void revokeOwnerVoucherManagement() {
        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        tx ->
                                manager.createQuery(
                                                "delete from RolePermission rp where rp.role.name='OWNER' and rp.permission.code='MANAGE_VOUCHERS'")
                                        .executeUpdate());
    }

    private void verifyOwnerVoucherOperations() {
        String code =
                ("OWNER_" + UUID.randomUUID().toString().substring(0, 8))
                        .toUpperCase(java.util.Locale.ROOT);
        var terms =
                new java.util.HashMap<String, Object>(
                        Map.of(
                                "code",
                                code,
                                "discountType",
                                "FIXED",
                                "discountValue",
                                10000,
                                "startAt",
                                NOW.minusDays(1).toString(),
                                "endAt",
                                NOW.plusDays(3).toString()));
        String path = "/admin/vouchers";
        String ownerToken = fixture.ownerToken();
        assertEquals(
                403,
                request(HttpMethod.GET, path, fixture.bookerToken(), null).getStatusCode().value());
        assertEquals(
                403,
                request(HttpMethod.POST, path, fixture.bookerToken(), terms)
                        .getStatusCode()
                        .value());
        var created = request(HttpMethod.POST, path, ownerToken, terms);
        assertEquals(201, created.getStatusCode().value(), created.toString());
        var list = request(HttpMethod.GET, path + "?keyword=" + code, ownerToken, null);
        assertEquals(code, list.getBody().path("content").path(0).path("code").asText());
        String voucherPath = path + "/" + created.getBody().path("id").asLong();
        var detail = request(HttpMethod.GET, voucherPath, ownerToken, null);
        assertEquals(200, detail.getStatusCode().value());
        terms.put("expectedRevision", detail.getBody().path("revision").asText());
        terms.put("discountValue", 15000);
        var edited = request(HttpMethod.PUT, voucherPath, ownerToken, terms);
        assertEquals(200, edited.getStatusCode().value(), edited.toString());
        assertEquals(15000, edited.getBody().path("discountValue").asInt());
        assertEquals(
                200,
                request(HttpMethod.GET, voucherPath + "/usages", ownerToken, null)
                        .getStatusCode()
                        .value());
        for (String state : List.of("INACTIVE", "ACTIVE")) {
            var updated =
                    request(
                            HttpMethod.PUT,
                            voucherPath + "/status?status=" + state,
                            ownerToken,
                            null);
            assertEquals(200, updated.getStatusCode().value());
            assertEquals(state, updated.getBody().path("status").asText());
        }
    }

    @Test
    void publicVenueEndpointsReturnTheNumberOfCourts() {
        var court = request(HttpMethod.GET, "/courts/" + fixture.courtId(), null, null);
        long venueId = court.getBody().path("venueId").asLong();
        assertTrue(venueId > 0);
        var courts = request(HttpMethod.GET, "/courts?venueId=" + venueId, null, null);
        long totalCourts = courts.getBody().path("totalElements").asLong();
        assertTrue(totalCourts > 0);
        var detail = request(HttpMethod.GET, "/venues/" + venueId, null, null);
        assertEquals(totalCourts, detail.getBody().path("totalCourts").asLong(-1));
        var list = request(HttpMethod.GET, "/venues?size=100", null, null);
        assertTrue(
                java.util.stream.StreamSupport.stream(
                                list.getBody().path("content").spliterator(), false)
                        .anyMatch(
                                row ->
                                        row.path("id").asLong() == venueId
                                                && row.path("totalCourts").asLong(-1)
                                                        == totalCourts));
    }

    @Test
    void realHttpBookingPaymentCompletionReviewAndDashboard() {
        long id = create();
        assertEquals(
                409,
                request(
                                HttpMethod.POST,
                                "/bookings",
                                fixture.bookerToken(),
                                booking(fixture.courtId(), ""))
                        .getStatusCode()
                        .value());
        assertEquals(403, pay(id, fixture.strangerToken()).getStatusCode().value());
        assertEquals(201, pay(id, fixture.bookerToken()).getStatusCode().value());
        assertEquals(409, pay(id, fixture.bookerToken()).getStatusCode().value());
        var review =
                Map.of(
                        "bookingId",
                        id,
                        "courtId",
                        fixture.courtId(),
                        "rating",
                        5,
                        "comment",
                        "J2EE isolated HTTP check");
        assertEquals(
                409,
                request(HttpMethod.POST, "/reviews", fixture.bookerToken(), review)
                        .getStatusCode()
                        .value());
        assertEquals(
                409,
                request(HttpMethod.PUT, "/bookings/" + id + "/complete", fixture.ownerToken(), null)
                        .getStatusCode()
                        .value());
        doReturn(fixture.date().atTime(20, 0)).when(time).now();
        assertEquals(
                200,
                request(HttpMethod.PUT, "/bookings/" + id + "/complete", fixture.ownerToken(), null)
                        .getStatusCode()
                        .value());
        assertEquals(
                403,
                request(HttpMethod.POST, "/reviews", fixture.strangerToken(), review)
                        .getStatusCode()
                        .value());
        var fractionalReview = new java.util.HashMap<String, Object>(review);
        fractionalReview.put("rating", 4.5);
        assertEquals(
                400,
                request(HttpMethod.POST, "/reviews", fixture.bookerToken(), fractionalReview)
                        .getStatusCode()
                        .value());
        var createdReview = request(HttpMethod.POST, "/reviews", fixture.bookerToken(), review);
        assertEquals(201, createdReview.getStatusCode().value());
        long reviewId = createdReview.getBody().path("id").asLong();
        String ownerReviewPath = "/owner/reviews/" + reviewId + "/status";
        var otherOwner = J2eeBookingFixtures.create(context, NOW);
        var hide = Map.of("status", "HIDDEN");
        assertEquals(
                403,
                request(HttpMethod.PUT, ownerReviewPath, otherOwner.ownerToken(), hide)
                        .getStatusCode()
                        .value());
        assertEquals(
                403,
                request(HttpMethod.PUT, ownerReviewPath, fixture.bookerToken(), hide)
                        .getStatusCode()
                        .value());
        assertEquals(
                403,
                request(
                                HttpMethod.PUT,
                                "/admin/reviews/" + reviewId + "/status",
                                fixture.ownerToken(),
                                hide)
                        .getStatusCode()
                        .value());
        var hidden = request(HttpMethod.PUT, ownerReviewPath, fixture.ownerToken(), hide);
        assertEquals(200, hidden.getStatusCode().value());
        assertEquals("HIDDEN", hidden.getBody().path("status").asText());
        var visible =
                request(
                        HttpMethod.PUT,
                        ownerReviewPath,
                        fixture.ownerToken(),
                        Map.of("status", "VISIBLE"));
        assertEquals(200, visible.getStatusCode().value());
        assertEquals("VISIBLE", visible.getBody().path("status").asText());
        assertEquals(
                409,
                request(HttpMethod.POST, "/reviews", fixture.bookerToken(), review)
                        .getStatusCode()
                        .value());
        var rating =
                request(HttpMethod.GET, "/courts/" + fixture.courtId() + "/rating", null, null);
        assertEquals(5.0, rating.getBody().asDouble());
        var community = request(HttpMethod.GET, "/reviews/public/latest", null, null);
        assertEquals(200, community.getStatusCode().value());
        assertTrue(
                java.util.stream.StreamSupport.stream(community.getBody().spliterator(), false)
                        .anyMatch(
                                row ->
                                        "J2EE isolated HTTP check"
                                                        .equals(row.path("comment").asText())
                                                && row.path("courtName").isTextual()
                                                && !row.has("userId")));
        var dashboard = request(HttpMethod.GET, "/owner/dashboard", fixture.ownerToken(), null);
        assertEquals(200, dashboard.getStatusCode().value());
        assertEquals(1, dashboard.getBody().get("completedBookingCount").asInt());
        assertEquals(
                0,
                new BigDecimal("100000")
                        .compareTo(dashboard.getBody().get("revenue").decimalValue()));
    }

    @Test
    void refundIsQuotedOwnedAndIdempotent() {
        long id = create();
        assertEquals(201, pay(id, fixture.bookerToken()).getStatusCode().value());
        var quote =
                request(
                        HttpMethod.GET,
                        "/bookings/" + id + "/cancellation-quote",
                        fixture.bookerToken(),
                        null);
        assertEquals(200, quote.getStatusCode().value());
        var body =
                Map.of("expectedRefundAmount", quote.getBody().get("refundAmount").decimalValue());
        assertEquals(
                403,
                request(
                                HttpMethod.PUT,
                                "/bookings/" + id + "/cancel",
                                fixture.strangerToken(),
                                body)
                        .getStatusCode()
                        .value());
        assertEquals(
                200,
                request(HttpMethod.PUT, "/bookings/" + id + "/cancel", fixture.bookerToken(), body)
                        .getStatusCode()
                        .value());
        assertEquals(
                200,
                request(HttpMethod.PUT, "/bookings/" + id + "/cancel", fixture.bookerToken(), body)
                        .getStatusCode()
                        .value());
        var payments =
                request(HttpMethod.GET, "/payments/my", fixture.bookerToken(), null)
                        .getBody()
                        .get("content");
        assertEquals(1, payments.size());
        assertEquals("REFUNDED", payments.get(0).get("status").asText());
    }

    @Test
    void holdExpiresAndDisabledJwtLosesWritePermission() {
        long id = create();
        assertEquals(
                401,
                request(HttpMethod.POST, "/bookings", null, booking(fixture.secondCourtId(), ""))
                        .getStatusCode()
                        .value());
        assertEquals(
                403,
                request(HttpMethod.GET, "/admin/payments", fixture.bookerToken(), null)
                        .getStatusCode()
                        .value());
        doReturn(NOW.plusMinutes(15)).when(time).now();
        assertEquals(409, pay(id, fixture.bookerToken()).getStatusCode().value());
        assertEquals(
                "EXPIRED",
                request(HttpMethod.GET, "/bookings/" + id, fixture.bookerToken(), null)
                        .getBody()
                        .get("status")
                        .asText());
        assertEquals(
                201,
                request(
                                HttpMethod.POST,
                                "/bookings",
                                fixture.strangerToken(),
                                booking(fixture.courtId(), ""))
                        .getStatusCode()
                        .value());
        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        status ->
                                manager.find(User.class, fixture.bookerId())
                                        .setStatus(UserStatus.INACTIVE));
        assertEquals(
                401,
                request(
                                HttpMethod.POST,
                                "/bookings",
                                fixture.bookerToken(),
                                booking(fixture.secondCourtId(), ""))
                        .getStatusCode()
                        .value());
    }

    @Test
    void concurrentBookingAndPaymentDoNotDuplicateRows() throws Exception {
        try (var executor = Executors.newFixedThreadPool(2)) {
            CountDownLatch start = new CountDownLatch(1);
            var first =
                    executor.submit(
                            () -> {
                                start.await();
                                return request(
                                        HttpMethod.POST,
                                        "/bookings",
                                        fixture.bookerToken(),
                                        booking(fixture.courtId(), ""));
                            });
            var second =
                    executor.submit(
                            () -> {
                                start.await();
                                return request(
                                        HttpMethod.POST,
                                        "/bookings",
                                        fixture.bookerToken(),
                                        booking(fixture.courtId(), ""));
                            });
            start.countDown();
            var replies =
                    List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
            assertEquals(
                    List.of(201, 409),
                    replies.stream().map(reply -> reply.getStatusCode().value()).sorted().toList());
            long id =
                    replies.stream()
                            .filter(reply -> reply.getStatusCode().value() == 201)
                            .findFirst()
                            .orElseThrow()
                            .getBody()
                            .get("id")
                            .asLong();
            CountDownLatch payStart = new CountDownLatch(1);
            var firstPay =
                    executor.submit(
                            () -> {
                                payStart.await();
                                return pay(id, fixture.bookerToken()).getStatusCode().value();
                            });
            var secondPay =
                    executor.submit(
                            () -> {
                                payStart.await();
                                return pay(id, fixture.bookerToken()).getStatusCode().value();
                            });
            payStart.countDown();
            assertEquals(
                    List.of(201, 409),
                    List.of(firstPay.get(20, TimeUnit.SECONDS), secondPay.get(20, TimeUnit.SECONDS))
                            .stream()
                            .sorted()
                            .toList());
        }
    }

    @Test
    void voucherQuotaSerializesAcrossDifferentCourts() throws Exception {
        String code = "CHECK_" + UUID.randomUUID().toString().substring(0, 8);
        var voucher =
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
                        1);
        assertEquals(
                201,
                request(HttpMethod.POST, "/admin/vouchers", fixture.adminToken(), voucher)
                        .getStatusCode()
                        .value());
        try (var executor = Executors.newFixedThreadPool(2)) {
            CountDownLatch start = new CountDownLatch(1);
            var first =
                    executor.submit(
                            () -> {
                                start.await();
                                return request(
                                                HttpMethod.POST,
                                                "/bookings",
                                                fixture.bookerToken(),
                                                booking(fixture.courtId(), code))
                                        .getStatusCode()
                                        .value();
                            });
            var second =
                    executor.submit(
                            () -> {
                                start.await();
                                return request(
                                                HttpMethod.POST,
                                                "/bookings",
                                                fixture.strangerToken(),
                                                booking(fixture.secondCourtId(), code))
                                        .getStatusCode()
                                        .value();
                            });
            start.countDown();
            assertEquals(
                    List.of(201, 409),
                    List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS))
                            .stream()
                            .sorted()
                            .toList());
        }
    }

    @Test
    void matchOccupancyBlocksCreateAndPaymentButAllowsAdjacentSlot() {
        long id = create();
        Long matchId =
                new TransactionTemplate(transactions)
                        .execute(
                                status -> {
                                    Tournament tournament = new Tournament();
                                    tournament.setName("Synthetic tournament");
                                    tournament.setSport(
                                            manager.find(Sport.class, fixture.sportId()));
                                    tournament.setCreatedBy(
                                            manager.find(User.class, fixture.ownerId()));
                                    tournament.setStartDate(fixture.date());
                                    tournament.setEndDate(fixture.date());
                                    manager.persist(tournament);
                                    TournamentRound round = new TournamentRound();
                                    round.setTournament(tournament);
                                    round.setRoundNumber(1);
                                    manager.persist(round);
                                    Match match = new Match();
                                    match.setTournament(tournament);
                                    match.setRound(round);
                                    match.setMatchNumber(1);
                                    match.setCourt(manager.find(Court.class, fixture.courtId()));
                                    match.setScheduledStartAt(fixture.date().atTime(18, 30));
                                    match.setScheduledEndAt(fixture.date().atTime(19, 30));
                                    manager.persist(match);
                                    return match.getId();
                                });
        assertEquals(409, pay(id, fixture.bookerToken()).getStatusCode().value());
        doReturn(NOW.plusMinutes(16)).when(time).now();
        assertEquals(
                409,
                request(
                                HttpMethod.POST,
                                "/bookings",
                                fixture.bookerToken(),
                                booking(fixture.courtId(), ""))
                        .getStatusCode()
                        .value());
        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        status -> {
                            Match match = manager.find(Match.class, matchId);
                            match.setScheduledStartAt(fixture.date().atTime(19, 0));
                            match.setScheduledEndAt(fixture.date().atTime(20, 0));
                        });
        assertEquals(
                201,
                request(
                                HttpMethod.POST,
                                "/bookings",
                                fixture.bookerToken(),
                                booking(fixture.courtId(), ""))
                        .getStatusCode()
                        .value());
    }
}
