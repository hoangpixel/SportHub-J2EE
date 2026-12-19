package com.sporthub.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.exception.ConflictException;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;

@Component
public class PayosGateway {
    private final Environment env;
    private final ObjectMapper json;
    private final HttpClient http =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public PayosGateway(Environment env, ObjectMapper json) {
        this.env = env;
        this.json = json;
    }

    private String setting(String name) {
        return env.getProperty("PAYOS_" + name, "").strip();
    }

    public boolean enabled() {
        return env.getProperty("PAYOS_ENABLED", Boolean.class, false)
                && !setting("CLIENT_ID").isEmpty()
                && !setting("API_KEY").isEmpty()
                && !setting("CHECKSUM_KEY").isEmpty();
    }

    public void requireEnabled() {
        if (!enabled()) throw new ConflictException("payOS chưa được cấu hình");
    }

    public JsonNode create(long order, long amount, long expiry, Long bookingId) {
        return create(order, amount, expiry, "bookingId", bookingId);
    }

    public JsonNode createForGroup(long order, long amount, long expiry, Long groupId) {
        return create(order, amount, expiry, "bookingGroupId", groupId);
    }

    private JsonNode create(long order, long amount, long expiry, String targetKey, Long targetId) {
        requireEnabled();
        String returnUrl = callback("RETURN_URL", targetKey, targetId);
        String cancelUrl = callback("CANCEL_URL", targetKey, targetId);
        String description = "J" + String.format("%08d", order % 100000000);
        var body = new TreeMap<String, Object>();
        body.put("amount", amount);
        body.put("cancelUrl", cancelUrl);
        body.put("description", description);
        body.put("orderCode", order);
        body.put("returnUrl", returnUrl);
        body.put("signature", sign(canonical(json.valueToTree(body)), setting("CHECKSUM_KEY")));
        body.put("expiredAt", expiry);

        return call("", body);
    }

    public JsonNode lookup(String paymentLinkId) {
        requireEnabled();
        if (paymentLinkId == null || !paymentLinkId.matches("[a-zA-Z0-9-]{1,100}"))
            throw new IllegalArgumentException("Invalid payOS payment link ID");
        return call("/" + paymentLinkId, null);
    }

    private String callback(String name, String targetKey, Long targetId) {
        String url = setting(name);
        URI uri;
        try {
            uri = URI.create(url);
        } catch (Exception e) {
            throw new ConflictException("payOS callback URL không hợp lệ");
        }
        if (uri.getHost() == null
                || uri.getUserInfo() != null
                || uri.getFragment() != null
                || !("https".equals(uri.getScheme())
                        || "http".equals(uri.getScheme())
                                && Set.of("localhost", "127.0.0.1").contains(uri.getHost())))
            throw new ConflictException("payOS callback URL cần HTTPS hoặc localhost");
        return url + (url.contains("?") ? "&" : "?") + targetKey + "=" + targetId;
    }

    private JsonNode call(String suffix, Object body) {
        try {
            var builder =
                    HttpRequest.newBuilder(
                                    URI.create(
                                            "https://api-merchant.payos.vn/v2/payment-requests"
                                                    + suffix))
                            .timeout(Duration.ofSeconds(body == null ? 4 : 15))
                            .header("x-client-id", setting("CLIENT_ID"))
                            .header("x-api-key", setting("API_KEY"))
                            .header("Content-Type", "application/json");
            var request =
                    body == null
                            ? builder.GET().build()
                            : builder.POST(
                                            HttpRequest.BodyPublishers.ofString(
                                                    json.writeValueAsString(body)))
                                    .build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode data = json.readTree(response.body());
            return verifiedResponse(response.statusCode(), data, setting("CHECKSUM_KEY"));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ConflictException("Kết nối payOS bị gián đoạn");
        } catch (ConflictException e) {
            throw e;
        } catch (Exception e) {
            throw new ConflictException("Chưa nhận được link payOS; thử lại cùng booking");
        }
    }

    static JsonNode verifiedResponse(int status, JsonNode envelope, String key) {
        if (status != 200
                || envelope == null
                || !"00".equals(envelope.path("code").asText())
                || !envelope.path("data").isObject()
                || !valid(envelope.path("data"), envelope.path("signature").asText(), key))
            throw new ConflictException(
                    "Không nhận được phản hồi payOS hợp lệ; thử lại cùng booking");
        return envelope.path("data");
    }

    public JsonNode verify(JsonNode envelope) {
        requireEnabled();
        JsonNode data = envelope.path("data");
        if (!data.isObject()
                || !valid(data, envelope.path("signature").asText(), setting("CHECKSUM_KEY")))
            throw new IllegalArgumentException("Invalid payOS webhook signature");
        return data;
    }

    static boolean valid(JsonNode data, String signature, String key) {
        if (signature == null || !signature.matches("[a-fA-F0-9]{64}")) return false;
        return MessageDigest.isEqual(
                HexFormat.of().parseHex(signature),
                HexFormat.of().parseHex(sign(canonical(data), key)));
    }

    static String canonical(JsonNode data) {
        var values = new TreeMap<String, String>();
        data.fields()
                .forEachRemaining(
                        e -> {
                            JsonNode v = e.getValue();
                            String value =
                                    v.isNull() ? "" : v.isTextual() ? v.asText() : v.toString();
                            if (value.equals("null") || value.equals("undefined")) value = "";
                            if (v.isArray()) {
                                var array = new ObjectMapper().createArrayNode();
                                for (JsonNode element : v) {
                                    var sorted = new TreeMap<String, JsonNode>();
                                    element.fields()
                                            .forEachRemaining(
                                                    f -> sorted.put(f.getKey(), f.getValue()));
                                    array.add(new ObjectMapper().valueToTree(sorted));
                                }
                                value = array.toString();
                            }
                            values.put(e.getKey(), value);
                        });
        return values.entrySet().stream()
                .map(e -> e.getKey() + "=" + e.getValue())
                .collect(java.util.stream.Collectors.joining("&"));
    }

    static String sign(String data, String key) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("payOS signature unavailable");
        }
    }
}
