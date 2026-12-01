package com.sporthubrank.persistence;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.time.Instant;
import java.sql.Timestamp;

/** UTC DATETIME(6) with the required UTC JDBC binding; avoids JVM-local Timestamp.valueOf(). */
@Converter
public class UtcInstantConverter implements AttributeConverter<Instant, Timestamp> {
    @Override public Timestamp convertToDatabaseColumn(Instant value) {
        if (value == null) return null;
        if (value.getNano() % 1000 != 0) throw new IllegalArgumentException("UTC microsecond precision required");
        return Timestamp.from(value);
    }
    @Override public Instant convertToEntityAttribute(Timestamp value) {
        return value == null ? null : value.toInstant();
    }
}
