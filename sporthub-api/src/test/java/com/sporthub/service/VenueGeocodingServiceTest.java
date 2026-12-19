package com.sporthub.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.exception.VenueGeocoderBusyException;
import com.sporthub.exception.VenueGeocoderUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class VenueGeocodingServiceTest {
    private static final String RESULT =
            """
            {"features":[{"geometry":{"coordinates":[106.7012345,10.7761234]},"properties":{"name":"Venue street"}}]}
            """;
    private final ObjectMapper mapper = new ObjectMapper();
    private RestTemplate client;
    private MutableClock clock;
    private VenueGeocodingService service;

    @BeforeEach
    void setUp() {
        client = mock(RestTemplate.class);
        clock = new MutableClock();
        service =
                new VenueGeocodingService(
                        client, mapper, "https://provider.example", "pk.test", clock);
    }

    @Test
    void missingMapboxTokenFailsWithoutCallingProvider() {
        var unconfigured =
                new VenueGeocodingService(client, mapper, "https://provider.example", "", clock);
        assertThrows(VenueGeocoderUnavailableException.class, () -> unconfigured.search("Street"));
        verifyNoInteractions(client);
    }

    @Test
    void mapboxFullAddressIsPreferredOverShortName() throws Exception {
        var location =
                VenueGeocodingService.parse(
                        mapper.readTree(
                                """
            {"features":[{"geometry":{"coordinates":[106.7,10.77]},"properties":{"name":"Street","full_address":"123 Street, Ho Chi Minh City, Vietnam"}}]}
            """));
        assertEquals("123 Street, Ho Chi Minh City, Vietnam", location.displayName());
    }

    @Test
    void providerCoordinatesRetainDecimalPrecisionAndCorrectOrder() throws Exception {
        var location = VenueGeocodingService.parse(mapper.readTree(RESULT));
        assertEquals(new BigDecimal("10.7761234"), location.latitude());
        assertEquals(new BigDecimal("106.7012345"), location.longitude());
        assertEquals("Venue street", location.displayName());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "null",
                "{\"features\":[null]}",
                "{\"features\":{}}",
                "{\"features\":[{\"geometry\":{\"coordinates\":[181,0]}}]}",
                "{\"features\":[{\"geometry\":{\"coordinates\":[106,91]}}]}",
                "{\"features\":[{\"geometry\":{\"coordinates\":[\"106\",10]}}]}"
            })
    void invalidProviderDataIsRejected(String body) throws Exception {
        assertThrows(
                IllegalArgumentException.class,
                () -> VenueGeocodingService.parse(mapper.readTree(body)));
    }

    @Test
    void zeroCoordinatesAreValidAndMissingNameStaysEmpty() throws Exception {
        var location =
                VenueGeocodingService.parse(
                        mapper.readTree("{\"features\":[{\"geometry\":{\"coordinates\":[0,0]}}]}"));
        assertEquals(BigDecimal.ZERO, location.latitude());
        assertEquals(BigDecimal.ZERO, location.longitude());
        assertEquals("", location.displayName());
    }

    @Test
    void repeatedQueriesUseCaseInsensitiveCacheAndDistinctQueriesAreThrottled() {
        when(client.getForObject(any(URI.class), eq(String.class))).thenReturn(RESULT);
        assertEquals(service.search("123 Street, Vietnam"), service.search("123 STREET, VIETNAM"));
        assertThrows(VenueGeocoderBusyException.class, () -> service.search("Other street"));
        verify(client, times(1)).getForObject(any(URI.class), eq(String.class));
        clock.advance(Duration.ofMillis(1100));
        assertNotNull(service.search("Other street"));
        verify(client, times(2)).getForObject(any(URI.class), eq(String.class));
    }

    @Test
    void emptyResultsAreCachedForTenMinutesAndThenRefetched() {
        when(client.getForObject(any(URI.class), eq(String.class))).thenReturn("{\"features\":[]}");
        assertNull(service.search("Unknown street"));
        clock.advance(Duration.ofMinutes(9));
        assertNull(service.search("UNKNOWN STREET"));
        verify(client, times(1)).getForObject(any(URI.class), eq(String.class));
        clock.advance(Duration.ofMinutes(1));
        assertNull(service.search("Unknown street"));
        verify(client, times(2)).getForObject(any(URI.class), eq(String.class));
    }

    @Test
    void successfulLocationsExpireAfterTwentyFourHours() {
        when(client.getForObject(any(URI.class), eq(String.class))).thenReturn(RESULT);
        service.search("Street");
        clock.advance(Duration.ofHours(23));
        service.search("Street");
        verify(client, times(1)).getForObject(any(URI.class), eq(String.class));
        clock.advance(Duration.ofHours(1));
        service.search("Street");
        verify(client, times(2)).getForObject(any(URI.class), eq(String.class));
    }

    @Test
    void cacheSizeIsBoundedAndEvictsLeastRecentlyUsedQueries() {
        when(client.getForObject(any(URI.class), eq(String.class))).thenReturn(RESULT);
        for (int index = 0; index <= 1000; index++) {
            service.search("Street " + index);
            clock.advance(Duration.ofSeconds(2));
        }
        service.search("Street 1000");
        verify(client, times(1001)).getForObject(any(URI.class), eq(String.class));
        service.search("Street 0");
        verify(client, times(1002)).getForObject(any(URI.class), eq(String.class));
    }

    @Test
    void concurrentUncachedLookupsFailFastWithoutDuplicateProviderCalls() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(client.getForObject(any(URI.class), eq(String.class)))
                .thenAnswer(
                        invocation -> {
                            entered.countDown();
                            assertTrue(release.await(5, TimeUnit.SECONDS));
                            return RESULT;
                        });
        try (var executor = Executors.newSingleThreadExecutor()) {
            var first = executor.submit(() -> service.search("First street"));
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                assertThrows(
                        VenueGeocoderBusyException.class, () -> service.search("Second street"));
            } finally {
                release.countDown();
            }
            assertNotNull(first.get(5, TimeUnit.SECONDS));
            verify(client, times(1)).getForObject(any(URI.class), eq(String.class));
        }
    }

    @Test
    void providerFailureIsNotCachedAndTheRequestGateIsReleased() {
        when(client.getForObject(any(URI.class), eq(String.class)))
                .thenThrow(new ResourceAccessException("timeout"))
                .thenReturn(RESULT);
        assertThrows(VenueGeocoderUnavailableException.class, () -> service.search("Street"));
        clock.advance(Duration.ofSeconds(2));
        assertNotNull(service.search("Street"));
        verify(client, times(2)).getForObject(any(URI.class), eq(String.class));
    }

    @Test
    void malformedJsonIsUnavailableInsteadOfASuccessfulEmptyResult() {
        when(client.getForObject(any(URI.class), eq(String.class)))
                .thenReturn("<html>upstream error</html>");
        assertThrows(VenueGeocoderUnavailableException.class, () -> service.search("Street"));
    }

    @Test
    void httpAdapterEncodesTheAddressAndRestrictsSearchToVietnam() {
        var restTemplate = new RestTemplate();
        var server = MockRestServiceServer.createServer(restTemplate);
        String query = "123 Nguyễn Huệ & A, Vietnam";
        server.expect(
                        request -> {
                            URI uri = request.getURI();
                            assertEquals("provider.example", uri.getHost());
                            assertEquals("/search/geocode/v6/forward", uri.getPath());
                            assertEquals(
                                    "q="
                                            + query
                                            + "&limit=1&country=vn&language=vi&access_token=pk.test",
                                    URLDecoder.decode(uri.getRawQuery(), StandardCharsets.UTF_8));
                            assertTrue(uri.getRawQuery().contains("%26"));
                        })
                .andRespond(withSuccess(RESULT, MediaType.APPLICATION_JSON));
        var adapter =
                new VenueGeocodingService(
                        restTemplate, mapper, "https://provider.example/", "pk.test", clock);
        assertNotNull(adapter.search(query));
        server.verify();
    }

    @Test
    void productionClientUsesItsOwnUserAgentAndNoAuthorizationHeader() {
        var server = new AtomicReference<MockRestServiceServer>();
        var builder =
                new RestTemplateBuilder()
                        .additionalCustomizers(
                                restTemplate -> {
                                    server.set(MockRestServiceServer.createServer(restTemplate));
                                    server.get()
                                            .expect(
                                                    requestTo(
                                                            "https://provider.example/search/geocode/v6/forward?q=Street&limit=1&country=vn&language=vi&access_token=pk.test"))
                                            .andExpect(
                                                    header(
                                                            HttpHeaders.USER_AGENT,
                                                            "SportHub/1.0 (venue-location)"))
                                            .andExpect(
                                                    headerDoesNotExist(HttpHeaders.AUTHORIZATION))
                                            .andRespond(
                                                    withSuccess(
                                                            RESULT, MediaType.APPLICATION_JSON));
                                });
        assertNotNull(
                new VenueGeocodingService(builder, mapper, "https://provider.example", "pk.test")
                        .search("Street"));
        server.get().verify();
    }

    static class MutableClock extends Clock {
        private Instant current = Instant.parse("2026-11-20T00:00:00Z");

        void advance(Duration duration) {
            current = current.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(current, zone);
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
