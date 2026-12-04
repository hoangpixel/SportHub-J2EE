package com.sporthub.service;

import com.sporthub.entity.CivilTimeType;
import java.sql.*;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CivilTimeTypeTest {
    @Test
    void generatedTimeUsesMicrosecondPrecisionInsteadOfNumericPrecision19() {
        var type = new CivilTimeType();
        assertEquals(
                6,
                type.getDefaultSqlPrecision(
                        new org.hibernate.dialect.H2Dialect(),
                        org.hibernate.type.descriptor.jdbc.TimeJdbcType.INSTANCE));
        assertEquals(
                6,
                type.getDefaultSqlPrecision(
                        new org.hibernate.dialect.MySQLDialect(),
                        org.hibernate.type.descriptor.jdbc.TimeJdbcType.INSTANCE));
    }

    @Test
    void recurringHoursNeverUseUtcCalendar() throws Exception {
        var type = new CivilTimeType();
        var st = mock(PreparedStatement.class);
        var rs = mock(ResultSet.class);
        type.nullSafeSet(st, LocalTime.of(6, 0), 1, null);
        verify(st).setString(1, "06:00:00.000000");
        type.nullSafeSet(st, LocalTime.of(23, 0), 2, null);
        verify(st).setString(2, "23:00:00.000000");
        when(rs.getString(1)).thenReturn("06:00:00.123456");
        assertEquals(LocalTime.parse("06:00:00.123456"), type.nullSafeGet(rs, 1, null, null));
        assertEquals(Types.TIME, type.getSqlType());
        verifyNoMoreInteractions(st);
    }

    @Test
    void nullAndUnsupportedPrecisionFailHonestly() throws Exception {
        var type = new CivilTimeType();
        var st = mock(PreparedStatement.class);
        type.nullSafeSet(st, null, 1, null);
        verify(st).setNull(1, Types.TIME);
        assertThrows(
                IllegalArgumentException.class,
                () -> type.nullSafeSet(st, LocalTime.ofNanoOfDay(1), 2, null));
        verifyNoMoreInteractions(st);
    }
}
