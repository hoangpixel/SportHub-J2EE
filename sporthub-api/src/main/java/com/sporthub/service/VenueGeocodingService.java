package com.sporthub.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.dto.response.VenueGeocodeLocation;
import com.sporthub.exception.VenueGeocoderBusyException;
import com.sporthub.exception.VenueGeocoderUnavailableException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.concurrent.locks.ReentrantLock;

@Service
public class VenueGeocodingService {
    private static final int CACHE_LIMIT = 1000;
    private final RestTemplate client;
    private final ObjectMapper objectMapper;
    private final String baseUrl;
    private final String accessToken;
    private final Clock clock;
    private final LinkedHashMap<String, CachedLocation> cache =
            new LinkedHashMap<>(16, 0.75f, true);
    private final ReentrantLock requestGate = new ReentrantLock();
    private Instant nextRequest = Instant.MIN;

    @Autowired
    public VenueGeocodingService(
            RestTemplateBuilder builder,
            ObjectMapper objectMapper,
            @Value("${venue-geocoding.base-url:https://api.mapbox.com}") String baseUrl,
            @Value("${mapbox.access-token:}") String accessToken) {
        this(
                builder.setConnectTimeout(Duration.ofSeconds(8))
                        .setReadTimeout(Duration.ofSeconds(8))
                        .defaultHeader(HttpHeaders.USER_AGENT, "SportHub/1.0 (venue-location)")
                        .build(),
                objectMapper,
                baseUrl,
                accessToken,
                Clock.systemUTC());
    }

    VenueGeocodingService(
            RestTemplate client,
            ObjectMapper objectMapper,
            String baseUrl,
            String accessToken,
            Clock clock) {
        URI endpoint = URI.create(baseUrl);
        if (!"https".equalsIgnoreCase(endpoint.getScheme())
                        && !"http".equalsIgnoreCase(endpoint.getScheme())
                || endpoint.getHost() == null
                || endpoint.getUserInfo() != null
                || endpoint.getQuery() != null
                || endpoint.getFragment() != null) {
            throw new IllegalArgumentException("Cấu hình dịch vụ tìm địa chỉ không hợp lệ.");
        }
        this.client = client;
        this.objectMapper = objectMapper;
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.accessToken = accessToken == null ? "" : accessToken.trim();
        this.clock = clock;
    }

    public VenueGeocodeLocation search(String query) {
        if (accessToken.isBlank())
            throw new VenueGeocoderUnavailableException(
                    new IllegalStateException("Chưa cấu hình Mapbox."));
        String key = query.toUpperCase(Locale.ROOT);
        CachedLocation cached = cached(key);
        if (cached != null) return cached.location();
        if (!requestGate.tryLock()) throw new VenueGeocoderBusyException();
        try {
            cached = cached(key);
            if (cached != null) return cached.location();
            Instant now = clock.instant();
            if (now.isBefore(nextRequest)) throw new VenueGeocoderBusyException();
            nextRequest = now.plusMillis(1100);
            URI uri =
                    UriComponentsBuilder.fromUriString(baseUrl + "/search/geocode/v6/forward")
                            .queryParam("q", "{query}")
                            .queryParam("limit", 1)
                            .queryParam("country", "vn")
                            .queryParam("language", "vi")
                            .queryParam("access_token", "{token}")
                            .encode()
                            .buildAndExpand(query, accessToken)
                            .toUri();
            VenueGeocodeLocation location;
            try {
                location = parse(objectMapper.readTree(client.getForObject(uri, String.class)));
            } catch (RestClientException
                    | JsonProcessingException
                    | IllegalArgumentException failure) {

                throw new VenueGeocoderUnavailableException(
                        new IllegalStateException("Không thể tra cứu địa chỉ Mapbox."));
            }
            synchronized (cache) {
                cache.put(
                        key,
                        new CachedLocation(
                                location,
                                clock.instant()
                                        .plus(
                                                location == null
                                                        ? Duration.ofMinutes(10)
                                                        : Duration.ofHours(24))));
                while (cache.size() > CACHE_LIMIT) cache.remove(cache.keySet().iterator().next());
            }
            return location;
        } finally {
            requestGate.unlock();
        }
    }

    private CachedLocation cached(String key) {
        synchronized (cache) {
            CachedLocation location = cache.get(key);
            if (location != null && !clock.instant().isBefore(location.expiresAt())) {
                cache.remove(key);
                return null;
            }
            return location;
        }
    }

    static VenueGeocodeLocation parse(JsonNode root) {
        if (root == null || !root.isObject() || !root.path("features").isArray()) {
            throw new IllegalArgumentException("Dữ liệu tìm địa chỉ không hợp lệ.");
        }
        JsonNode features = root.path("features");
        if (features.isEmpty()) return null;
        JsonNode feature = features.get(0);
        JsonNode coordinates = feature.path("geometry").path("coordinates");
        if (!coordinates.isArray()
                || coordinates.size() < 2
                || !coordinates.get(0).isNumber()
                || !coordinates.get(1).isNumber()) {
            throw new IllegalArgumentException("Tọa độ tìm địa chỉ không hợp lệ.");
        }
        BigDecimal longitude = coordinates.get(0).decimalValue();
        BigDecimal latitude = coordinates.get(1).decimalValue();
        if (latitude.abs().compareTo(BigDecimal.valueOf(90)) > 0
                || longitude.abs().compareTo(BigDecimal.valueOf(180)) > 0) {
            throw new IllegalArgumentException("Tọa độ tìm địa chỉ không hợp lệ.");
        }
        JsonNode properties = feature.path("properties");
        JsonNode name =
                properties.has("full_address")
                        ? properties.path("full_address")
                        : properties.path("name");
        return new VenueGeocodeLocation(
                latitude, longitude, name.isTextual() ? name.textValue() : "");
    }

    private record CachedLocation(VenueGeocodeLocation location, Instant expiresAt) {}
}
