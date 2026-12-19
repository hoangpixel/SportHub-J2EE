package com.sporthub.integration;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.doReturn;

class VoucherManagementHttpIntegrationTest extends J2eeBookingHttpIntegrationTest {
    JsonNode voucher(String code, String name) {
        var body = new LinkedHashMap<String, Object>();
        body.put("code", code);
        body.put("name", name);
        body.put("description", "Editable terms");
        body.put("discountType", "FIXED");
        body.put("discountValue", 10000);
        body.put("minOrderAmount", 0);
        body.put("startAt", NOW.minusDays(1).toString());
        body.put("endAt", NOW.plusDays(3).toString());
        body.put("usageLimit", 5);
        body.put("perUserLimit", 5);
        var result = request(HttpMethod.POST, "/admin/vouchers", fixture.adminToken(), body);
        assertEquals(201, result.getStatusCode().value(), result.toString());
        return result.getBody();
    }

    JsonNode voucher() {
        return voucher("EDIT_" + UUID.randomUUID().toString().substring(0, 8), "Editable voucher");
    }

    Map<String, Object> terms(JsonNode value) {
        var body = new LinkedHashMap<String, Object>();
        for (String key :
                List.of("code", "name", "description", "discountType", "startAt", "endAt"))
            body.put(key, value.path(key).isNull() ? null : value.path(key).asText());
        for (String key : List.of("discountValue", "minOrderAmount", "maxDiscountAmount"))
            body.put(key, value.path(key).isNull() ? null : value.path(key).decimalValue());
        for (String key : List.of("usageLimit", "perUserLimit"))
            body.put(key, value.path(key).isNull() ? null : value.path(key).intValue());
        body.put("expectedRevision", value.path("revision").asText());
        return body;
    }

    String path(JsonNode voucher) {
        return "/admin/vouchers/" + voucher.path("id").asLong();
    }

    JsonNode detail(JsonNode v) {
        var r = request(HttpMethod.GET, path(v), fixture.adminToken(), null);
        assertEquals(200, r.getStatusCode().value());
        return r.getBody();
    }

    Map<String, Object> quoted(String code) {
        var body = new LinkedHashMap<String, Object>(booking(fixture.courtId(), code));
        var quote = request(HttpMethod.POST, "/bookings/quote", fixture.bookerToken(), body);
        assertEquals(200, quote.getStatusCode().value(), quote.toString());
        body.put("expectedTotal", quote.getBody().path("totalAmount").decimalValue());
        body.put("revision", quote.getBody().path("revision").asText());
        body.put("requestId", UUID.randomUUID().toString());
        return body;
    }

    @Test
    void searchFiltersAllRowsWithStablePaginationAndLiteralWildcards() {
        String prefix =
                "SEARCH_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        var a = voucher(prefix + "_A", "Needle% literal");
        var b = voucher(prefix + "_B", "NeedleX other");
        voucher(prefix + "_C", "Third row");
        assertEquals(
                200,
                request(
                                HttpMethod.PUT,
                                path(b) + "/status?status=INACTIVE",
                                fixture.adminToken(),
                                null)
                        .getStatusCode()
                        .value());
        var first =
                request(
                                HttpMethod.GET,
                                "/admin/vouchers?keyword="
                                        + prefix.toLowerCase(Locale.ROOT)
                                        + "&size=1",
                                fixture.adminToken(),
                                null)
                        .getBody();
        var second =
                request(
                                HttpMethod.GET,
                                "/admin/vouchers?keyword=" + prefix + "&size=1&page=1",
                                fixture.adminToken(),
                                null)
                        .getBody();
        assertEquals(3, first.path("totalElements").asInt());
        assertEquals(3, first.path("totalPages").asInt());
        assertNotEquals(
                first.path("content").get(0).path("id"), second.path("content").get(0).path("id"));
        var filtered =
                request(
                                HttpMethod.GET,
                                "/admin/vouchers?keyword=" + prefix + "&status=INACTIVE",
                                fixture.adminToken(),
                                null)
                        .getBody();
        assertEquals(1, filtered.path("totalElements").asInt());
        assertEquals(b.path("id"), filtered.path("content").get(0).path("id"));
        var wildcard =
                request(
                                HttpMethod.GET,
                                "/admin/vouchers?keyword=Needle%",
                                fixture.adminToken(),
                                null)
                        .getBody();
        assertTrue(wildcard.path("content").size() > 0);
        for (var row : wildcard.path("content"))
            assertTrue(row.path("name").asText().contains("Needle%"));
        assertEquals(
                0,
                request(
                                HttpMethod.GET,
                                "/admin/vouchers?keyword=" + prefix + "&page=9&size=1",
                                fixture.adminToken(),
                                null)
                        .getBody()
                        .path("content")
                        .size());
        for (String invalid :
                List.of(
                        "size=0",
                        "size=101",
                        "page=-1",
                        "page=2147483647&size=100",
                        "status=DELETED",
                        "keyword=" + "x".repeat(151)))
            assertEquals(
                    400,
                    request(
                                    HttpMethod.GET,
                                    "/admin/vouchers?" + invalid,
                                    fixture.adminToken(),
                                    null)
                            .getStatusCode()
                            .value(),
                    invalid);
    }

    @Test
    void editPersistsAllTermsAndRejectsStaleRevisionInvalidDatesAndRenamedCode() {
        var v = voucher();
        var body = terms(v);
        body.put("name", "Changed name");
        body.put("description", "Changed description");
        body.put("discountType", "PERCENTAGE");
        body.put("discountValue", 25);
        body.put("minOrderAmount", 50000);
        body.put("maxDiscountAmount", 20000);
        body.put("startAt", NOW.minusHours(2).toString());
        body.put("endAt", NOW.plusDays(5).toString());
        body.put("usageLimit", null);
        body.put("perUserLimit", 2);
        var result = request(HttpMethod.PUT, path(v), fixture.adminToken(), body);
        assertEquals(200, result.getStatusCode().value(), result.toString());
        var saved = detail(v);
        for (String field :
                List.of(
                        "name",
                        "description",
                        "discountType",
                        "usageLimit",
                        "perUserLimit",
                        "startAt",
                        "endAt")) assertEquals(result.getBody().path(field), saved.path(field));
        assertNotEquals(v.path("revision"), saved.path("revision"));
        assertEquals("Changed name", saved.path("name").asText());
        assertEquals("Changed description", saved.path("description").asText());
        assertEquals("PERCENTAGE", saved.path("discountType").asText());
        assertEquals(25, saved.path("discountValue").intValue());
        assertEquals(50000, saved.path("minOrderAmount").intValue());
        assertEquals(20000, saved.path("maxDiscountAmount").intValue());
        assertTrue(saved.path("usageLimit").isNull());
        assertEquals(2, saved.path("perUserLimit").intValue());
        assertEquals(
                NOW.minusHours(2), java.time.LocalDateTime.parse(saved.path("startAt").asText()));
        assertEquals(NOW.plusDays(5), java.time.LocalDateTime.parse(saved.path("endAt").asText()));
        assertEquals(
                409,
                request(HttpMethod.PUT, path(v), fixture.adminToken(), body)
                        .getStatusCode()
                        .value());
        body = terms(saved);
        body.put("code", "RENAMED");
        assertEquals(
                409,
                request(HttpMethod.PUT, path(v), fixture.adminToken(), body)
                        .getStatusCode()
                        .value());
        body = terms(saved);
        body.put("endAt", NOW.minusDays(10).toString());
        assertEquals(
                400,
                request(HttpMethod.PUT, path(v), fixture.adminToken(), body)
                        .getStatusCode()
                        .value());
        body = terms(saved);
        body.put("discountValue", 101);
        assertEquals(
                400,
                request(HttpMethod.PUT, path(v), fixture.adminToken(), body)
                        .getStatusCode()
                        .value());
        body = terms(saved);
        body.put("perUserLimit", 0);
        assertEquals(
                400,
                request(HttpMethod.PUT, path(v), fixture.adminToken(), body)
                        .getStatusCode()
                        .value());
        body = terms(saved);
        body.remove("expectedRevision");
        assertEquals(
                400,
                request(HttpMethod.PUT, path(v), fixture.adminToken(), body)
                        .getStatusCode()
                        .value());
        assertEquals(saved.path("revision"), detail(v).path("revision"));
        assertEquals(
                404,
                request(
                                HttpMethod.PUT,
                                "/admin/vouchers/9223372036854775806",
                                fixture.adminToken(),
                                terms(saved))
                        .getStatusCode()
                        .value());
    }

    @Test
    void editInvalidatesQuotesOnBothApisButPreservesSavedBookingReplayAndMockPayment() {
        var v = voucher();
        String code = v.path("code").asText();
        var stale = quoted(code);
        var edit = terms(v);
        edit.put("discountValue", 20000);
        assertEquals(
                200,
                request(HttpMethod.PUT, path(v), fixture.adminToken(), edit)
                        .getStatusCode()
                        .value());
        var changed = request(HttpMethod.POST, "/bookings", fixture.bookerToken(), stale);
        assertEquals(409, changed.getStatusCode().value());
        assertTrue(changed.getBody().has("currentQuote"));
        var reservation = new LinkedHashMap<>(stale);
        reservation.put("date", reservation.remove("bookingDate"));
        reservation.remove("courtId");
        reservation.remove("bookingType");
        assertEquals(
                409,
                request(
                                HttpMethod.POST,
                                "/courts/" + fixture.courtId() + "/reservations",
                                fixture.bookerToken(),
                                reservation)
                        .getStatusCode()
                        .value());
        var fresh = quoted(code);
        var created = request(HttpMethod.POST, "/bookings", fixture.bookerToken(), fresh);
        assertEquals(201, created.getStatusCode().value(), created.toString());
        long id = created.getBody().path("id").asLong();
        assertEquals(80000, created.getBody().path("totalAmount").intValue());
        edit = terms(detail(v));
        edit.put("discountValue", 30000);
        assertEquals(
                200,
                request(HttpMethod.PUT, path(v), fixture.adminToken(), edit)
                        .getStatusCode()
                        .value());
        var replay = request(HttpMethod.POST, "/bookings", fixture.bookerToken(), fresh);
        assertEquals(201, replay.getStatusCode().value());
        assertEquals(id, replay.getBody().path("id").asLong());
        assertEquals(80000, replay.getBody().path("totalAmount").intValue());
        var paid = pay(id, fixture.bookerToken());
        assertEquals(201, paid.getStatusCode().value(), paid.toString());
        assertEquals(80000, paid.getBody().path("amount").intValue());
        var usage =
                request(HttpMethod.GET, path(v) + "/usages", fixture.adminToken(), null).getBody();
        assertEquals(1, usage.path("consumed").asInt());
        assertEquals(
                20000,
                usage.path("usages").path("content").get(0).path("discountAmount").intValue());
    }

    @Test
    void quotaEditsRejectOccupiedGlobalAndPerUserLimitsButAllowReleasedHolds() {
        var v = voucher();
        String code = v.path("code").asText();
        for (Long court : List.of(fixture.courtId(), fixture.secondCourtId()))
            assertEquals(
                    201,
                    request(
                                    HttpMethod.POST,
                                    "/bookings",
                                    fixture.bookerToken(),
                                    booking(court, code))
                            .getStatusCode()
                            .value());
        var edit = terms(v);
        edit.put("usageLimit", 1);
        assertEquals(
                409,
                request(HttpMethod.PUT, path(v), fixture.adminToken(), edit)
                        .getStatusCode()
                        .value());
        edit = terms(v);
        edit.put("perUserLimit", 1);
        assertEquals(
                409,
                request(HttpMethod.PUT, path(v), fixture.adminToken(), edit)
                        .getStatusCode()
                        .value());
        assertEquals(v.path("revision"), detail(v).path("revision"));
        doReturn(NOW.plusMinutes(20)).when(time).now();
        edit = terms(v);
        edit.put("usageLimit", 1);
        edit.put("perUserLimit", 1);
        var saved = request(HttpMethod.PUT, path(v), fixture.adminToken(), edit);
        assertEquals(200, saved.getStatusCode().value(), saved.toString());
    }

    @Test
    void simultaneousEditsCannotOverwriteTheSameRevision() throws Exception {
        var v = voucher();
        var one = terms(v);
        one.put("name", "First writer");
        var two = terms(v);
        two.put("name", "Second writer");
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var a =
                    pool.submit(
                            () -> {
                                start.await();
                                return request(HttpMethod.PUT, path(v), fixture.adminToken(), one)
                                        .getStatusCode()
                                        .value();
                            });
            var b =
                    pool.submit(
                            () -> {
                                start.await();
                                return request(HttpMethod.PUT, path(v), fixture.adminToken(), two)
                                        .getStatusCode()
                                        .value();
                            });
            start.countDown();
            var statuses =
                    new ArrayList<>(
                            List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS)));
            Collections.sort(statuses);
            assertEquals(List.of(200, 409), statuses);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void viewOnlyCustomersCannotManageAndRevokedOwnerGrantStopsFurtherWrites() {
        var v = voucher();
        for (String route : List.of("/admin/vouchers", path(v))) {
            assertEquals(401, request(HttpMethod.GET, route, null, null).getStatusCode().value());
            assertEquals(
                    403,
                    request(HttpMethod.GET, route, fixture.bookerToken(), null)
                            .getStatusCode()
                            .value());
        }
        assertEquals(
                403,
                request(HttpMethod.PUT, path(v), fixture.bookerToken(), terms(v))
                        .getStatusCode()
                        .value());
        assertEquals(
                403,
                request(HttpMethod.PUT, path(v), fixture.ownerToken(), terms(v))
                        .getStatusCode()
                        .value());
        grantOwnerVoucherManagement();
        org.springframework.http.ResponseEntity<JsonNode> allowed;
        try {
            var edited = terms(v);
            edited.put("name", "Owner with grant");
            allowed = request(HttpMethod.PUT, path(v), fixture.ownerToken(), edited);
            assertEquals(200, allowed.getStatusCode().value(), allowed.toString());
        } finally {
            revokeOwnerVoucherManagement();
        }
        assertEquals(
                403,
                request(HttpMethod.PUT, path(v), fixture.ownerToken(), terms(allowed.getBody()))
                        .getStatusCode()
                        .value());
    }
}
