package com.sporthub.integration;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sporthub.entity.*;
import com.sporthub.service.PayosGateway;
import com.sporthub.service.PayosReconciliation;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.HttpMethod;
import org.springframework.transaction.support.TransactionTemplate;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "spring.datasource.url=jdbc:h2:mem:payos_http;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
            "sporthub.test.booking-refunds=true",
            "sporthub.payment.mock-enabled=true",
            "sporthub.payment.payos-reconciliation.interval-ms=3600000",
            "PAYOS_ENABLED=true",
            "PAYOS_CLIENT_ID=synthetic",
            "PAYOS_API_KEY=synthetic",
            "PAYOS_CHECKSUM_KEY=test-only-payos-key"
        })
class PayosHttpIntegrationTest extends J2eeBookingHttpIntegrationTest {
    @SpyBean PayosGateway gateway;
    @SpyBean com.sporthub.service.ContractScope contracts;
    @SpyBean com.sporthub.repository.BookingRefundRequestRepository refundRequests;
    @Autowired PayosReconciliation reconciliation;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final ObjectMapper json = new ObjectMapper();

    @BeforeEach
    void provider() throws java.io.IOException {
        jdbc.execute("CREATE TABLE IF NOT EXISTS booking_attendance (booking_detail_id BIGINT PRIMARY KEY, checked_in_at TIMESTAMP)");
        try (var resource = new org.springframework.core.io.ClassPathResource(
                "db/booking/V28__booking_refund_requests.sql").getInputStream()) {
            // H2 fixture only. MySQL migration execution is reserved for QA.
            jdbc.execute(new String(resource.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("CREATE TABLE ", "CREATE TABLE IF NOT EXISTS ")
                    .replace("VARCHAR(100) NOT NULL", "VARCHAR(100) NULL")
                    .replace("VARCHAR(34) NOT NULL", "VARCHAR(34) NULL")
                    .replace("VARCHAR(120) NOT NULL", "VARCHAR(120) NULL")
                    .replace("confirmed_at DATETIME(6) NULL,", """
                            confirmed_at DATETIME(6) NULL,
                            transfer_started_at DATETIME(6) NULL,
                            confirmed_by BIGINT NULL,
                            transfer_workflow BOOLEAN NULL,
                            """));
        }
        doAnswer(
                        call ->
                                json.valueToTree(
                                        Map.of(
                                                "paymentLinkId",
                                                "testlink" + call.getArgument(0, Long.class),
                                                "orderCode",
                                                call.getArgument(0, Long.class),
                                                "amount",
                                                call.getArgument(1, Long.class),
                                                "checkoutUrl",
                                                "https://pay.payos.vn/web/testlink"
                                                        + call.getArgument(0, Long.class),
                                                "qrCode",
                                                "test-only-qr")))
                .when(gateway)
                .create(anyLong(), anyLong(), anyLong(), anyLong());
        doAnswer(
                        call -> {
                            long order = call.getArgument(0);
                            return json.valueToTree(
                                    Map.of(
                                            "paymentLinkId",
                                            "testlink" + order,
                                            "orderCode",
                                            order,
                                            "amount",
                                            call.getArgument(1, Long.class),
                                            "checkoutUrl",
                                            "https://pay.payos.vn/web/testlink" + order));
                        })
                .when(gateway)
                .createForGroup(anyLong(), anyLong(), anyLong(), anyLong());
        doReturn(json.createObjectNode().put("status", "PENDING"))
                .when(gateway)
                .lookup(anyString());
    }

    private JsonNode start(long id) {
        var r =
                request(
                        HttpMethod.POST,
                        "/payments/payos/bookings/" + id,
                        fixture.bookerToken(),
                        Map.of());
        assertEquals(200, r.getStatusCode().value(), r.toString());
        return r.getBody();
    }

    private ObjectNode webhook(JsonNode receipt, long amount, String reference) throws Exception {
        var d = json.createObjectNode();
        d.put("orderCode", receipt.path("orderCode").longValue());
        d.put("paymentLinkId", "testlink" + receipt.path("orderCode").longValue());
        d.put("amount", amount);
        d.put("reference", reference);
        d.put("code", "00");
        d.put("currency", "VND");
        var body = json.createObjectNode();
        body.set("data", d);
        body.put("success", false);
        body.put("code", "99");
        return resign(body);
    }

    private ObjectNode resign(ObjectNode body) throws Exception {
        var sorted = new TreeMap<String, String>();
        body.path("data")
                .fields()
                .forEachRemaining(e -> sorted.put(e.getKey(), e.getValue().asText()));
        String canonical =
                sorted.entrySet().stream()
                        .map(e -> e.getKey() + "=" + e.getValue())
                        .collect(java.util.stream.Collectors.joining("&"));
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(
                new SecretKeySpec(
                        "test-only-payos-key".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        body.put(
                "signature",
                HexFormat.of().formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8))));

        return body;
    }

    private void send(Object body) {
        var r = request(HttpMethod.POST, "/payments/payos/webhook", null, body);
        assertEquals(200, r.getStatusCode().value(), r.toString());
    }

    private ObjectNode paidLink(JsonNode receipt, String reference) {
        var order = receipt.path("orderCode").longValue();
        var link =
                json.createObjectNode()
                        .put("id", "testlink" + order)
                        .put("orderCode", order)
                        .put("amount", 100000)
                        .put("amountPaid", 100000)
                        .put("amountRemaining", 0)
                        .put("status", "PAID");
        link.putArray("transactions")
                .addObject()
                .put("amount", 100000)
                .put("reference", reference)
                .put("transactionDateTime", NOW.atOffset(ZoneOffset.ofHours(7)).toString());
        return link;
    }

    private void allowOwner() {
        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        tx -> {
                            var owner =
                                    manager.createQuery(
                                                    "select r from Role r where r.name = 'OWNER'",
                                                    Role.class)
                                            .getSingleResult();
                            var permissions =
                                    manager.createQuery(
                                                    "select p from Permission p where p.code = 'MANAGE_OWN_COURTS'",
                                                    Permission.class)
                                            .getResultList();
                            Permission permission =
                                    permissions.isEmpty()
                                            ? new Permission()
                                            : permissions.getFirst();
                            if (permissions.isEmpty()) {
                                permission.setCode("MANAGE_OWN_COURTS");
                                manager.persist(permission);
                            }
                            var link = new RolePermissionId(owner.getId(), permission.getId());
                            if (manager.find(RolePermission.class, link) == null) {
                                var grant = new RolePermission();
                                grant.setRole(owner);
                                grant.setPermission(permission);
                                grant.setId(link);
                                manager.persist(grant);
                            }
                        });
        doNothing().when(contracts).requireOwner(fixture.ownerId());
    }

    private Map<String, Object> recurringSelection() {
        allowOwner();
        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        tx -> {
                            Court court = manager.find(Court.class, fixture.courtId());
                            court.setRecurringEnabled(true);
                            court.setRecurringDiscountOne(5);
                            court.setRecurringDiscountTwo(10);
                            court.setRecurringDiscountThree(15);
                            court.setRecurringMinSessions(4);
                            var prices =
                                    manager.createQuery(
                                                    "select p from CourtPrice p where p.court.id = :id",
                                                    CourtPrice.class)
                                            .setParameter("id", court.getId())
                                            .getResultList();
                            prices.getFirst().setPrice(new BigDecimal("100003"));
                            var later = new CourtPrice();
                            later.setCourt(court);
                            later.setTimeSlot(manager.find(TimeSlot.class, fixture.slotId()));
                            later.setEffectiveFrom(fixture.date().plusDays(7));
                            later.setPrice(new BigDecimal("101007"));
                            manager.persist(later);
                        });
        return new LinkedHashMap<>(
                Map.of(
                        "courtId",
                        fixture.courtId(),
                        "months",
                        1,
                        "startDate",
                        fixture.date().toString(),
                        "weekdays",
                        List.of(fixture.date().getDayOfWeek().getValue()),
                        "timeSlotIds",
                        List.of(fixture.slotId())));
    }

    private JsonNode recurringQuote(Map<String, Object> selection) {
        var response =
                request(HttpMethod.POST, "/booking-groups/quote", fixture.bookerToken(), selection);
        assertEquals(200, response.getStatusCode().value(), response.toString());
        return response.getBody();
    }

    private static final String REQUESTS = "/recurring-booking-requests";
    private static final String OWNER_REQUESTS = "/owner" + REQUESTS;

    private long submit(Map<String, Object> selection) {
        var response =
                request(
                        HttpMethod.POST,
                        REQUESTS,
                        fixture.bookerToken(),
                        Map.of("selection", selection, "contact", "0901234567"));
        assertEquals(201, response.getStatusCode().value(), response.toString());
        assertEquals("REQUESTED", response.getBody().path("status").asText());
        assertTrue(response.getBody().path("bookingGroupId").isNull());
        return response.getBody().path("id").asLong();
    }

    private JsonNode offer(long id, Map<String, Object> selection, int discount, int version) {
        var terms = Map.of("selection", selection, "discountPercent", discount);
        var quote =
                request(
                        HttpMethod.POST,
                        OWNER_REQUESTS + "/" + id + "/quote",
                        fixture.ownerToken(),
                        terms);
        assertEquals(200, quote.getStatusCode().value(), quote.toString());
        var response =
                request(
                        HttpMethod.PUT,
                        OWNER_REQUESTS + "/" + id + "/offer",
                        fixture.ownerToken(),
                        Map.of(
                                "terms",
                                terms,
                                "version",
                                version,
                                "revision",
                                quote.getBody().path("revision").asText(),
                                "expiresAt",
                                NOW.plusHours(2).toString()));
        assertEquals(200, response.getStatusCode().value(), response.toString());
        assertEquals("OFFERED", response.getBody().path("status").asText());
        assertTrue(response.getBody().path("bookingGroupId").isNull());
        return response.getBody();
    }

    private JsonNode createGroup(Map<String, Object> selection, JsonNode quote) {
        assertTrue(quote.path("canConfirm").asBoolean(), quote.toString());
        long id = submit(selection);
        offer(id, selection, quote.path("discountPercent").asInt(), 0);
        var path = REQUESTS + "/" + id + "/accept";
        var first = request(HttpMethod.PUT, path, fixture.bookerToken(), Map.of("version", 1));
        assertEquals(200, first.getStatusCode().value(), first.toString());
        assertEquals("PENDING_PAYMENT", first.getBody().path("status").asText());
        var replay = request(HttpMethod.PUT, path, fixture.bookerToken(), Map.of("version", 1));
        assertEquals(200, replay.getStatusCode().value(), replay.toString());
        assertEquals(
                first.getBody().path("bookingGroupId"), replay.getBody().path("bookingGroupId"));
        return request(
                        HttpMethod.GET,
                        "/booking-groups/" + first.getBody().path("bookingGroupId").asLong(),
                        fixture.bookerToken(),
                        null)
                .getBody();
    }

    private JsonNode startGroup(long id) {
        var response =
                request(
                        HttpMethod.POST,
                        "/payments/payos/booking-groups/" + id,
                        fixture.bookerToken(),
                        Map.of());
        assertEquals(200, response.getStatusCode().value(), response.toString());
        return response.getBody();
    }

    private ObjectNode groupLink(JsonNode intent, String reference, String paidAt) {
        long amount = intent.path("amount").asLong();
        var link = paidLink(intent, reference).put("amount", amount).put("amountPaid", amount);
        ((ObjectNode) link.path("transactions").get(0))
                .put("amount", amount)
                .put("transactionDateTime", paidAt);
        return link;
    }

    private ObjectNode groupWebhook(JsonNode intent, long amount, String reference)
            throws Exception {
        var webhook = webhook(intent, amount, reference);
        ((ObjectNode) webhook.path("data")).put("transactionDateTime", NOW.toString());
        return resign(webhook);
    }

    @Test
    void recurringQuoteConflictAndOnePaymentAreAtomicWithConcurrentProviderEvidence()
            throws Exception {
        var selection = recurringSelection();
        var initialQuote = recurringQuote(selection);
        assertEquals(5, initialQuote.path("sessions").size());
        assertEquals(504031, initialQuote.path("subtotal").asLong());
        long requested = submit(selection);
        offer(requested, selection, 5, 0);
        long single = create();
        var conflict =
                request(
                        HttpMethod.PUT,
                        REQUESTS + "/" + requested + "/accept",
                        fixture.bookerToken(),
                        Map.of("version", 1));
        assertEquals(409, conflict.getStatusCode().value(), conflict.toString());
        assertTrue(recurringQuote(selection).path("sessions").get(0).path("conflict").isTextual());
        selection.put("excludedDates", List.of(fixture.date().toString()));
        var quote = recurringQuote(selection);
        assertEquals(5, quote.path("discountPercent").asInt());
        assertEquals(20201, quote.path("discountAmount").asLong());

        var group = createGroup(selection, quote);
        long id = group.path("group").path("id").asLong();
        long child = group.path("sessions").get(0).path("id").asLong();
        assertEquals(4, group.path("sessions").size());
        var singlePage =
                request(
                                HttpMethod.GET,
                                "/bookings/my?singleOnly=true&size=1",
                                fixture.bookerToken(),
                                null)
                        .getBody();
        assertEquals(1, singlePage.path("totalElements").asInt());
        assertEquals(single, singlePage.path("content").get(0).path("id").asLong());
        var matching =
                request(
                                HttpMethod.GET,
                                "/booking-groups/my?size=1&keyword=" + id,
                                fixture.bookerToken(),
                                null)
                        .getBody();
        assertEquals(1, matching.path("totalElements").asInt());
        assertEquals(id, matching.path("content").get(0).path("id").asLong());
        var next =
                request(
                                HttpMethod.GET,
                                "/booking-groups/my?size=1&page=1&keyword=" + id,
                                fixture.bookerToken(),
                                null)
                        .getBody();
        assertTrue(next.path("content").isEmpty());
        var otherGroups =
                request(
                                HttpMethod.GET,
                                "/booking-groups/my?keyword=" + id,
                                fixture.strangerToken(),
                                null)
                        .getBody();
        assertEquals(0, otherGroups.path("totalElements").asInt());
        var matchingRequest =
                request(
                                HttpMethod.GET,
                                REQUESTS + "/my?keyword=" + requested,
                                fixture.bookerToken(),
                                null)
                        .getBody();
        assertEquals(1, matchingRequest.path("totalElements").asInt());
        assertEquals(requested, matchingRequest.path("content").get(0).path("id").asLong());
        var absent =
                request(
                                HttpMethod.GET,
                                "/booking-groups/my?keyword=unknown-court",
                                fixture.bookerToken(),
                                null)
                        .getBody();
        assertEquals(0, absent.path("totalElements").asInt());
        long allocated = 0;
        for (var session : group.path("sessions"))
            allocated += session.path("totalAmount").asLong();
        assertEquals(383827, allocated);
        assertEquals(
                403,
                request(HttpMethod.GET, "/booking-groups/" + id, fixture.strangerToken(), null)
                        .getStatusCode()
                        .value());
        assertEquals(409, pay(child, fixture.bookerToken()).getStatusCode().value());
        assertEquals(
                409,
                request(
                                HttpMethod.PUT,
                                "/bookings/" + child + "/cancel",
                                fixture.bookerToken(),
                                null)
                        .getStatusCode()
                        .value());
        var ownerPolicy = "/owner/courts/" + fixture.courtId() + "/recurring-policy";
        assertEquals(
                403,
                request(
                                HttpMethod.PUT,
                                ownerPolicy,
                                fixture.strangerToken(),
                                Map.of(
                                        "enabled",
                                        true,
                                        "discountOne",
                                        5,
                                        "discountTwo",
                                        10,
                                        "discountThree",
                                        15,
                                        "minSessions",
                                        4))
                        .getStatusCode()
                        .value());
        assertEquals(
                200,
                request(
                                HttpMethod.PUT,
                                "/bookings/" + single + "/cancel",
                                fixture.bookerToken(),
                                null)
                        .getStatusCode()
                        .value());

        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        tx ->
                                manager.find(Court.class, fixture.courtId())
                                        .setRecurringDiscountOne(50));
        var intent = startGroup(id);
        assertEquals(id, intent.path("bookingGroupId").asLong());
        assertEquals(allocated, intent.path("amount").asLong());
        assertEquals(intent.path("orderCode"), startGroup(id).path("orderCode"));
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var lookup = groupLink(intent, "same-group-transfer", NOW.toString());
        doAnswer(
                        call -> {
                            started.countDown();
                            assertTrue(release.await(15, TimeUnit.SECONDS));
                            return lookup;
                        })
                .when(gateway)
                .lookup("testlink" + intent.path("orderCode").asLong());
        try (var executor = Executors.newSingleThreadExecutor()) {
            var poll =
                    executor.submit(
                            () -> {
                                for (int i = 0; i < 20 && started.getCount() > 0; i++)
                                    reconciliation.tick();
                            });
            try {
                assertTrue(started.await(15, TimeUnit.SECONDS));
                send(groupWebhook(intent, allocated, "same-group-transfer"));
            } finally {
                release.countDown();
            }
            poll.get(15, TimeUnit.SECONDS);
        }
        var result =
                request(HttpMethod.GET, "/booking-groups/" + id, fixture.bookerToken(), null)
                        .getBody();
        assertEquals("CONFIRMED", result.path("group").path("status").asText());
        for (var session : result.path("sessions"))
            assertEquals("CONFIRMED", session.path("status").asText());
        assertEquals(
                409,
                request(
                                HttpMethod.PUT,
                                "/booking-groups/" + id + "/cancel",
                                fixture.bookerToken(),
                                null)
                        .getStatusCode()
                        .value());
        var jdbc = context.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
        assertEquals(
                1,
                jdbc.queryForObject(
                        "select count(*) from payos_webhook_events where payment_id=?",
                        Integer.class,
                        intent.path("id").asLong()));
        var courtRevenue =
                request(
                        HttpMethod.GET,
                        "/owner/dashboard/live/courts?venueId=" + fixture.venueId(),
                        fixture.ownerToken(),
                        null);
        assertEquals(200, courtRevenue.getStatusCode().value(), courtRevenue.toString());
        assertEquals(allocated, courtRevenue.getBody().get(0).path("grossRevenue").asLong());
        assertEquals(4, courtRevenue.getBody().get(0).path("paidBookingCount").asLong());
        doReturn(NOW.plusDays(40)).when(time).now();
        assertEquals(
                200,
                request(
                                HttpMethod.PUT,
                                "/bookings/" + child + "/complete",
                                fixture.ownerToken(),
                                null)
                        .getStatusCode()
                        .value());
    }

    @Test
    void offersAreVersionedPrivateAndExpireWithoutHoldingSlots() {
        var selection = recurringSelection();
        long id = submit(selection);
        String base = REQUESTS + "/" + id;
        var approve = Map.of("version", 1);
        offer(id, selection, 8, 0);
        assertEquals(
                403,
                request(HttpMethod.PUT, base + "/accept", fixture.strangerToken(), approve)
                        .getStatusCode()
                        .value());
        assertEquals(
                403,
                request(HttpMethod.GET, OWNER_REQUESTS, fixture.adminToken(), null)
                        .getStatusCode()
                        .value());
        var edited = offer(id, selection, 9, 1);
        assertEquals(5, edited.path("suggestedDiscount").asInt());
        assertEquals(9, edited.path("offeredQuote").path("discountPercent").asInt());
        assertEquals(
                409,
                request(HttpMethod.PUT, base + "/accept", fixture.bookerToken(), approve)
                        .getStatusCode()
                        .value());
        assertEquals(
                409,
                request(HttpMethod.PUT, base + "/reject", fixture.bookerToken(), approve)
                        .getStatusCode()
                        .value());

        long rejected = submit(selection);
        var rejectedByOwner =
                request(
                        HttpMethod.PUT,
                        OWNER_REQUESTS + "/" + rejected + "/reject",
                        fixture.ownerToken(),
                        Map.of("version", 0, "reason", "Không phù hợp lịch sân"));
        assertEquals("REJECTED", rejectedByOwner.getBody().path("status").asText());
        long another = submit(selection);
        offer(another, selection, 0, 0);
        var rejectedByCustomer =
                request(
                        HttpMethod.PUT,
                        REQUESTS + "/" + another + "/reject",
                        fixture.bookerToken(),
                        approve);
        assertEquals("REJECTED", rejectedByCustomer.getBody().path("status").asText());

        doReturn(NOW.plusHours(3)).when(time).now();
        assertEquals(
                409,
                request(
                                HttpMethod.PUT,
                                base + "/accept",
                                fixture.bookerToken(),
                                Map.of("version", 2))
                        .getStatusCode()
                        .value());
        assertTrue(create() > 0);
    }

    @Test
    void discountRequiresTheMinimumPerMonthAcrossAllPackages() {
        var selection = recurringSelection();
        for (int months = 1; months <= 3; months++) {
            selection.put("months", months);
            selection.remove("excludedDates");
            var full = recurringQuote(selection);
            int minimum = 4 * months;
            assertEquals(minimum, full.path("minSessions").asInt());
            assertEquals(5 * months, full.path("discountPercent").asInt());

            var excluded = new ArrayList<String>();
            for (int index = minimum - 1; index < full.path("sessions").size(); index++) {
                excluded.add(full.path("sessions").get(index).path("date").asText());
            }
            selection.put("excludedDates", excluded);
            var reduced = recurringQuote(selection);
            assertFalse(reduced.path("canConfirm").asBoolean());
            assertEquals(minimum - 1, reduced.path("sessions").size());
            assertEquals(0, reduced.path("discountPercent").asInt());
        }
    }

    @Test
    void discountCannotConcentrateAllMinimumSessionsInTheFirstMonth() {
        var selection = recurringSelection();
        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        tx -> {
                            Court court = manager.find(Court.class, fixture.courtId());
                            for (int day = 1; day <= 7; day++) {
                                if (day == fixture.date().getDayOfWeek().getValue()) continue;
                                CourtSchedule schedule = new CourtSchedule();
                                schedule.setCourt(court);
                                schedule.setDayOfWeek(day);
                                schedule.setOpenTime(java.time.LocalTime.of(6, 0));
                                schedule.setCloseTime(java.time.LocalTime.of(23, 0));
                                manager.persist(schedule);
                            }
                        });
        selection.put("months", 3);
        selection.put("weekdays", List.of(1, 2, 3, 4, 5, 6, 7));
        var full = recurringQuote(selection);
        assertEquals(15, full.path("discountPercent").asInt());
        var excluded = new ArrayList<String>();
        for (int index = 12; index < full.path("sessions").size(); index++) {
            excluded.add(full.path("sessions").get(index).path("date").asText());
        }
        selection.put("excludedDates", excluded);
        var concentrated = recurringQuote(selection);
        assertFalse(concentrated.path("canConfirm").asBoolean());
        assertEquals(12, concentrated.path("sessions").size());
        assertEquals(0, concentrated.path("discountPercent").asInt());
    }

    @Test
    void ownerCanSavePolicyForOwnedCourtOnly() {
        var other = J2eeBookingFixtures.create(context, NOW);
        allowOwner();
        var policy =
                Map.of(
                        "enabled",
                        true,
                        "discountOne",
                        0,
                        "discountTwo",
                        7,
                        "discountThree",
                        12,
                        "minSessions",
                        6);
        assertEquals(
                403,
                request(
                                HttpMethod.PUT,
                                "/owner/courts/" + other.courtId() + "/recurring-policy",
                                fixture.ownerToken(),
                                policy)
                        .getStatusCode()
                        .value());
        var updated =
                request(
                        HttpMethod.PUT,
                        "/owner/courts/" + fixture.courtId() + "/recurring-policy",
                        fixture.ownerToken(),
                        policy);
        assertEquals(200, updated.getStatusCode().value(), updated.toString());
        assertEquals(0, updated.getBody().path("discountOne").asInt());
        assertEquals(6, updated.getBody().path("minSessions").asInt());
    }

    @Test
    void recurringExpiryReleasesEverySlotAndLateLookupCannotReopenIt() {
        var selection = recurringSelection();
        var group = createGroup(selection, recurringQuote(selection));
        long id = group.path("group").path("id").asLong();
        var intent = startGroup(id);
        assertEquals(
                409,
                request(
                                HttpMethod.POST,
                                "/bookings",
                                fixture.bookerToken(),
                                booking(fixture.courtId(), ""))
                        .getStatusCode()
                        .value());
        doReturn(NOW.plusHours(2)).when(time).now();
        context.getBean(com.sporthub.service.RecurringBookingService.class).expire(id);
        create();
        scan(groupLink(intent, "late-group-transfer", NOW.plusMinutes(20).toString()), intent);
        var current =
                request(
                                HttpMethod.GET,
                                "/payments/payos/booking-groups/" + id,
                                fixture.bookerToken(),
                                null)
                        .getBody();
        assertEquals("LATE_OR_CANCELLED", current.path("reconciliationReason").asText());
        var expired =
                request(HttpMethod.GET, "/booking-groups/" + id, fixture.bookerToken(), null)
                        .getBody();
        for (var session : expired.path("sessions"))
            assertEquals("EXPIRED", session.path("status").asText());
    }

    @Test
    void recurringCancelFreesSlotsAndWrongMoneyNeedsReconciliation() throws Exception {
        var selection = recurringSelection();
        var quote = recurringQuote(selection);
        long id = createGroup(selection, quote).path("group").path("id").asLong();
        var cancelled =
                request(
                        HttpMethod.PUT,
                        "/booking-groups/" + id + "/cancel",
                        fixture.bookerToken(),
                        null);
        assertEquals(200, cancelled.getStatusCode().value(), cancelled.toString());
        for (var session : cancelled.getBody().path("sessions"))
            assertEquals("CANCELLED", session.path("status").asText());
        long replacement =
                createGroup(selection, recurringQuote(selection)).path("group").path("id").asLong();
        var intent = startGroup(replacement);
        send(groupWebhook(intent, intent.path("amount").asLong() - 1, "wrong-group-amount"));
        var payment =
                request(
                        HttpMethod.GET,
                        "/payments/payos/booking-groups/" + replacement,
                        fixture.bookerToken(),
                        null);
        assertEquals("AMOUNT_MISMATCH", payment.getBody().path("reconciliationReason").asText());
        assertEquals("PENDING", payment.getBody().path("status").asText());
        assertEquals(
                409,
                request(
                                HttpMethod.PUT,
                                "/booking-groups/" + replacement + "/cancel",
                                fixture.bookerToken(),
                                null)
                        .getStatusCode()
                        .value());
    }

    private void scan(ObjectNode link, JsonNode receipt) {
        String linkId = "testlink" + receipt.path("orderCode").longValue();
        var seen = new java.util.concurrent.atomic.AtomicBoolean();
        doAnswer(
                        call -> {
                            seen.set(true);
                            return link;
                        })
                .when(gateway)
                .lookup(linkId);
        for (int attempt = 0; attempt < 20 && !seen.get(); attempt++) reconciliation.tick();
        assertTrue(seen.get(), "The backend scanner should look up the saved payment link");
    }

    private void assertReceived(long bookingId, long received, long events, String reason) {
        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        tx -> {
                            Payment p =
                                    manager.createQuery(
                                                    "select p from Payment p where p.booking.id=:id",
                                                    Payment.class)
                                            .setParameter("id", bookingId)
                                            .getSingleResult();
                            long count =
                                    manager.createQuery(
                                                    "select count(e) from PayosWebhookEvent e where e.paymentId=:id",
                                                    Long.class)
                                            .setParameter("id", p.getId())
                                            .getSingleResult();
                            assertEquals(
                                    0,
                                    BigDecimal.valueOf(received).compareTo(p.getReceivedAmount()));
                            assertEquals(events, count);
                            assertEquals(reason, p.getReconciliationReason());
                        });
    }

    @Test
    void pollsLocalLinkAndAWebhookForTheSameBankTransferDoesNotCreditAgain() throws Exception {
        long id = create();
        var receipt = start(id);
        scan(paidLink(receipt, "poll-first"), receipt);
        assertEquals(
                "COMPLETED",
                request(
                                HttpMethod.GET,
                                "/payments/payos/bookings/" + id,
                                fixture.bookerToken(),
                                null)
                        .getBody()
                        .path("status")
                        .asText());
        assertEquals(
                "CONFIRMED",
                request(HttpMethod.GET, "/bookings/" + id, fixture.bookerToken(), null)
                        .getBody()
                        .path("status")
                        .asText());
        send(webhook(receipt, 100000, "poll-first"));
        reconciliation.tick();
        assertReceived(id, 100000, 1, null);
    }

    @Test
    void lookupRejectsAnUnrelatedOrUnverifiedTransfer() {
        long id = create();
        var receipt = start(id);
        var transfer = paidLink(receipt, "provider-transfer");
        scan(
                transfer.deepCopy().put("orderCode", receipt.path("orderCode").longValue() + 1),
                receipt);
        scan(transfer.deepCopy().put("id", "other-link"), receipt);
        scan(transfer.deepCopy().put("status", "PENDING"), receipt);
        scan(transfer.deepCopy().put("amount", 99999), receipt);
        scan(transfer.deepCopy().put("amountPaid", 99999), receipt);
        scan(transfer.deepCopy().put("amountRemaining", 1), receipt);
        var invalid = transfer.deepCopy();
        ((ObjectNode) invalid.path("transactions").get(0)).put("reference", "");
        scan(invalid, receipt);
        ((ObjectNode) invalid.path("transactions").get(0))
                .put("reference", "provider-transfer")
                .put("amount", 99999);
        scan(invalid, receipt);
        ((ObjectNode) invalid.path("transactions").get(0))
                .put("amount", 100000)
                .put("transactionDateTime", "invalid");
        scan(invalid, receipt);
        assertReceived(id, 0, 0, null);
        assertEquals(
                "PENDING",
                request(HttpMethod.GET, "/bookings/" + id, fixture.bookerToken(), null)
                        .getBody()
                        .path("status")
                        .asText());
    }

    @Test
    void webhookCanConfirmWhileLookupIsStillInFlight() throws Exception {
        long id = create();
        var receipt = start(id);
        var fetching = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        doAnswer(
                        call -> {
                            fetching.countDown();
                            assertTrue(release.await(15, TimeUnit.SECONDS));
                            return paidLink(receipt, "racing-transfer");
                        })
                .when(gateway)
                .lookup("testlink" + receipt.path("orderCode").longValue());

        try (var executor = Executors.newSingleThreadExecutor()) {
            var scan =
                    executor.submit(
                            () -> {
                                for (int attempt = 0;
                                        attempt < 20 && fetching.getCount() > 0;
                                        attempt++) reconciliation.tick();
                            });
            try {
                assertTrue(fetching.await(15, TimeUnit.SECONDS));
                send(webhook(receipt, 100000, "racing-transfer"));
            } finally {
                release.countDown();
            }
            scan.get(15, TimeUnit.SECONDS);
        }
        assertReceived(id, 100000, 1, null);
    }

    @Test
    void lookupAfterTheHoldRecordsMoneyWithoutReopeningTheBooking() {
        long id = create();
        var receipt = start(id);
        doReturn(NOW.plusMinutes(16)).when(time).now();
        scan(paidLink(receipt, "late-lookup"), receipt);
        assertReceived(id, 100000, 1, "LATE_OR_CANCELLED");
        assertEquals(
                "EXPIRED",
                request(HttpMethod.GET, "/bookings/" + id, fixture.bookerToken(), null)
                        .getBody()
                        .path("status")
                        .asText());
    }

    @Test
    void linkReloadSignedWebhookReplayAndLiveRevenue() throws Exception {
        long id = create();
        JsonNode first = start(id), again = start(id);
        assertEquals(first.path("orderCode"), again.path("orderCode"));
        assertTrue(first.path("orderCode").longValue() >= 1_000_000_000_000_000L);
        verify(gateway, times(1)).create(anyLong(), anyLong(), anyLong(), eq(id));
        assertEquals(
                403,
                request(
                                HttpMethod.GET,
                                "/payments/payos/bookings/" + id,
                                fixture.strangerToken(),
                                null)
                        .getStatusCode()
                        .value());
        var bad = webhook(first, 100000, "test-reference");
        bad.put("signature", "0".repeat(64));
        assertEquals(
                400,
                request(HttpMethod.POST, "/payments/payos/webhook", null, bad)
                        .getStatusCode()
                        .value());
        var valid = webhook(first, 100000, "test-reference");
        send(valid);
        send(valid);
        assertEquals(
                "CONFIRMED",
                request(HttpMethod.GET, "/bookings/" + id, fixture.bookerToken(), null)
                        .getBody()
                        .path("status")
                        .asText());
        var revenue =
                request(
                        HttpMethod.GET,
                        "/owner/dashboard/live?venueId=" + fixture.venueId(),
                        fixture.ownerToken(),
                        null);
        assertEquals(200, revenue.getStatusCode().value(), revenue.toString());
        assertEquals(
                0,
                new BigDecimal("100000")
                        .compareTo(revenue.getBody().path("revenue").decimalValue()));
        assertEquals(
                403,
                request(
                                HttpMethod.GET,
                                "/owner/dashboard/live?venueId=" + fixture.venueId(),
                                fixture.strangerToken(),
                                null)
                        .getStatusCode()
                        .value());
        assertEquals(
                400,
                request(
                                HttpMethod.GET,
                                "/owner/dashboard/live?from=2030-02-01&to=2030-01-01",
                                fixture.ownerToken(),
                                null)
                        .getStatusCode()
                        .value());
        var cancelQuote =
                request(
                        HttpMethod.GET,
                        "/bookings/" + id + "/cancellation-quote",
                        fixture.bookerToken(),
                        null);
        assertTrue(cancelQuote.getBody().path("cancellationEnabled").asBoolean());
        assertTrue(cancelQuote.getBody().path("bankDetailsRequired").asBoolean());
        var refundAmount = cancelQuote.getBody().path("refundAmount").decimalValue();
        var policy = cancelQuote.getBody().path("policyVersion").asText();
        var bank = Map.of("bankName", "Test Bank", "accountNumber", "00123456789", "accountHolder", "Test Customer");
        assertEquals(400, request(HttpMethod.PUT, "/bookings/" + id + "/cancel", fixture.bookerToken(),
                Map.of("expectedRefundAmount", refundAmount, "policyVersion", policy)).getStatusCode().value());
        var withoutReason = Map.of(
                "expectedRefundAmount", refundAmount, "policyVersion", policy, "bankDetails", bank);
        assertEquals(400, request(HttpMethod.PUT, "/bookings/" + id + "/cancel",
                fixture.bookerToken(), withoutReason).getStatusCode().value());
        var withBlankReason = new HashMap<>(withoutReason);
        withBlankReason.put("reason", " \t ");
        assertEquals(400, request(HttpMethod.PUT, "/bookings/" + id + "/cancel",
                fixture.bookerToken(), withBlankReason).getStatusCode().value());
        assertEquals("CONFIRMED", request(HttpMethod.GET, "/bookings/" + id, fixture.bookerToken(), null)
                .getBody().path("status").asText());
        assertEquals(
                200,
                request(
                                HttpMethod.PUT,
                                "/bookings/" + id + "/cancel",
                                fixture.bookerToken(),
                                Map.of(
                                        "expectedRefundAmount",
                                        refundAmount, "policyVersion", policy, "bankDetails", bank,
                                        "reason", "  Change of plans  "))
                        .getStatusCode()
                        .value());
        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        tx -> {
                            var p =
                                    manager.createQuery(
                                                    "select p from Payment p where p.booking.id=:id",
                                                    Payment.class)
                                            .setParameter("id", id)
                                            .getSingleResult();
                            assertEquals(0, p.getRefundedAmount().signum());
                            assertNull(p.getRefundTransactionCode());
                            assertEquals("REFUND_REQUIRED", p.getReconciliationReason());
                        });
        var customerPath = "/bookings/" + id + "/refund";
        var adminPath = "/admin/bookings/" + id + "/refund";
        grantRefundPermission();
        var customer = request(HttpMethod.GET, customerPath, fixture.bookerToken(), null).getBody();
        assertEquals("PENDING", customer.path("status").asText());
        assertEquals("Change of plans", customer.path("customerNote").asText());
        assertEquals("6789", customer.path("accountLastFour").asText());
        assertTrue(customer.path("accountNumber").isNull());
        assertEquals(404, request(HttpMethod.GET, customerPath, fixture.strangerToken(), null).getStatusCode().value());
        assertEquals(403, request(HttpMethod.PUT, adminPath + "/claim", fixture.ownerToken(), null).getStatusCode().value());
        String queuePath = "/admin/payments/refund-queue";
        assertEquals(403, request(HttpMethod.GET, queuePath, fixture.ownerToken(), null).getStatusCode().value());
        assertTrue(request(HttpMethod.GET, queuePath, fixture.adminToken(), null).getBody()
                .path("content").findValuesAsText("bookingId").contains(Long.toString(id)));
        assertEquals("PROCESSING", request(HttpMethod.PUT, adminPath + "/claim", fixture.adminToken(), null)
                .getBody().path("status").asText());
        assertEquals("NEEDS_DETAILS", request(HttpMethod.PUT, adminPath + "/correction", fixture.adminToken(),
                Map.of("reason", "Confirm account")).getBody().path("status").asText());
        assertEquals("PENDING", request(HttpMethod.PUT, customerPath + "/bank", fixture.bookerToken(),
                bank).getBody().path("status").asText());
        assertEquals("PROCESSING", request(HttpMethod.PUT, adminPath + "/claim", fixture.adminToken(), null)
                .getBody().path("status").asText());

        var beforeTransfer = request(HttpMethod.GET, adminPath, fixture.adminToken(), null).getBody();
        assertTrue(beforeTransfer.path("accountNumber").isNull());
        var started = request(HttpMethod.PUT, adminPath + "/begin-transfer", fixture.adminToken(), null);
        assertEquals(200, started.getStatusCode().value(), started.toString());
        assertEquals("RECONCILING", started.getBody().path("status").asText());
        assertEquals("00123456789", started.getBody().path("accountNumber").asText());
        assertEquals(409, request(HttpMethod.PUT, adminPath + "/release", fixture.adminToken(), null)
                .getStatusCode().value());

        var headers = new org.springframework.http.HttpHeaders();
        headers.setBearerAuth(fixture.adminToken());
        headers.setContentType(org.springframework.http.MediaType.MULTIPART_FORM_DATA);
        var form = new org.springframework.util.LinkedMultiValueMap<String, Object>();
        form.add("amount", refundAmount.toPlainString());
        form.add("transferredAt", NOW.toString());
        form.add("transactionCode", "qa-bank-" + id);
        form.add("bill", billPart("%PDF-1.7\n%%EOF".getBytes(StandardCharsets.US_ASCII)));
        var invalid = http.exchange("/api" + adminPath + "/confirm", HttpMethod.POST,
                new org.springframework.http.HttpEntity<>(form, headers), JsonNode.class);
        assertEquals(400, invalid.getStatusCode().value());
        assertEquals("RECONCILING", request(HttpMethod.GET, adminPath, fixture.adminToken(), null)
                .getBody().path("status").asText());
        assertEquals(0, jdbc.queryForObject("SELECT refunded_amount FROM payments WHERE booking_id=?",
                BigDecimal.class, id).signum());

        byte[] bill = validPdf();
        form.set("bill", billPart(bill));
        var httpForm = new org.springframework.http.HttpEntity<>(form, headers);
        doThrow(new org.springframework.dao.DataAccessResourceFailureException("QA storage failure"))
                .when(refundRequests).saveBill(eq(id), any(byte[].class));
        assertEquals(500, http.exchange("/api" + adminPath + "/confirm", HttpMethod.POST, httpForm, JsonNode.class)
                .getStatusCode().value());
        doCallRealMethod().when(refundRequests).saveBill(eq(id), any(byte[].class));
        assertEquals("RECONCILING", request(HttpMethod.GET, adminPath, fixture.adminToken(), null)
                .getBody().path("status").asText());
        assertEquals(0, jdbc.queryForObject("SELECT refunded_amount FROM payments WHERE booking_id=?",
                BigDecimal.class, id).signum());
        for (int attempt = 0; attempt < 2; attempt++) {
            var confirmation = http.exchange("/api" + adminPath + "/confirm", HttpMethod.POST, httpForm, JsonNode.class);
            assertEquals(200, confirmation.getStatusCode().value(), confirmation.toString());
            assertEquals("REFUNDED", confirmation.getBody().path("status").asText());
            assertEquals("QA-BANK-" + id,
                    confirmation.getBody().path("transactionCode").asText());
        }
        headers.setBearerAuth(fixture.bookerToken());
        headers.remove(org.springframework.http.HttpHeaders.CONTENT_TYPE);
        var download = http.exchange("/api" + customerPath + "/bill", HttpMethod.GET,
                new org.springframework.http.HttpEntity<>(headers), byte[].class);
        assertEquals(200, download.getStatusCode().value());
        assertArrayEquals(bill, download.getBody());
        assertFalse(request(HttpMethod.GET, queuePath, fixture.adminToken(), null).getBody()
                .path("content").findValuesAsText("bookingId").contains(Long.toString(id)));
        assertEquals(0, refundAmount.compareTo(request(HttpMethod.GET, "/payments/my",
                fixture.bookerToken(), null).getBody().path("content").get(0).path("refundedAmount").decimalValue()));
    }

    @Test
    void courtCancellationWaitsForBankDetailsAndOnlyOneAdminCanStartTransfer() throws Exception {
        long id = create();
        send(webhook(start(id), 100000, "court-cancel-" + id));
        assertEquals(403, request(HttpMethod.PUT, "/owner/bookings/" + id + "/cancel",
                fixture.strangerToken(), Map.of("reason", "Test cancellation")).getStatusCode().value());
        var cancellation = request(HttpMethod.PUT, "/owner/bookings/" + id + "/cancel",
                fixture.ownerToken(), Map.of("reason", "Court unavailable"));
        assertEquals(200, cancellation.getStatusCode().value(), cancellation.toString());
        assertEquals("NEEDS_DETAILS", cancellation.getBody().path("refundStatus").asText());
        long replacement = create();
        assertNotEquals(id, replacement);
        assertEquals(200, request(HttpMethod.PUT, "/owner/bookings/" + id + "/cancel",
                fixture.ownerToken(), Map.of("reason", "Court unavailable")).getStatusCode().value());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM booking_refund_requests WHERE booking_id=?",
                Integer.class, id));

        var adminPath = "/admin/bookings/" + id + "/refund";
        var customerPath = "/bookings/" + id + "/refund";
        var bank = Map.of("bankName", "Test Bank", "accountNumber", "00011122", "accountHolder", "Test Customer");
        assertEquals(404, request(HttpMethod.PUT, customerPath + "/bank", fixture.strangerToken(), bank)
                .getStatusCode().value());
        assertEquals(404, request(HttpMethod.GET, customerPath + "/bill", fixture.strangerToken(), null)
                .getStatusCode().value());
        revokeRefundPermission();
        assertEquals(403, request(HttpMethod.GET, adminPath, fixture.adminToken(), null).getStatusCode().value());
        grantRefundPermission();
        assertEquals(409, request(HttpMethod.PUT, adminPath + "/claim", fixture.adminToken(), null)
                .getStatusCode().value());
        var details = request(HttpMethod.PUT, customerPath + "/bank", fixture.bookerToken(), bank).getBody();
        assertEquals("PENDING", details.path("status").asText());
        assertEquals(0, BigDecimal.valueOf(100000).compareTo(details.path("amount").decimalValue()));

        var other = J2eeBookingFixtures.create(context, NOW).adminToken();
        String initiator;
        String reviewer;
        try (var workers = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            var first = workers.submit(() -> {
                start.await();
                return request(HttpMethod.PUT, adminPath + "/claim", fixture.adminToken(), null).getStatusCode().value();
            });
            var second = workers.submit(() -> {
                start.await();
                return request(HttpMethod.PUT, adminPath + "/claim", other, null).getStatusCode().value();
            });
            start.countDown();
            int firstStatus = first.get(10, TimeUnit.SECONDS);
            int secondStatus = second.get(10, TimeUnit.SECONDS);
            assertEquals(Set.of(200, 403), Set.of(firstStatus, secondStatus));
            initiator = firstStatus == 200 ? fixture.adminToken() : other;
            reviewer = firstStatus == 200 ? other : fixture.adminToken();
        }
        assertEquals(200, request(HttpMethod.PUT, adminPath + "/begin-transfer", initiator, null).getStatusCode().value());
        assertEquals(403, request(HttpMethod.PUT, adminPath + "/begin-transfer", reviewer, null).getStatusCode().value());
        assertEquals(409, request(HttpMethod.PUT, adminPath + "/claim", reviewer, null).getStatusCode().value());
        assertTrue(request(HttpMethod.GET, adminPath, reviewer, null).getBody().path("accountNumber").isNull());
        assertEquals(409, request(HttpMethod.PUT, customerPath + "/bank", fixture.bookerToken(), bank)
                .getStatusCode().value());

        jdbc.update("UPDATE booking_refund_requests SET transfer_workflow=NULL, transfer_started_at=NULL WHERE booking_id=?", id);
        var legacy = request(HttpMethod.GET, adminPath, initiator, null).getBody();
        assertEquals("RECONCILING", legacy.path("status").asText());
        assertTrue(legacy.path("accountNumber").isNull());
        assertEquals(409, request(HttpMethod.PUT, adminPath + "/begin-transfer", initiator, null)
                .getStatusCode().value());
    }

    private void revokeRefundPermission() {
        jdbc.update("""
                DELETE FROM role_permissions WHERE role_id=(SELECT id FROM roles WHERE name='ADMIN')
                    AND permission_id=(SELECT id FROM permissions WHERE code='REFUND_PAYMENT')
                """);
    }

    private void grantRefundPermission() {
        revokeRefundPermission();
        jdbc.update("""
                INSERT INTO permissions (code) SELECT 'REFUND_PAYMENT' WHERE NOT EXISTS
                    (SELECT 1 FROM permissions WHERE code='REFUND_PAYMENT')
                """);
        jdbc.update("""
                INSERT INTO role_permissions (role_id, permission_id)
                SELECT r.id, p.id FROM roles r, permissions p WHERE r.name='ADMIN' AND p.code='REFUND_PAYMENT'
                """);
    }

    private static byte[] validPdf() throws java.io.IOException {
        try (var document = new org.apache.pdfbox.pdmodel.PDDocument();
                var bytes = new java.io.ByteArrayOutputStream()) {
            document.addPage(new org.apache.pdfbox.pdmodel.PDPage());
            document.save(bytes);
            return bytes.toByteArray();
        }
    }

    private static org.springframework.core.io.ByteArrayResource billPart(byte[] bytes) {
        return new org.springframework.core.io.ByteArrayResource(bytes) {
            @Override public String getFilename() { return "bill.pdf"; }
        };
    }

    @Test
    void privateHoldCanStartPayosAtSlotStartButCannotBeCreatedOrCancelledThen() throws Exception {
        var start = fixture.date().atTime(18, 0);
        doReturn(start.minusMinutes(5)).when(time).now();
        long id = create();
        doReturn(start).when(time).now();
        assertEquals(409, request(HttpMethod.POST, "/bookings", fixture.bookerToken(),
                booking(fixture.courtId(), "")).getStatusCode().value());
        var receipt = start(id);
        assertEquals(start.plusMinutes(5).toString(), receipt.path("expiresAt").asText().substring(0, 16));
        doReturn(start.plusMinutes(1)).when(time).now();
        var payment = webhook(receipt, 100000, "grace-" + id);
        ((ObjectNode) payment.path("data")).put("transactionDateTime", start.plusMinutes(1).toString());
        send(resign(payment));
        assertEquals("CONFIRMED", request(HttpMethod.GET, "/bookings/" + id, fixture.bookerToken(), null)
                .getBody().path("status").asText());
        assertEquals(409, request(HttpMethod.GET, "/bookings/" + id + "/cancellation-quote",
                fixture.bookerToken(), null).getStatusCode().value());
    }

    @Test
    void aSecondBookingForTheSameSlotDoesNotGetAnotherFreeCancellationWindow() throws Exception {
        var paidAt = fixture.date().atTime(16, 30);
        doReturn(paidAt).when(time).now();
        long firstId = create();
        send(webhook(start(firstId), 100000, "free-" + firstId));
        var firstQuote = request(HttpMethod.GET, "/bookings/" + firstId + "/cancellation-quote",
                fixture.bookerToken(), null).getBody();
        assertEquals(100, firstQuote.path("refundPercentage").asInt());
        var cancellation = request(HttpMethod.PUT, "/bookings/" + firstId + "/cancel",
                fixture.bookerToken(), Map.of(
                        "expectedRefundAmount", firstQuote.path("refundAmount").decimalValue(),
                        "policyVersion", firstQuote.path("policyVersion").asText(),
                        "reason", "Change of plans",
                        "bankDetails", Map.of("bankName", "Test Bank", "accountNumber", "00001234",
                                "accountHolder", "Test Customer")));
        assertEquals(200, cancellation.getStatusCode().value(), cancellation.toString());

        var replacement = request(HttpMethod.POST, "/bookings", fixture.bookerToken(),
                booking(fixture.courtId(), ""));
        assertEquals(201, replacement.getStatusCode().value(), replacement.toString());
        assertTrue(replacement.getBody().path("freeCancellationUsed").asBoolean());
        long nextId = replacement.getBody().path("id").asLong();
        send(webhook(start(nextId), 100000, "free-" + nextId));
        var nextQuote = request(HttpMethod.GET, "/bookings/" + nextId + "/cancellation-quote",
                fixture.bookerToken(), null).getBody();
        assertEquals(80, nextQuote.path("refundPercentage").asInt());
        assertTrue(nextQuote.path("freeCancellationUntil").isNull());
    }

    @Test
    void wrongAmountAndLateCancelledReceiptsNeverReopenCourt() throws Exception {
        long id = create();
        var receipt = start(id);
        send(webhook(receipt, 99999, "wrong-amount"));
        assertEquals(
                "PENDING",
                request(HttpMethod.GET, "/bookings/" + id, fixture.bookerToken(), null)
                        .getBody()
                        .path("status")
                        .asText());
        assertEquals(
                409,
                request(
                                HttpMethod.POST,
                                "/payments/payos/bookings/" + id,
                                fixture.bookerToken(),
                                Map.of())
                        .getStatusCode()
                        .value());
        doReturn(NOW.plusMinutes(16)).when(time).now();
        send(webhook(receipt, 100000, "late-after-wrong"));
        assertEquals(
                "EXPIRED",
                request(HttpMethod.GET, "/bookings/" + id, fixture.bookerToken(), null)
                        .getBody()
                        .path("status")
                        .asText());
    }

    @Test
    void cancelledHoldAcceptsReceiptForReconciliationWithoutReoccupyingSlot() throws Exception {
        long id = create();
        var receipt = start(id);
        assertEquals(
                200,
                request(
                                HttpMethod.PUT,
                                "/bookings/" + id + "/cancel",
                                fixture.bookerToken(),
                                Map.of())
                        .getStatusCode()
                        .value());
        long replacement = create();
        assertNotEquals(id, replacement);
        send(webhook(receipt, 100000, "cancelled-transfer"));
        grantRefundPermission();
        var queue = "/admin/payments/reconciliation-queue";
        assertEquals(403, request(HttpMethod.GET, queue, fixture.ownerToken(), null).getStatusCode().value());
        var rows = request(HttpMethod.GET, queue, fixture.adminToken(), null).getBody().path("content");
        assertTrue(rows.findValuesAsText("bookingId").contains(Long.toString(id)));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM booking_refund_requests WHERE booking_id=?",
                Long.class, id));
        assertEquals(
                "CANCELLED",
                request(HttpMethod.GET, "/bookings/" + id, fixture.bookerToken(), null)
                        .getBody()
                        .path("status")
                        .asText());
    }

    @Test
    void authorEditAndHiddenVenueAggregate() {
        long booking = J2eeBookingFixtures.completedReviewBooking(context, fixture, NOW);
        var created =
                request(
                        HttpMethod.POST,
                        "/reviews",
                        fixture.bookerToken(),
                        Map.of(
                                "bookingId",
                                booking,
                                "courtId",
                                fixture.courtId(),
                                "rating",
                                2,
                                "comment",
                                "Original"));
        assertEquals(201, created.getStatusCode().value(), created.toString());
        long id = created.getBody().path("id").longValue();
        assertEquals(
                403,
                request(
                                HttpMethod.PUT,
                                "/reviews/" + id,
                                fixture.strangerToken(),
                                Map.of("rating", 5, "comment", "forged"))
                        .getStatusCode()
                        .value());
        var edited =
                request(
                        HttpMethod.PUT,
                        "/reviews/" + id,
                        fixture.bookerToken(),
                        Map.of("rating", 4, "comment", "Edited"));
        assertEquals(200, edited.getStatusCode().value(), edited.toString());
        assertFalse(edited.getBody().path("updatedAt").isNull());
        assertEquals(
                409,
                request(
                                HttpMethod.PUT,
                                "/reviews/" + id,
                                fixture.bookerToken(),
                                Map.of("rating", 5))
                        .getStatusCode()
                        .value());
        var rating =
                request(HttpMethod.GET, "/venues/" + fixture.venueId() + "/rating", null, null);
        assertEquals(4, rating.getBody().path("averageRating").asInt());
        assertEquals(1, rating.getBody().path("reviewCount").asInt());
        assertEquals(
                200,
                request(
                                HttpMethod.PUT,
                                "/admin/reviews/" + id + "/status",
                                fixture.adminToken(),
                                Map.of("status", "HIDDEN"))
                        .getStatusCode()
                        .value());
        var hiddenRating =
                request(HttpMethod.GET, "/venues/" + fixture.venueId() + "/rating", null, null)
                        .getBody();
        assertEquals(1, hiddenRating.path("reviewCount").asInt());
        assertEquals(0, hiddenRating.path("publicReviewCount").asInt());
        assertEquals(4, hiddenRating.path("averageRating").asInt());
    }

    @Test
    void durableOrderSurvivesProviderTimeoutAndConcurrentRetries() throws Exception {
        long id = create();
        doThrow(new com.sporthub.exception.ConflictException("Synthetic provider timeout"))
                .when(gateway)
                .create(anyLong(), anyLong(), anyLong(), eq(id));
        assertEquals(
                409,
                request(
                                HttpMethod.POST,
                                "/payments/payos/bookings/" + id,
                                fixture.bookerToken(),
                                Map.of())
                        .getStatusCode()
                        .value());
        Long order =
                new TransactionTemplate(transactions)
                        .execute(
                                tx ->
                                        manager.createQuery(
                                                        "select p.orderCode from Payment p where p.booking.id=:id",
                                                        Long.class)
                                                .setParameter("id", id)
                                                .getSingleResult());
        provider();
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var gate = new java.util.concurrent.CountDownLatch(1);
            var a =
                    executor.submit(
                            () -> {
                                gate.await();
                                return start(id);
                            });
            var b =
                    executor.submit(
                            () -> {
                                gate.await();
                                return start(id);
                            });
            gate.countDown();
            assertEquals(
                    order.longValue(),
                    a.get(25, java.util.concurrent.TimeUnit.SECONDS).path("orderCode").longValue());
            assertEquals(
                    order.longValue(),
                    b.get(25, java.util.concurrent.TimeUnit.SECONDS).path("orderCode").longValue());
        }
        verify(gateway, times(2)).create(eq(order), anyLong(), anyLong(), eq(id));
    }

    @Test
    void concurrentWebhookAndVenueTransferKeepSingleHistoricalRevenue() throws Exception {
        long id = create();
        var receipt = start(id);
        var body = webhook(receipt, 100000, "concurrent-ref");
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var gate = new java.util.concurrent.CountDownLatch(1);
            var a =
                    executor.submit(
                            () -> {
                                gate.await();
                                send(body);
                                return true;
                            });
            var b =
                    executor.submit(
                            () -> {
                                gate.await();
                                send(body);
                                return true;
                            });
            gate.countDown();
            assertTrue(a.get(25, java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(b.get(25, java.util.concurrent.TimeUnit.SECONDS));
        }
        doReturn(NOW.plusDays(2)).when(time).now();
        assertEquals(
                200,
                request(HttpMethod.PUT, "/bookings/" + id + "/complete", fixture.ownerToken(), null)
                        .getStatusCode()
                        .value());
        var second = J2eeBookingFixtures.create(context, NOW);
        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        tx -> {
                            var p =
                                    manager.createQuery(
                                                    "select p from Payment p where p.booking.id=:id",
                                                    Payment.class)
                                            .setParameter("id", id)
                                            .getSingleResult();
                            assertEquals(
                                    0, p.getReceivedAmount().compareTo(new BigDecimal("100000")));
                            assertEquals(
                                    1L,
                                    manager.createQuery(
                                                    "select count(e) from PayosWebhookEvent e where e.paymentId=:id",
                                                    Long.class)
                                            .setParameter("id", p.getId())
                                            .getSingleResult());
                            manager.find(Venue.class, fixture.venueId())
                                    .setOwner(manager.find(User.class, second.ownerId()));
                        });
        var old =
                request(
                        HttpMethod.GET,
                        "/owner/dashboard/live?venueId="
                                + fixture.venueId()
                                + "&from=2030-01-01&to=2030-01-01",
                        fixture.ownerToken(),
                        null);
        assertEquals(200, old.getStatusCode().value(), old.toString());
        assertEquals(100000, old.getBody().path("revenue").asInt());
        var current =
                request(
                        HttpMethod.GET,
                        "/owner/dashboard/live?venueId=" + fixture.venueId(),
                        second.ownerToken(),
                        null);
        assertEquals(200, current.getStatusCode().value());
        assertEquals(0, current.getBody().path("revenue").asInt());
        var top =
                request(
                        HttpMethod.GET,
                        "/owner/dashboard/live/top-courts?venueId="
                                + fixture.venueId()
                                + "&from=2030-01-01&to=2030-01-01",
                        fixture.ownerToken(),
                        null);
        assertEquals(200, top.getStatusCode().value(), top.toString());
        assertEquals(1, top.getBody().get(0).path("completedBookingCount").asInt());
        var oldPayments = request(HttpMethod.GET, "/owner/payments", fixture.ownerToken(), null);
        assertEquals(1, oldPayments.getBody().path("totalElements").asInt());
        var newPayments = request(HttpMethod.GET, "/owner/payments", second.ownerToken(), null);
        assertEquals(0, newPayments.getBody().path("totalElements").asInt());
        assertEquals(
                403,
                request(
                                HttpMethod.GET,
                                "/owner/dashboard/live?venueId=" + second.venueId(),
                                fixture.ownerToken(),
                                null)
                        .getStatusCode()
                        .value());
    }

    @Test
    void adminQuotesForCustomerCreatesWithOperatorAndReplays() {
        var command = new LinkedHashMap<String, Object>(booking(fixture.courtId(), ""));
        String path = "/admin/bookings?customerId=" + fixture.bookerId();
        assertEquals(
                403,
                request(HttpMethod.POST, path, fixture.ownerToken(), command)
                        .getStatusCode()
                        .value());
        var quoted =
                request(
                        HttpMethod.POST,
                        "/admin/bookings/quote?customerId=" + fixture.bookerId(),
                        fixture.adminToken(),
                        command);
        assertEquals(200, quoted.getStatusCode().value(), quoted.toString());
        command.put("expectedTotal", quoted.getBody().path("totalAmount").decimalValue());
        command.put("revision", quoted.getBody().path("revision").asText());
        command.put("requestId", UUID.randomUUID().toString());
        var first = request(HttpMethod.POST, path, fixture.adminToken(), command);
        assertEquals(201, first.getStatusCode().value(), first.toString());
        assertEquals(fixture.bookerId().longValue(), first.getBody().path("userId").asLong());
        assertTrue(first.getBody().path("createdBy").asLong() > 0);
        var replay = request(HttpMethod.POST, path, fixture.adminToken(), command);
        assertEquals(first.getBody().path("id"), replay.getBody().path("id"));
        assertEquals(
                200,
                request(
                                HttpMethod.GET,
                                "/bookings/" + first.getBody().path("id").asLong(),
                                fixture.bookerToken(),
                                null)
                        .getStatusCode()
                        .value());
        command.put("note", "Changed content");
        assertEquals(
                409,
                request(HttpMethod.POST, path, fixture.adminToken(), command)
                        .getStatusCode()
                        .value());
    }

    @Test
    void foreignOrderAndWrongLinkOrProviderFailureNeverConfirm() throws Exception {
        long id = create();
        var receipt = start(id);
        var foreign = receipt.deepCopy();
        ((ObjectNode) foreign).put("orderCode", 100_000_000_000_001L);
        send(webhook(foreign, 100000, "foreign-system"));
        var wrongLink = webhook(receipt, 100000, "wrong-link");
        ((ObjectNode) wrongLink.path("data")).put("paymentLinkId", "different-provider-link");
        send(resign(wrongLink));
        assertReceived(id, 0, 0, null);
        var failed = webhook(receipt, 100000, "provider-failed");
        ((ObjectNode) failed.path("data")).put("code", "99");
        send(resign(failed));
        var state =
                request(
                        HttpMethod.GET,
                        "/payments/payos/bookings/" + id,
                        fixture.bookerToken(),
                        null);
        assertEquals("PENDING", state.getBody().path("status").asText());
        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        tx -> {
                            var p =
                                    manager.createQuery(
                                                    "select p from Payment p where p.booking.id=:id",
                                                    Payment.class)
                                            .setParameter("id", id)
                                            .getSingleResult();
                            assertEquals(0, p.getReceivedAmount().signum());
                            assertNull(p.getPaidAt());
                            assertEquals("PROVIDER_NOT_SUCCESS", p.getReconciliationReason());
                        });
        assertEquals(
                "PENDING",
                request(HttpMethod.GET, "/bookings/" + id, fixture.bookerToken(), null)
                        .getBody()
                        .path("status")
                        .asText());
    }

    @Test
    void staffReadScopeAndRevocationAreCheckedOnEveryRequest() {
        long id = create();
        var other = J2eeBookingFixtures.create(context, NOW);
        var otherBooking =
                request(
                        HttpMethod.POST,
                        "/bookings",
                        other.bookerToken(),
                        Map.of(
                                "courtId",
                                other.courtId(),
                                "bookingDate",
                                other.date().toString(),
                                "timeSlotIds",
                                List.of(other.slotId()),
                                "bookingType",
                                "PRIVATE"));
        assertEquals(201, otherBooking.getStatusCode().value());
        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        tx -> {
                            var roles =
                                    manager.createQuery(
                                                    "select r from Role r where r.name='STAFF'",
                                                    Role.class)
                                            .getResultList();
                            Role role = roles.isEmpty() ? new Role() : roles.getFirst();
                            if (roles.isEmpty()) {
                                role.setName("STAFF");
                                manager.persist(role);
                            }
                            for (String code :
                                    List.of("VIEW_OWNER_BOOKINGS", "VIEW_OWNER_DASHBOARD")) {
                                var permission =
                                        manager.createQuery(
                                                        "select p from Permission p where p.code=:code",
                                                        Permission.class)
                                                .setParameter("code", code)
                                                .getSingleResult();
                                var key = new RolePermissionId(role.getId(), permission.getId());
                                if (manager.find(RolePermission.class, key) == null) {
                                    var grant = new RolePermission();
                                    grant.setId(key);
                                    grant.setRole(role);
                                    grant.setPermission(permission);
                                    manager.persist(grant);
                                }
                            }
                            User user = manager.find(User.class, fixture.strangerId());
                            var link = new UserRole();
                            link.setUser(user);
                            link.setRole(role);
                            link.setId(new UserRoleId(user.getId(), role.getId()));
                            manager.persist(link);
                            var assignment = new VenueStaffAssignment();
                            assignment.setId(
                                    new VenueStaffAssignmentId(fixture.venueId(), user.getId()));
                            assignment.setVenue(manager.find(Venue.class, fixture.venueId()));
                            assignment.setUser(user);
                            assignment.setAssignedAt(NOW);
                            manager.persist(assignment);
                        });
        var list = request(HttpMethod.GET, "/staff/bookings", fixture.strangerToken(), null);
        assertEquals(200, list.getStatusCode().value(), list.toString());
        assertEquals(1, list.getBody().path("totalElements").asInt());
        assertEquals(
                200,
                request(HttpMethod.GET, "/staff/bookings/" + id, fixture.strangerToken(), null)
                        .getStatusCode()
                        .value());
        assertEquals(
                403,
                request(
                                HttpMethod.GET,
                                "/staff/bookings/" + otherBooking.getBody().path("id").asLong(),
                                fixture.strangerToken(),
                                null)
                        .getStatusCode()
                        .value());
        assertEquals(
                200,
                request(
                                HttpMethod.GET,
                                "/staff/dashboard/live?venueId=" + fixture.venueId(),
                                fixture.strangerToken(),
                                null)
                        .getStatusCode()
                        .value());
        assertEquals(
                200,
                request(
                                HttpMethod.GET,
                                "/staff/dashboard/live/courts?venueId=" + fixture.venueId(),
                                fixture.strangerToken(),
                                null)
                        .getStatusCode()
                        .value());
        assertEquals(
                403,
                request(
                                HttpMethod.GET,
                                "/staff/dashboard/live/courts?venueId=" + other.venueId(),
                                fixture.strangerToken(),
                                null)
                        .getStatusCode()
                        .value());
        assertEquals(
                403,
                request(
                                HttpMethod.GET,
                                "/staff/dashboard/live?venueId=" + other.venueId(),
                                fixture.strangerToken(),
                                null)
                        .getStatusCode()
                        .value());
        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        tx -> {
                            var assignment =
                                    manager.find(
                                            VenueStaffAssignment.class,
                                            new VenueStaffAssignmentId(
                                                    fixture.venueId(), fixture.strangerId()));
                            assignment.setActive(false);
                            assignment.setRevokedAt(NOW);
                        });
        assertEquals(
                403,
                request(HttpMethod.GET, "/staff/bookings", fixture.strangerToken(), null)
                        .getStatusCode()
                        .value());
        assertEquals(
                403,
                request(HttpMethod.GET, "/staff/bookings/" + id, fixture.strangerToken(), null)
                        .getStatusCode()
                        .value());
        assertEquals(
                403,
                request(HttpMethod.GET, "/staff/dashboard/live", fixture.strangerToken(), null)
                        .getStatusCode()
                        .value());
        assertEquals(
                403,
                request(
                                HttpMethod.GET,
                                "/staff/dashboard/live/courts",
                                fixture.strangerToken(),
                                null)
                        .getStatusCode()
                        .value());
    }

    @Test
    void courtRevenueCountsPaymentOnceForMultipleSlotsAndKeepsFrozenVenueAfterCourtMove()
            throws Exception {
        long id = create();
        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        tx -> {
                            var booking = manager.find(Booking.class, id);
                            booking.getDetails().getFirst().setUnitPrice(new BigDecimal("50000"));
                            var slots =
                                    manager.createQuery(
                                                    "select s from TimeSlot s where s.startTime=:start and s.endTime=:end",
                                                    TimeSlot.class)
                                            .setParameter("start", java.time.LocalTime.of(19, 0))
                                            .setParameter("end", java.time.LocalTime.of(20, 0))
                                            .getResultList();
                            TimeSlot slot = slots.isEmpty() ? new TimeSlot() : slots.getFirst();
                            if (slots.isEmpty()) {
                                slot.setStartTime(java.time.LocalTime.of(19, 0));
                                slot.setEndTime(java.time.LocalTime.of(20, 0));
                                manager.persist(slot);
                            }
                            var detail = new BookingDetail();
                            detail.setBooking(booking);
                            detail.setCourt(manager.find(Court.class, fixture.courtId()));
                            detail.setTimeSlot(slot);
                            detail.setBookingDate(booking.getBookingDate());
                            detail.setUnitPrice(new BigDecimal("50000"));
                            detail.setCreatedAt(NOW);
                            manager.persist(detail);
                        });
        var receipt = start(id);
        send(webhook(receipt, 100000, "court-revenue"));
        String path =
                "/owner/dashboard/live/courts?venueId="
                        + fixture.venueId()
                        + "&from=2030-01-01&to=2030-01-01";
        var result = request(HttpMethod.GET, path, fixture.ownerToken(), null);
        assertEquals(200, result.getStatusCode().value(), result.toString());
        assertEquals(1, result.getBody().size());
        assertEquals(100000, result.getBody().get(0).path("grossRevenue").asInt());
        assertEquals(1, result.getBody().get(0).path("paidBookingCount").asInt());
        assertEquals(0, result.getBody().get(0).path("refundedAmount").asInt());
        assertEquals(
                403,
                request(HttpMethod.GET, path, fixture.strangerToken(), null)
                        .getStatusCode()
                        .value());
        var other = J2eeBookingFixtures.create(context, NOW);
        doReturn(NOW.plusDays(2)).when(time).now();
        assertEquals(
                200,
                request(HttpMethod.PUT, "/bookings/" + id + "/complete", fixture.ownerToken(), null)
                        .getStatusCode()
                        .value());
        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        tx ->
                                manager.find(Court.class, fixture.courtId())
                                        .setVenue(manager.find(Venue.class, other.venueId())));
        var historical = request(HttpMethod.GET, path, fixture.ownerToken(), null);
        assertEquals(200, historical.getStatusCode().value());
        assertEquals(
                fixture.venueId().longValue(),
                historical.getBody().get(0).path("venueId").asLong());
        assertEquals(100000, historical.getBody().get(0).path("revenue").asInt());
        var top =
                request(
                        HttpMethod.GET,
                        "/owner/dashboard/live/top-courts?venueId=" + fixture.venueId(),
                        fixture.ownerToken(),
                        null);
        assertEquals(fixture.venueId().longValue(), top.getBody().get(0).path("venueId").asLong());
        assertEquals(
                0,
                request(HttpMethod.GET, "/owner/dashboard/live/courts", other.ownerToken(), null)
                        .getBody()
                        .size());
        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        tx -> {
                            var details =
                                    manager.createQuery(
                                                    "select d from BookingDetail d where d.booking.id=:id order by d.id",
                                                    BookingDetail.class)
                                            .setParameter("id", id)
                                            .getResultList();
                            details.getLast()
                                    .setCourt(manager.find(Court.class, fixture.secondCourtId()));
                        });
        var unallocated = request(HttpMethod.GET, path, fixture.ownerToken(), null);
        assertTrue(unallocated.getBody().get(0).path("courtId").isNull());
        assertEquals(100000, unallocated.getBody().get(0).path("revenue").asInt());
    }
}
