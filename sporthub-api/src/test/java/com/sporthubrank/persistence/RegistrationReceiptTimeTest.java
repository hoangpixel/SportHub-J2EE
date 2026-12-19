package com.sporthubrank.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sporthub.domain.tournament.SeasonRegistrationProtocol;
import java.time.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RegistrationReceiptTimeTest {
    record TimeValue(Instant occurredAt) {}

    @Test
    void officialAndSeasonReceiptMappersAlsoRetainMicros() throws Exception {
        var em = org.mockito.Mockito.mock(jakarta.persistence.EntityManager.class);
        for (Object writer :
                List.of(
                        new OfficialEntryMaterializer(em),
                        new SeasonWorkflowV2(em, null, null, Clock.systemUTC()))) {
            var mapper =
                    (ObjectMapper)
                            org.springframework.test.util.ReflectionTestUtils.getField(
                                    writer, "json");
            var at = Instant.parse("2026-12-01T07:26:18.884068Z");
            String encoded = mapper.writeValueAsString(new TimeValue(at));
            assertTrue(mapper.readTree(encoded).get("occurredAt").isTextual());
            assertEquals(at, mapper.readValue(encoded, TimeValue.class).occurredAt());
        }
    }

    @Test
    void immutableReceiptUsesLosslessIsoUtcInsteadOfMysqlJsonFloatingEpoch() throws Exception {
        var writer =
                new RegistrationWorkflowV2(
                        org.mockito.Mockito.mock(jakarta.persistence.EntityManager.class),
                        null,
                        Clock.systemUTC());
        var json =
                (ObjectMapper)
                        org.springframework.test.util.ReflectionTestUtils.getField(writer, "json");
        var at = Instant.parse("2026-12-01T07:26:18.884068Z");
        var receipt =
                new SeasonRegistrationProtocol.Receipt(
                        SeasonRegistrationProtocol.VERSION,
                        "01234567-89ab-4def-8123-456789abcdef",
                        "SUBMIT",
                        "seal",
                        "01234567-89ab-4def-8123-456789abcdef",
                        "2",
                        "1",
                        "1",
                        "1",
                        null,
                        "PENDING",
                        0,
                        1,
                        1,
                        at,
                        null,
                        null,
                        List.of());
        String encoded = json.writeValueAsString(receipt);
        assertTrue(json.readTree(encoded).get("occurredAt").isTextual());
        assertEquals(
                at, json.readValue(encoded, SeasonRegistrationProtocol.Receipt.class).occurredAt());

        assertNotEquals(at, Instant.parse("2026-12-01T07:26:18.884067800Z"));
    }
}
