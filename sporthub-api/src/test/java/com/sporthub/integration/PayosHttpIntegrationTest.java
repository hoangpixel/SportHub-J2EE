package com.sporthub.integration;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sporthub.entity.*;
import com.sporthub.service.PayosGateway;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.HttpMethod;
import org.springframework.transaction.support.TransactionTemplate;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** All provider traffic is replaced at create(); webhook HMAC, Security, transactions and DB are real. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={
        "spring.datasource.url=jdbc:h2:mem:payos_http;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "sporthub.payment.mock-enabled=true",
        "PAYOS_ENABLED=true","PAYOS_CLIENT_ID=synthetic","PAYOS_API_KEY=synthetic","PAYOS_CHECKSUM_KEY=test-only-payos-key"
})
class PayosHttpIntegrationTest extends J2eeBookingHttpIntegrationTest {
    @SpyBean PayosGateway gateway;
    private final ObjectMapper json=new ObjectMapper();
    @BeforeEach void provider() {
        doAnswer(call -> json.valueToTree(Map.of("paymentLinkId","testlink"+call.getArgument(0,Long.class),"orderCode",call.getArgument(0,Long.class),
                "amount",call.getArgument(1,Long.class),"checkoutUrl","https://pay.payos.vn/web/testlink"+call.getArgument(0,Long.class),"qrCode","test-only-qr")))
                .when(gateway).create(anyLong(),anyLong(),anyLong(),anyLong());
    }
    private JsonNode start(long id) {
        var r=request(HttpMethod.POST,"/payments/payos/bookings/"+id,fixture.bookerToken(),Map.of());
        assertEquals(200,r.getStatusCode().value(),r.toString()); return r.getBody();
    }
    private ObjectNode webhook(JsonNode receipt, long amount, String reference) throws Exception {
        var d=json.createObjectNode(); d.put("orderCode",receipt.path("orderCode").longValue());
        d.put("paymentLinkId","testlink"+receipt.path("orderCode").longValue()); d.put("amount",amount);
        d.put("reference",reference);d.put("code","00");d.put("currency","VND");
        var body=json.createObjectNode();body.set("data",d);
        body.put("success",false);body.put("code","99");return resign(body);
    }
    private ObjectNode resign(ObjectNode body) throws Exception {
        var sorted=new TreeMap<String,String>();body.path("data").fields().forEachRemaining(e->sorted.put(e.getKey(),e.getValue().asText()));
        String canonical=sorted.entrySet().stream().map(e->e.getKey()+"="+e.getValue()).collect(java.util.stream.Collectors.joining("&"));
        var mac=Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec("test-only-payos-key".getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
        body.put("signature",HexFormat.of().formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8))));
        // Unsigned outer status is deliberately false: only signed data confirms money.
        return body;
    }
    private void send(Object body) {
        var r=request(HttpMethod.POST,"/payments/payos/webhook",null,body);assertEquals(200,r.getStatusCode().value(),r.toString());
    }
    @Test void linkReloadSignedWebhookReplayAndLiveRevenue() throws Exception {
        long id=create(); JsonNode first=start(id), again=start(id);
        assertEquals(first.path("orderCode"),again.path("orderCode"));
        assertTrue(first.path("orderCode").longValue()>=1_000_000_000_000_000L);
        verify(gateway,times(1)).create(anyLong(),anyLong(),anyLong(),eq(id));
        assertEquals(403,request(HttpMethod.GET,"/payments/payos/bookings/"+id,fixture.strangerToken(),null).getStatusCode().value());
        var bad=webhook(first,100000,"test-reference");bad.put("signature","0".repeat(64));
        assertEquals(400,request(HttpMethod.POST,"/payments/payos/webhook",null,bad).getStatusCode().value());
        var valid=webhook(first,100000,"test-reference");send(valid);send(valid);
        assertEquals("CONFIRMED",request(HttpMethod.GET,"/bookings/"+id,fixture.bookerToken(),null).getBody().path("status").asText());
        var revenue=request(HttpMethod.GET,"/owner/dashboard/live?venueId="+fixture.venueId(),fixture.ownerToken(),null);
        assertEquals(200,revenue.getStatusCode().value(),revenue.toString());
        assertEquals(0,new BigDecimal("100000").compareTo(revenue.getBody().path("revenue").decimalValue()));
        assertEquals(403,request(HttpMethod.GET,"/owner/dashboard/live?venueId="+fixture.venueId(),fixture.strangerToken(),null).getStatusCode().value());
        assertEquals(400,request(HttpMethod.GET,"/owner/dashboard/live?from=2030-02-01&to=2030-01-01",fixture.ownerToken(),null).getStatusCode().value());
        var cancelQuote=request(HttpMethod.GET,"/bookings/"+id+"/cancellation-quote",fixture.bookerToken(),null);
        assertTrue(cancelQuote.getBody().path("cancellationEnabled").asBoolean());
        assertEquals(200,request(HttpMethod.PUT,"/bookings/"+id+"/cancel",fixture.bookerToken(),Map.of("expectedRefundAmount",cancelQuote.getBody().path("refundAmount").decimalValue())).getStatusCode().value());
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            var p=manager.createQuery("select p from Payment p where p.booking.id=:id",Payment.class).setParameter("id",id).getSingleResult();
            assertEquals(0,p.getRefundedAmount().signum());assertNull(p.getRefundTransactionCode());assertEquals("REFUND_REQUIRED",p.getReconciliationReason());
        });
    }
    @Test void wrongAmountAndLateCancelledReceiptsNeverReopenCourt() throws Exception {
        long id=create(); var receipt=start(id);send(webhook(receipt,99999,"wrong-amount"));
        assertEquals("PENDING",request(HttpMethod.GET,"/bookings/"+id,fixture.bookerToken(),null).getBody().path("status").asText());
        assertEquals(409,request(HttpMethod.POST,"/payments/payos/bookings/"+id,fixture.bookerToken(),Map.of()).getStatusCode().value());
        doReturn(NOW.plusMinutes(16)).when(time).now();
        send(webhook(receipt,100000,"late-after-wrong"));
        assertEquals("EXPIRED",request(HttpMethod.GET,"/bookings/"+id,fixture.bookerToken(),null).getBody().path("status").asText());
    }
    @Test void cancelledHoldAcceptsReceiptForReconciliationWithoutReoccupyingSlot() throws Exception {
        long id=create(); var receipt=start(id);
        assertEquals(200,request(HttpMethod.PUT,"/bookings/"+id+"/cancel",fixture.bookerToken(),Map.of()).getStatusCode().value());
        long replacement=create(); assertNotEquals(id,replacement);send(webhook(receipt,100000,"cancelled-transfer"));
        assertEquals("CANCELLED",request(HttpMethod.GET,"/bookings/"+id,fixture.bookerToken(),null).getBody().path("status").asText());
    }
    @Test void authorEditAndHiddenVenueAggregate() {
        long booking=J2eeBookingFixtures.completedReviewBooking(context,fixture,NOW);
        var created=request(HttpMethod.POST,"/reviews",fixture.bookerToken(),Map.of("bookingId",booking,"courtId",fixture.courtId(),"rating",2,"comment","Original"));
        assertEquals(201,created.getStatusCode().value(),created.toString());long id=created.getBody().path("id").longValue();
        assertEquals(403,request(HttpMethod.PUT,"/reviews/"+id,fixture.strangerToken(),Map.of("rating",5,"comment","forged")).getStatusCode().value());
        var edited=request(HttpMethod.PUT,"/reviews/"+id,fixture.bookerToken(),Map.of("rating",4,"comment","Edited"));
        assertEquals(200,edited.getStatusCode().value(),edited.toString());assertFalse(edited.getBody().path("updatedAt").isNull());
        assertEquals(409,request(HttpMethod.PUT,"/reviews/"+id,fixture.bookerToken(),Map.of("rating",5)).getStatusCode().value());
        var rating=request(HttpMethod.GET,"/venues/"+fixture.venueId()+"/rating",null,null);
        assertEquals(4,rating.getBody().path("averageRating").asInt());assertEquals(1,rating.getBody().path("reviewCount").asInt());
        assertEquals(200,request(HttpMethod.PUT,"/admin/reviews/"+id+"/status",fixture.adminToken(),Map.of("status","HIDDEN")).getStatusCode().value());
        var hiddenRating = request(HttpMethod.GET, "/venues/" + fixture.venueId() + "/rating", null, null).getBody();
        assertEquals(1, hiddenRating.path("reviewCount").asInt());
        assertEquals(0, hiddenRating.path("publicReviewCount").asInt());
        assertEquals(4, hiddenRating.path("averageRating").asInt());
    }

    @Test void durableOrderSurvivesProviderTimeoutAndConcurrentRetries() throws Exception {
        long id=create();
        doThrow(new com.sporthub.exception.ConflictException("Synthetic provider timeout")).when(gateway).create(anyLong(),anyLong(),anyLong(),eq(id));
        assertEquals(409,request(HttpMethod.POST,"/payments/payos/bookings/"+id,fixture.bookerToken(),Map.of()).getStatusCode().value());
        Long order=new TransactionTemplate(transactions).execute(tx->manager.createQuery("select p.orderCode from Payment p where p.booking.id=:id",Long.class).setParameter("id",id).getSingleResult());
        provider();
        try(var executor=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var gate=new java.util.concurrent.CountDownLatch(1);
            var a=executor.submit(()->{gate.await();return start(id);});var b=executor.submit(()->{gate.await();return start(id);});gate.countDown();
            assertEquals(order.longValue(),a.get(25,java.util.concurrent.TimeUnit.SECONDS).path("orderCode").longValue());
            assertEquals(order.longValue(),b.get(25,java.util.concurrent.TimeUnit.SECONDS).path("orderCode").longValue());
        }
        verify(gateway,times(2)).create(eq(order),anyLong(),anyLong(),eq(id));
    }
    @Test void concurrentWebhookAndVenueTransferKeepSingleHistoricalRevenue() throws Exception {
        long id=create();var receipt=start(id);var body=webhook(receipt,100000,"concurrent-ref");
        try(var executor=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var gate=new java.util.concurrent.CountDownLatch(1);
            var a=executor.submit(()->{gate.await();send(body);return true;});var b=executor.submit(()->{gate.await();send(body);return true;});gate.countDown();
            assertTrue(a.get(25,java.util.concurrent.TimeUnit.SECONDS));assertTrue(b.get(25,java.util.concurrent.TimeUnit.SECONDS));
        }
        doReturn(NOW.plusDays(2)).when(time).now();
        assertEquals(200,request(HttpMethod.PUT,"/bookings/"+id+"/complete",fixture.ownerToken(),null).getStatusCode().value());
        var second=J2eeBookingFixtures.create(context,NOW);
        new TransactionTemplate(transactions).executeWithoutResult(tx->{
            var p=manager.createQuery("select p from Payment p where p.booking.id=:id",Payment.class).setParameter("id",id).getSingleResult();
            assertEquals(0,p.getReceivedAmount().compareTo(new BigDecimal("100000")));
            assertEquals(1L,manager.createQuery("select count(e) from PayosWebhookEvent e where e.paymentId=:id",Long.class).setParameter("id",p.getId()).getSingleResult());
            manager.find(Venue.class,fixture.venueId()).setOwner(manager.find(User.class,second.ownerId()));
        });
        var old=request(HttpMethod.GET,"/owner/dashboard/live?venueId="+fixture.venueId()+"&from=2030-01-01&to=2030-01-01",fixture.ownerToken(),null);
        assertEquals(200,old.getStatusCode().value(),old.toString());assertEquals(100000,old.getBody().path("revenue").asInt());
        var current=request(HttpMethod.GET,"/owner/dashboard/live?venueId="+fixture.venueId(),second.ownerToken(),null);
        assertEquals(200,current.getStatusCode().value());assertEquals(0,current.getBody().path("revenue").asInt());
        var top=request(HttpMethod.GET,"/owner/dashboard/live/top-courts?venueId="+fixture.venueId()+"&from=2030-01-01&to=2030-01-01",fixture.ownerToken(),null);
        assertEquals(200,top.getStatusCode().value(),top.toString());assertEquals(1,top.getBody().get(0).path("completedBookingCount").asInt());
        var oldPayments=request(HttpMethod.GET,"/owner/payments",fixture.ownerToken(),null);
        assertEquals(1,oldPayments.getBody().path("totalElements").asInt());
        var newPayments=request(HttpMethod.GET,"/owner/payments",second.ownerToken(),null);
        assertEquals(0,newPayments.getBody().path("totalElements").asInt());
        assertEquals(403,request(HttpMethod.GET,"/owner/dashboard/live?venueId="+second.venueId(),fixture.ownerToken(),null).getStatusCode().value());
    }
    @Test void adminQuotesForCustomerCreatesWithOperatorAndReplays() {
        var command=new LinkedHashMap<String,Object>(booking(fixture.courtId(),""));
        String path="/admin/bookings?customerId="+fixture.bookerId();
        assertEquals(403,request(HttpMethod.POST,path,fixture.ownerToken(),command).getStatusCode().value());
        var quoted=request(HttpMethod.POST,"/admin/bookings/quote?customerId="+fixture.bookerId(),fixture.adminToken(),command);
        assertEquals(200,quoted.getStatusCode().value(),quoted.toString());
        command.put("expectedTotal",quoted.getBody().path("totalAmount").decimalValue());command.put("revision",quoted.getBody().path("revision").asText());command.put("requestId",UUID.randomUUID().toString());
        var first=request(HttpMethod.POST,path,fixture.adminToken(),command);assertEquals(201,first.getStatusCode().value(),first.toString());
        assertEquals(fixture.bookerId().longValue(),first.getBody().path("userId").asLong());assertTrue(first.getBody().path("createdBy").asLong()>0);
        var replay=request(HttpMethod.POST,path,fixture.adminToken(),command);assertEquals(first.getBody().path("id"),replay.getBody().path("id"));
        assertEquals(200,request(HttpMethod.GET,"/bookings/"+first.getBody().path("id").asLong(),fixture.bookerToken(),null).getStatusCode().value());
        command.put("note","Changed content");assertEquals(409,request(HttpMethod.POST,path,fixture.adminToken(),command).getStatusCode().value());
    }
    @Test void foreignOrderAndWrongLinkOrProviderFailureNeverConfirm() throws Exception {
        long id=create();var receipt=start(id);
        var foreign=receipt.deepCopy();((ObjectNode)foreign).put("orderCode",100_000_000_000_001L);
        send(webhook(foreign,100000,"foreign-system"));
        var wrongLink=webhook(receipt,100000,"wrong-link");((ObjectNode)wrongLink.path("data")).put("paymentLinkId","different-provider-link");send(resign(wrongLink));
        var failed=webhook(receipt,100000,"provider-failed");((ObjectNode)failed.path("data")).put("code","99");send(resign(failed));
        var state=request(HttpMethod.GET,"/payments/payos/bookings/"+id,fixture.bookerToken(),null);
        assertEquals("PENDING",state.getBody().path("status").asText());
        new TransactionTemplate(transactions).executeWithoutResult(tx->{
            var p=manager.createQuery("select p from Payment p where p.booking.id=:id",Payment.class).setParameter("id",id).getSingleResult();
            assertEquals(0,p.getReceivedAmount().signum());assertNull(p.getPaidAt());assertEquals("PROVIDER_NOT_SUCCESS",p.getReconciliationReason());
        });
        assertEquals("PENDING",request(HttpMethod.GET,"/bookings/"+id,fixture.bookerToken(),null).getBody().path("status").asText());
    }
    @Test void staffReadScopeAndRevocationAreCheckedOnEveryRequest() {
        long id=create();var other=J2eeBookingFixtures.create(context,NOW);
        var otherBooking=request(HttpMethod.POST,"/bookings",other.bookerToken(),Map.of("courtId",other.courtId(),"bookingDate",other.date().toString(),"timeSlotIds",List.of(other.slotId()),"bookingType","PRIVATE"));
        assertEquals(201,otherBooking.getStatusCode().value());
        new TransactionTemplate(transactions).executeWithoutResult(tx->{
            var roles=manager.createQuery("select r from Role r where r.name='STAFF'",Role.class).getResultList();
            Role role=roles.isEmpty()?new Role():roles.getFirst();if(roles.isEmpty()){role.setName("STAFF");manager.persist(role);}
            for(String code:List.of("VIEW_OWNER_BOOKINGS","VIEW_OWNER_DASHBOARD")) {
                var permission=manager.createQuery("select p from Permission p where p.code=:code",Permission.class).setParameter("code",code).getSingleResult();
                var key=new RolePermissionId(role.getId(),permission.getId());
                if(manager.find(RolePermission.class,key)==null){var grant=new RolePermission();grant.setId(key);grant.setRole(role);grant.setPermission(permission);manager.persist(grant);}
            }
            User user=manager.find(User.class,fixture.strangerId());var link=new UserRole();link.setUser(user);link.setRole(role);link.setId(new UserRoleId(user.getId(),role.getId()));manager.persist(link);
            var assignment=new VenueStaffAssignment();assignment.setId(new VenueStaffAssignmentId(fixture.venueId(),user.getId()));assignment.setVenue(manager.find(Venue.class,fixture.venueId()));assignment.setUser(user);assignment.setAssignedAt(NOW);manager.persist(assignment);
        });
        var list=request(HttpMethod.GET,"/staff/bookings",fixture.strangerToken(),null);assertEquals(200,list.getStatusCode().value(),list.toString());assertEquals(1,list.getBody().path("totalElements").asInt());
        assertEquals(200,request(HttpMethod.GET,"/staff/bookings/"+id,fixture.strangerToken(),null).getStatusCode().value());
        assertEquals(403,request(HttpMethod.GET,"/staff/bookings/"+otherBooking.getBody().path("id").asLong(),fixture.strangerToken(),null).getStatusCode().value());
        assertEquals(200,request(HttpMethod.GET,"/staff/dashboard/live?venueId="+fixture.venueId(),fixture.strangerToken(),null).getStatusCode().value());
        assertEquals(200,request(HttpMethod.GET,"/staff/dashboard/live/courts?venueId="+fixture.venueId(),fixture.strangerToken(),null).getStatusCode().value());
        assertEquals(403,request(HttpMethod.GET,"/staff/dashboard/live/courts?venueId="+other.venueId(),fixture.strangerToken(),null).getStatusCode().value());
        assertEquals(403,request(HttpMethod.GET,"/staff/dashboard/live?venueId="+other.venueId(),fixture.strangerToken(),null).getStatusCode().value());
        new TransactionTemplate(transactions).executeWithoutResult(tx->{var assignment=manager.find(VenueStaffAssignment.class,new VenueStaffAssignmentId(fixture.venueId(),fixture.strangerId()));assignment.setActive(false);assignment.setRevokedAt(NOW);});
        assertEquals(403,request(HttpMethod.GET,"/staff/bookings",fixture.strangerToken(),null).getStatusCode().value());
        assertEquals(403,request(HttpMethod.GET,"/staff/bookings/"+id,fixture.strangerToken(),null).getStatusCode().value());
        assertEquals(403,request(HttpMethod.GET,"/staff/dashboard/live",fixture.strangerToken(),null).getStatusCode().value());
        assertEquals(403,request(HttpMethod.GET,"/staff/dashboard/live/courts",fixture.strangerToken(),null).getStatusCode().value());
    }

    @Test void courtRevenueCountsPaymentOnceForMultipleSlotsAndKeepsFrozenVenueAfterCourtMove() throws Exception {
        long id=create();
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            var booking=manager.find(Booking.class,id);
            booking.getDetails().getFirst().setUnitPrice(new BigDecimal("50000"));
            var slots=manager.createQuery("select s from TimeSlot s where s.startTime=:start and s.endTime=:end",TimeSlot.class)
                    .setParameter("start",java.time.LocalTime.of(19,0)).setParameter("end",java.time.LocalTime.of(20,0)).getResultList();
            TimeSlot slot=slots.isEmpty()?new TimeSlot():slots.getFirst();
            if(slots.isEmpty()){slot.setStartTime(java.time.LocalTime.of(19,0));slot.setEndTime(java.time.LocalTime.of(20,0));manager.persist(slot);}
            var detail=new BookingDetail();detail.setBooking(booking);detail.setCourt(manager.find(Court.class,fixture.courtId()));
            detail.setTimeSlot(slot);detail.setBookingDate(booking.getBookingDate());detail.setUnitPrice(new BigDecimal("50000"));detail.setCreatedAt(NOW);manager.persist(detail);
        });
        var receipt=start(id);send(webhook(receipt,100000,"court-revenue"));
        String path="/owner/dashboard/live/courts?venueId="+fixture.venueId()+"&from=2030-01-01&to=2030-01-01";
        var result=request(HttpMethod.GET,path,fixture.ownerToken(),null);
        assertEquals(200,result.getStatusCode().value(),result.toString());assertEquals(1,result.getBody().size());
        assertEquals(100000,result.getBody().get(0).path("grossRevenue").asInt());
        assertEquals(1,result.getBody().get(0).path("paidBookingCount").asInt());
        assertEquals(0,result.getBody().get(0).path("refundedAmount").asInt());
        assertEquals(403,request(HttpMethod.GET,path,fixture.strangerToken(),null).getStatusCode().value());
        var other=J2eeBookingFixtures.create(context,NOW);
        doReturn(NOW.plusDays(2)).when(time).now();
        assertEquals(200,request(HttpMethod.PUT,"/bookings/"+id+"/complete",fixture.ownerToken(),null).getStatusCode().value());
        new TransactionTemplate(transactions).executeWithoutResult(tx -> manager.find(Court.class,fixture.courtId()).setVenue(manager.find(Venue.class,other.venueId())));
        var historical=request(HttpMethod.GET,path,fixture.ownerToken(),null);
        assertEquals(200,historical.getStatusCode().value());assertEquals(fixture.venueId().longValue(),historical.getBody().get(0).path("venueId").asLong());
        assertEquals(100000,historical.getBody().get(0).path("revenue").asInt());
        var top=request(HttpMethod.GET,"/owner/dashboard/live/top-courts?venueId="+fixture.venueId(),fixture.ownerToken(),null);
        assertEquals(fixture.venueId().longValue(),top.getBody().get(0).path("venueId").asLong());
        assertEquals(0,request(HttpMethod.GET,"/owner/dashboard/live/courts",other.ownerToken(),null).getBody().size());
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            var details=manager.createQuery("select d from BookingDetail d where d.booking.id=:id order by d.id",BookingDetail.class).setParameter("id",id).getResultList();
            details.getLast().setCourt(manager.find(Court.class,fixture.secondCourtId()));
        });
        var unallocated=request(HttpMethod.GET,path,fixture.ownerToken(),null);
        assertTrue(unallocated.getBody().get(0).path("courtId").isNull());
        assertEquals(100000,unallocated.getBody().get(0).path("revenue").asInt());
    }
}
