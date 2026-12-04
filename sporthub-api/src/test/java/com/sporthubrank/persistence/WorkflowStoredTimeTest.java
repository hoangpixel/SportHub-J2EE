package com.sporthubrank.persistence;

import static org.junit.jupiter.api.Assertions.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class WorkflowStoredTimeTest {
    Instant read(Object value) throws Exception {
        var type = Class.forName(RegistrationWorkflowV2.class.getName() + "$Row");
        var constructor = type.getDeclaredConstructor(Map.class);
        constructor.setAccessible(true);
        var row = constructor.newInstance(Map.of("at", value));
        var method = type.getDeclaredMethod("time", String.class);
        method.setAccessible(true);
        try {
            return (Instant) method.invoke(row, "at");
        } catch (java.lang.reflect.InvocationTargetException failure) {
            throw (RuntimeException) failure.getCause();
        }
    }

    @Test
    void sqlTimestampIsAnInstantNotJvmLocalWallTime() throws Exception {
        var value = Instant.parse("2026-11-29T00:00:00.123456Z");
        assertEquals(value, read(Timestamp.from(value)));
    }

    @Test
    void mysqlLocalDateTimeIsExplicitUtc() throws Exception {
        var value = LocalDateTime.of(2026, 11, 29, 0, 0, 0, 123456000);
        assertEquals(value.toInstant(ZoneOffset.UTC), read(value));
    }

    @Test
    void unknownTimestampRepresentationsFailClosed() {
        assertThrows(com.sporthub.exception.ConflictException.class, () -> read("tomorrow"));
    }
}
