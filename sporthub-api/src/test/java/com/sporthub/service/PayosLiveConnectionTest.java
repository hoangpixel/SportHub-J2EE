package com.sporthub.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.cdimascio.dotenv.Dotenv;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.mock.env.MockEnvironment;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "sporthub.payos.live-link-test", matches = "true")
class PayosLiveConnectionTest {
    @Test
    void officialApiCreatesSignedLinkAndQrWithoutBankTransfer() {
        var source = Dotenv.configure().directory(".").ignoreIfMissing().load();
        var env = new MockEnvironment().withProperty("PAYOS_ENABLED", "true");
        for (String key :
                new String[] {
                    "PAYOS_CLIENT_ID",
                    "PAYOS_API_KEY",
                    "PAYOS_CHECKSUM_KEY",
                    "PAYOS_RETURN_URL",
                    "PAYOS_CANCEL_URL"
                }) {
            String value = System.getenv(key);
            if (value == null) value = source.get(key);
            assertNotNull(value, "Missing payOS configuration field");
            env.setProperty(key, value);
        }
        var gateway = new PayosGateway(env, new ObjectMapper());
        long order =
                1_000_000_000_000_000L
                        + new java.security.SecureRandom().nextLong(1_000_000_000_000_000L);
        var link = gateway.create(order, 1000, Instant.now().plusSeconds(600).getEpochSecond(), 0L);
        assertEquals(order, link.path("orderCode").longValue());
        assertEquals(1000, link.path("amount").longValue());
        assertFalse(link.path("paymentLinkId").asText().isBlank());
        assertTrue(link.path("checkoutUrl").asText().startsWith("https://pay.payos.vn/web/"));
        assertFalse(link.path("qrCode").asText().isBlank());
        System.out.println(
                "PAYOS_LIVE_LINK_PASS signature=verified amount=1000 transfer=NOT_PERFORMED webhook=UNCHANGED");
    }
}
