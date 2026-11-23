package com.sporthubrank.persistence;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/** Explicit UTC DATETIME(6), independent of server/JVM timezone; opt-in entities only. */
@Converter
public class UtcInstantConverter implements AttributeConverter<Instant, LocalDateTime> {
    @Override public LocalDateTime convertToDatabaseColumn(Instant value) {
        if (value == null) return null;
        if (value.getNano() % 1000 != 0) throw new IllegalArgumentException("UTC microsecond precision required");
        return LocalDateTime.ofInstant(value, ZoneOffset.UTC);
    }
    @Override public Instant convertToEntityAttribute(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
